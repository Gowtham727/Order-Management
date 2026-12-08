package com.example.e_commerse.order;

import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * All endpoints need a logged-in user (see SecurityConfig).
 *
 *   POST /api/orders              place an order; optional header  Idempotency-Key: <unique value>
 *                                   201 new order | 200 + "Idempotent-Replay: true" for a retry
 *                                   409 insufficient stock, or same key still in flight
 *   GET  /api/orders              my orders
 *   GET  /api/orders/{id}         one order (owner or admin)
 *   POST /api/orders/{id}/cancel  cancel a CONFIRMED order and return its stock
 */
@RestController
@RequestMapping("/api/orders")
public class OrderController {

    private final OrderService orderService;

    public OrderController(OrderService orderService) {
        this.orderService = orderService;
    }

    @PostMapping
    public ResponseEntity<CustomerOrder> place(
            @Valid @RequestBody PlaceOrderRequest request,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            Authentication authentication) {

        OrderService.PlaceResult result =
                orderService.placeOrder(authentication.getName(), request, idempotencyKey);

        if (result.replayed()) {
            return ResponseEntity.ok().header("Idempotent-Replay", "true").body(result.order());
        }
        return ResponseEntity.status(HttpStatus.CREATED).body(result.order());
    }

    @GetMapping
    public List<CustomerOrder> mine(Authentication authentication) {
        return orderService.myOrders(authentication.getName());
    }

    @GetMapping("/{id}")
    public CustomerOrder get(@PathVariable String id, Authentication authentication) {
        return orderService.getOrder(authentication.getName(), isAdmin(authentication), id);
    }

    @PostMapping("/{id}/cancel")
    public CustomerOrder cancel(@PathVariable String id, Authentication authentication) {
        return orderService.cancelOrder(authentication.getName(), isAdmin(authentication), id);
    }

    private boolean isAdmin(Authentication authentication) {
        return authentication.getAuthorities().stream()
                .anyMatch(a -> "ROLE_ADMIN".equals(a.getAuthority()));
    }
}
