package com.example.e_commerse.order;

import com.example.e_commerse.entity.Products;
import com.example.e_commerse.exception.ApiException;
import com.example.e_commerse.idempotency.IdempotencyService;
import com.example.e_commerse.payment.MockPaymentService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.core.FindAndModifyOptions;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Order flow:
 *   1. (optional) idempotency check      - a retried request returns the original order
 *   2. validate items and load products
 *   3. reserve stock per item, atomically - if any item fails, give back what was reserved
 *   4. save the order as PENDING
 *   5. charge payment                     - ok: CONFIRMED, declined: PAYMENT_FAILED + stock released
 *
 * Known limits (written down on purpose): there is no multi-document transaction, so a process
 * crash between steps 3 and 4 can leave stock reserved without an order. A production system
 * would use a reservation record with expiry, or a transactional outbox.
 */
@Service
public class OrderService {

    private static final Logger log = LoggerFactory.getLogger(OrderService.class);
    private static final int MAX_IDEMPOTENCY_KEY_LENGTH = 100;

    public record PlaceResult(CustomerOrder order, boolean replayed) {
    }

    private final MongoTemplate mongoTemplate;
    private final StockService stockService;
    private final MockPaymentService paymentService;
    private final IdempotencyService idempotencyService;

    public OrderService(MongoTemplate mongoTemplate,
                        StockService stockService,
                        MockPaymentService paymentService,
                        IdempotencyService idempotencyService) {
        this.mongoTemplate = mongoTemplate;
        this.stockService = stockService;
        this.paymentService = paymentService;
        this.idempotencyService = idempotencyService;
    }

    // ---------------------------------------------------------------- place

    public PlaceResult placeOrder(String username, PlaceOrderRequest request, String idempotencyKey) {
        if (request == null || request.items() == null || request.items().isEmpty()) {
            throw ApiException.badRequest("Order must contain at least one item");
        }

        boolean useKey = idempotencyKey != null && !idempotencyKey.isBlank();
        if (useKey) {
            if (idempotencyKey.length() > MAX_IDEMPOTENCY_KEY_LENGTH) {
                throw ApiException.badRequest("Idempotency-Key is too long (max " + MAX_IDEMPOTENCY_KEY_LENGTH + ")");
            }
            IdempotencyService.Result begun = idempotencyService.begin(username, idempotencyKey);
            if (begun.state() == IdempotencyService.State.IN_PROGRESS) {
                throw ApiException.conflict("A request with this Idempotency-Key is already being processed");
            }
            if (begun.state() == IdempotencyService.State.COMPLETED) {
                CustomerOrder existing = mongoTemplate.findById(begun.orderId(), CustomerOrder.class);
                if (existing != null) {
                    return new PlaceResult(existing, true);
                }
                // The key points at an order that no longer exists: treat it as a new request
            }
        }

        boolean finished = false;
        try {
            CustomerOrder order = createOrder(username, request);
            if (useKey) {
                idempotencyService.complete(username, idempotencyKey, order.getId());
            }
            finished = true;
            return new PlaceResult(order, false);
        } finally {
            if (useKey && !finished) {
                // Validation/stock/system failure: free the key so the client can retry
                idempotencyService.abort(username, idempotencyKey);
            }
        }
    }

    private CustomerOrder createOrder(String username, PlaceOrderRequest request) {
        // Merge duplicate lines for the same product, so "2 x A" and "3 x A" is one reservation of 5
        Map<String, Integer> wanted = new LinkedHashMap<>();
        for (OrderItemRequest line : request.items()) {
            if (line == null || line.productId() == null || line.productId().isBlank()) {
                throw ApiException.badRequest("Every item needs a productId");
            }
            if (line.quantity() < 1 || line.quantity() > 100) {
                throw ApiException.badRequest("Quantity must be between 1 and 100");
            }
            wanted.merge(line.productId(), line.quantity(), Integer::sum);
        }

        List<OrderItem> items = new ArrayList<>();
        double total = 0;
        for (Map.Entry<String, Integer> entry : wanted.entrySet()) {
            Products product = mongoTemplate.findById(entry.getKey(), Products.class);
            if (product == null) {
                throw ApiException.notFound("Product not found: " + entry.getKey());
            }
            items.add(new OrderItem(product.getId(), product.getProduct_name(), product.getPrice(), entry.getValue()));
            total += product.getPrice() * entry.getValue();
        }

        // Reserve stock; on any failure give back what was already taken
        List<OrderItem> reserved = new ArrayList<>();
        CustomerOrder order;
        try {
            for (OrderItem item : items) {
                if (!stockService.tryReserve(item.getProductId(), item.getQuantity())) {
                    throw ApiException.conflict("Insufficient stock for: " + item.getProductName());
                }
                reserved.add(item);
            }
            Instant now = Instant.now();
            order = new CustomerOrder(null, username, items, roundToCents(total), OrderStatus.PENDING, now, now);
            order = mongoTemplate.save(order);
        } catch (RuntimeException e) {
            releaseAll(reserved);
            throw e;
        }

        boolean paid;
        try {
            paid = paymentService.charge(order.getId(), order.getTotal());
        } catch (RuntimeException e) {
            log.warn("Payment call failed for order {}", order.getId(), e);
            paid = false;
        }

        if (paid) {
            order.setStatus(OrderStatus.CONFIRMED);
        } else {
            order.setStatus(OrderStatus.PAYMENT_FAILED);
            releaseAll(order.getItems());
        }
        order.setUpdatedAt(Instant.now());
        return mongoTemplate.save(order);
    }

    // --------------------------------------------------------------- cancel

    /**
     * Cancels a CONFIRMED order and returns its stock - exactly once, even if two cancel requests
     * arrive together: the status change is one conditional update (status must still be
     * CONFIRMED), and only the request that wins it releases the stock.
     */
    public CustomerOrder cancelOrder(String username, boolean isAdmin, String orderId) {
        CustomerOrder existing = mongoTemplate.findById(orderId, CustomerOrder.class);
        if (existing == null || (!isAdmin && !username.equals(existing.getUsername()))) {
            // Same answer for "missing" and "someone else's" so ids cannot be probed
            throw ApiException.notFound("Order not found");
        }

        Query query = Query.query(Criteria.where("id").is(orderId).and("status").is(OrderStatus.CONFIRMED));
        Update update = new Update().set("status", OrderStatus.CANCELLED).set("updatedAt", Instant.now());
        CustomerOrder cancelled = mongoTemplate.findAndModify(
                query, update, FindAndModifyOptions.options().returnNew(true), CustomerOrder.class);

        if (cancelled != null) {
            releaseAll(cancelled.getItems());
            return cancelled;
        }

        // We did not make the change. Either it was already cancelled (fine, nothing to do) or
        // the order is in a state that cannot be cancelled.
        CustomerOrder current = mongoTemplate.findById(orderId, CustomerOrder.class);
        if (current != null && current.getStatus() == OrderStatus.CANCELLED) {
            return current;
        }
        String state = current == null ? "UNKNOWN" : String.valueOf(current.getStatus());
        throw ApiException.conflict("Order cannot be cancelled in status " + state);
    }

    // ----------------------------------------------------------------- read

    public CustomerOrder getOrder(String username, boolean isAdmin, String orderId) {
        CustomerOrder order = mongoTemplate.findById(orderId, CustomerOrder.class);
        if (order == null || (!isAdmin && !username.equals(order.getUsername()))) {
            throw ApiException.notFound("Order not found");
        }
        return order;
    }

    public List<CustomerOrder> myOrders(String username) {
        Query query = Query.query(Criteria.where("username").is(username))
                .with(Sort.by(Sort.Direction.DESC, "createdAt"));
        return mongoTemplate.find(query, CustomerOrder.class);
    }

    // -------------------------------------------------------------- helpers

    private void releaseAll(List<OrderItem> items) {
        if (items == null) {
            return;
        }
        for (OrderItem item : items) {
            try {
                stockService.release(item.getProductId(), item.getQuantity());
            } catch (RuntimeException e) {
                // Keep releasing the others; log so the leak is visible
                log.error("Could not release {} x {}", item.getQuantity(), item.getProductId(), e);
            }
        }
    }

    private double roundToCents(double value) {
        return Math.round(value * 100.0) / 100.0;
    }
}
