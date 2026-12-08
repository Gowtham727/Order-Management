package com.example.e_commerse.order;

import com.example.e_commerse.entity.Products;
import com.example.e_commerse.exception.ApiException;
import com.example.e_commerse.idempotency.IdempotencyService;
import com.example.e_commerse.payment.MockPaymentService;
import com.mongodb.client.MongoClient;
import com.mongodb.client.MongoClients;
import org.bson.Document;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.SimpleMongoClientDatabaseFactory;

import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * Proves the "no overselling" claim against a REAL MongoDB.
 *
 * Needs a MongoDB reachable at MONGO_TEST_URI (default mongodb://localhost:27017). When none is
 * reachable the tests are skipped, not failed, so a plain `mvn test` still works offline.
 * CI starts a Mongo service container, so there they always run.
 *
 * Run locally:  docker run -d -p 27017:27017 mongo:7   then   mvn test
 */
class OrderConcurrencyTest {

    private static MongoClient client;
    private static MongoTemplate template;
    private static boolean mongoAvailable;

    private StockService stockService;
    private OrderService orderService;

    @BeforeAll
    static void connect() {
        String uri = System.getenv().getOrDefault("MONGO_TEST_URI", "mongodb://localhost:27017");
        try {
            client = MongoClients.create(uri + (uri.contains("?") ? "&" : "/?") + "serverSelectionTimeoutMS=2000");
            client.getDatabase("admin").runCommand(new Document("ping", 1));
            template = new MongoTemplate(new SimpleMongoClientDatabaseFactory(client, "e_commerse_concurrency_test"));
            mongoAvailable = true;
        } catch (Exception e) {
            mongoAvailable = false;
        }
    }

    @AfterAll
    static void disconnect() {
        if (mongoAvailable) {
            template.getDb().drop();
        }
        if (client != null) {
            client.close();
        }
    }

    @BeforeEach
    void setUp() {
        assumeTrue(mongoAvailable, "No MongoDB reachable - skipping concurrency tests");
        template.dropCollection(Products.class);
        template.dropCollection(CustomerOrder.class);
        stockService = new StockService(template);
        orderService = new OrderService(template, stockService, new MockPaymentService(0.0),
                Mockito.mock(IdempotencyService.class));
    }

    private int stockOf(String productId) {
        return template.findById(productId, Products.class).getStock();
    }

    private PlaceOrderRequest oneOf(String productId) {
        return new PlaceOrderRequest(List.of(new OrderItemRequest(productId, 1)));
    }

    /** Starts all tasks at the same instant and returns how many orders succeeded / ran out of stock. */
    private int[] race(int threads, String productId) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch go = new CountDownLatch(1);
        AtomicInteger ok = new AtomicInteger();
        AtomicInteger soldOut = new AtomicInteger();
        List<Future<?>> futures = new java.util.ArrayList<>();

        for (int i = 0; i < threads; i++) {
            final String user = "user" + i;
            futures.add(pool.submit(() -> {
                ready.countDown();
                go.await();
                try {
                    orderService.placeOrder(user, oneOf(productId), null);
                    ok.incrementAndGet();
                } catch (ApiException e) {
                    if (e.getStatus().value() == 409) {
                        soldOut.incrementAndGet();
                    } else {
                        throw e;
                    }
                }
                return null;
            }));
        }
        ready.await();
        go.countDown();
        for (Future<?> f : futures) {
            f.get(30, TimeUnit.SECONDS);
        }
        pool.shutdown();
        return new int[]{ok.get(), soldOut.get()};
    }

    @Test
    void fiftyBuyersRaceForTenUnits_exactlyTenSucceed_andStockEndsAtZero() throws Exception {
        Products product = template.save(new Products(null, "Limited Mug", 12.0, "", 10));

        int[] result = race(50, product.getId());

        assertEquals(10, result[0], "orders that succeeded");
        assertEquals(40, result[1], "orders rejected as sold out");
        assertEquals(0, stockOf(product.getId()), "final stock");
        assertEquals(10, template.count(new org.springframework.data.mongodb.core.query.Query(), CustomerOrder.class));
    }

    @Test
    void twoBuyersRaceForTheLastUnit_onlyOneWins() throws Exception {
        Products product = template.save(new Products(null, "Last One", 5.0, "", 1));

        int[] result = race(2, product.getId());

        assertEquals(1, result[0]);
        assertEquals(1, result[1]);
        assertEquals(0, stockOf(product.getId()));
    }

    @Test
    void cancellingTheSameOrderManyTimesAtOnce_returnsStockExactlyOnce() throws Exception {
        Products product = template.save(new Products(null, "Cap", 8.0, "", 5));
        String orderId = orderService.placeOrder("alice", oneOf(product.getId()), null).order().getId();
        assertEquals(4, stockOf(product.getId()));

        int threads = 20;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch go = new CountDownLatch(1);
        List<Future<?>> futures = new java.util.ArrayList<>();
        for (int i = 0; i < threads; i++) {
            futures.add(pool.submit(() -> {
                go.await();
                orderService.cancelOrder("alice", false, orderId);
                return null;
            }));
        }
        go.countDown();
        for (Future<?> f : futures) {
            f.get(30, TimeUnit.SECONDS);
        }
        pool.shutdown();

        assertEquals(5, stockOf(product.getId()), "stock restored once, not 20 times");
        assertEquals(OrderStatus.CANCELLED, template.findById(orderId, CustomerOrder.class).getStatus());
    }

    @Test
    void paymentAlwaysFails_stockIsFullyReleased() {
        Products product = template.save(new Products(null, "Cursed Mug", 9.0, "", 3));
        OrderService failingPayments = new OrderService(template, stockService, new MockPaymentService(1.0),
                Mockito.mock(IdempotencyService.class));

        CustomerOrder order = failingPayments.placeOrder("alice", oneOf(product.getId()), null).order();

        assertEquals(OrderStatus.PAYMENT_FAILED, order.getStatus());
        assertEquals(3, stockOf(product.getId()));
    }
}
