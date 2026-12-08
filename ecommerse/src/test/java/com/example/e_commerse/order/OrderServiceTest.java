package com.example.e_commerse.order;

import com.example.e_commerse.entity.Products;
import com.example.e_commerse.exception.ApiException;
import com.example.e_commerse.idempotency.IdempotencyService;
import com.example.e_commerse.payment.MockPaymentService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.data.mongodb.core.FindAndModifyOptions;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.UpdateDefinition;
import org.springframework.http.HttpStatus;

import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class OrderServiceTest {

    @Mock
    MongoTemplate mongoTemplate;
    @Mock
    StockService stockService;
    @Mock
    MockPaymentService paymentService;
    @Mock
    IdempotencyService idempotencyService;

    private OrderService service;

    @BeforeEach
    void setUp() {
        service = new OrderService(mongoTemplate, stockService, paymentService, idempotencyService);

        // saving assigns an id the first time, like MongoDB does
        when(mongoTemplate.save(any(CustomerOrder.class))).thenAnswer(inv -> {
            CustomerOrder order = inv.getArgument(0);
            if (order.getId() == null) {
                order.setId("order-1");
            }
            return order;
        });
        when(paymentService.charge(anyString(), anyDouble())).thenReturn(true);
        when(mongoTemplate.findById("p1", Products.class)).thenReturn(new Products("p1", "Mug", 10.5, "", 100));
        when(mongoTemplate.findById("p2", Products.class)).thenReturn(new Products("p2", "Cap", 20.0, "", 100));
        when(stockService.tryReserve(anyString(), anyInt())).thenReturn(true);
    }

    private PlaceOrderRequest request(OrderItemRequest... items) {
        return new PlaceOrderRequest(List.of(items));
    }

    private CustomerOrder existingOrder(String id, String owner, OrderStatus status) {
        Instant now = Instant.now();
        return new CustomerOrder(id, owner, List.of(new OrderItem("p1", "Mug", 10.5, 2)), 21.0, status, now, now);
    }

    private void cancelUpdateReturns(CustomerOrder result) {
        when(mongoTemplate.findAndModify(any(Query.class), any(UpdateDefinition.class),
                any(FindAndModifyOptions.class), eq(CustomerOrder.class))).thenReturn(result);
    }

    // --------------------------------------------------------------- place

    @Test
    void place_success_reservesStock_andConfirmsOrder() {
        OrderService.PlaceResult result = service.placeOrder("alice", request(new OrderItemRequest("p1", 2)), null);

        CustomerOrder order = result.order();
        assertFalse(result.replayed());
        assertEquals(OrderStatus.CONFIRMED, order.getStatus());
        assertEquals("alice", order.getUsername());
        assertEquals(21.0, order.getTotal());
        assertEquals(1, order.getItems().size());
        assertEquals(2, order.getItems().get(0).getQuantity());
        verify(stockService).tryReserve("p1", 2);
        verify(stockService, never()).release(anyString(), anyInt());
    }

    @Test
    void place_mergesDuplicateLinesIntoOneReservation() {
        service.placeOrder("alice", request(new OrderItemRequest("p1", 2), new OrderItemRequest("p1", 3)), null);

        verify(stockService, times(1)).tryReserve("p1", 5);
    }

    @Test
    void place_insufficientStock_givesBackEarlierReservations_andFailsWith409() {
        when(stockService.tryReserve("p2", 1)).thenReturn(false);

        ApiException ex = assertThrows(ApiException.class, () ->
                service.placeOrder("alice", request(new OrderItemRequest("p1", 1), new OrderItemRequest("p2", 1)), null));

        assertEquals(HttpStatus.CONFLICT, ex.getStatus());
        verify(stockService).release("p1", 1);
        verify(stockService, never()).release(eq("p2"), anyInt());
        verify(mongoTemplate, never()).save(any(CustomerOrder.class));
        verify(paymentService, never()).charge(anyString(), anyDouble());
    }

    @Test
    void place_paymentDeclined_marksFailed_andReleasesStock() {
        when(paymentService.charge(anyString(), anyDouble())).thenReturn(false);

        CustomerOrder order = service.placeOrder("alice", request(new OrderItemRequest("p1", 2)), null).order();

        assertEquals(OrderStatus.PAYMENT_FAILED, order.getStatus());
        verify(stockService).release("p1", 2);
    }

    @Test
    void place_paymentThrows_isTreatedAsFailedPayment() {
        when(paymentService.charge(anyString(), anyDouble())).thenThrow(new IllegalStateException("gateway down"));

        CustomerOrder order = service.placeOrder("alice", request(new OrderItemRequest("p1", 2)), null).order();

        assertEquals(OrderStatus.PAYMENT_FAILED, order.getStatus());
        verify(stockService).release("p1", 2);
    }

    @Test
    void place_unknownProduct_is404_andReservesNothing() {
        when(mongoTemplate.findById("nope", Products.class)).thenReturn(null);

        ApiException ex = assertThrows(ApiException.class,
                () -> service.placeOrder("alice", request(new OrderItemRequest("nope", 1)), null));

        assertEquals(HttpStatus.NOT_FOUND, ex.getStatus());
        verify(stockService, never()).tryReserve(anyString(), anyInt());
    }

    @Test
    void place_rejectsEmptyOrNullRequest() {
        assertEquals(HttpStatus.BAD_REQUEST, assertThrows(ApiException.class,
                () -> service.placeOrder("alice", new PlaceOrderRequest(List.of()), null)).getStatus());
        assertEquals(HttpStatus.BAD_REQUEST, assertThrows(ApiException.class,
                () -> service.placeOrder("alice", null, null)).getStatus());
    }

    @Test
    void place_rejectsQuantityOutsideOneToHundred() {
        assertEquals(HttpStatus.BAD_REQUEST, assertThrows(ApiException.class,
                () -> service.placeOrder("alice", request(new OrderItemRequest("p1", 0)), null)).getStatus());
        assertEquals(HttpStatus.BAD_REQUEST, assertThrows(ApiException.class,
                () -> service.placeOrder("alice", request(new OrderItemRequest("p1", 101)), null)).getStatus());
    }

    // --------------------------------------------------------- idempotency

    @Test
    void place_withoutKey_neverTouchesIdempotencyStore() {
        service.placeOrder("alice", request(new OrderItemRequest("p1", 1)), null);
        service.placeOrder("alice", request(new OrderItemRequest("p1", 1)), "   ");

        verifyNoInteractions(idempotencyService);
    }

    @Test
    void place_withNewKey_rememberesTheCreatedOrder() {
        when(idempotencyService.begin("alice", "k1"))
                .thenReturn(new IdempotencyService.Result(IdempotencyService.State.NEW, null));

        OrderService.PlaceResult result =
                service.placeOrder("alice", request(new OrderItemRequest("p1", 1)), "k1");

        assertFalse(result.replayed());
        verify(idempotencyService).complete("alice", "k1", "order-1");
        verify(idempotencyService, never()).abort(anyString(), anyString());
    }

    @Test
    void place_retryWithSameKey_returnsOriginalOrder_andDoesNotTouchStock() {
        when(idempotencyService.begin("alice", "k1"))
                .thenReturn(new IdempotencyService.Result(IdempotencyService.State.COMPLETED, "o-9"));
        CustomerOrder original = existingOrder("o-9", "alice", OrderStatus.CONFIRMED);
        when(mongoTemplate.findById("o-9", CustomerOrder.class)).thenReturn(original);

        OrderService.PlaceResult result =
                service.placeOrder("alice", request(new OrderItemRequest("p1", 1)), "k1");

        assertTrue(result.replayed());
        assertSame(original, result.order());
        verify(stockService, never()).tryReserve(anyString(), anyInt());
        verify(mongoTemplate, never()).save(any(CustomerOrder.class));
    }

    @Test
    void place_whileSameKeyIsStillRunning_failsWith409() {
        when(idempotencyService.begin("alice", "k1"))
                .thenReturn(new IdempotencyService.Result(IdempotencyService.State.IN_PROGRESS, null));

        ApiException ex = assertThrows(ApiException.class,
                () -> service.placeOrder("alice", request(new OrderItemRequest("p1", 1)), "k1"));

        assertEquals(HttpStatus.CONFLICT, ex.getStatus());
        verify(stockService, never()).tryReserve(anyString(), anyInt());
    }

    @Test
    void place_failureFreesTheKeySoTheClientCanRetry() {
        when(idempotencyService.begin("alice", "k1"))
                .thenReturn(new IdempotencyService.Result(IdempotencyService.State.NEW, null));
        when(stockService.tryReserve("p1", 1)).thenReturn(false);

        assertThrows(ApiException.class,
                () -> service.placeOrder("alice", request(new OrderItemRequest("p1", 1)), "k1"));

        verify(idempotencyService).abort("alice", "k1");
        verify(idempotencyService, never()).complete(anyString(), anyString(), anyString());
    }

    @Test
    void place_rejectsOverlongKey() {
        String tooLong = "k".repeat(101);

        ApiException ex = assertThrows(ApiException.class,
                () -> service.placeOrder("alice", request(new OrderItemRequest("p1", 1)), tooLong));

        assertEquals(HttpStatus.BAD_REQUEST, ex.getStatus());
        verifyNoInteractions(idempotencyService);
    }

    // -------------------------------------------------------------- cancel

    @Test
    void cancel_confirmedOrder_releasesItsStockOnce() {
        when(mongoTemplate.findById("o1", CustomerOrder.class)).thenReturn(existingOrder("o1", "alice", OrderStatus.CONFIRMED));
        cancelUpdateReturns(existingOrder("o1", "alice", OrderStatus.CANCELLED));

        CustomerOrder result = service.cancelOrder("alice", false, "o1");

        assertEquals(OrderStatus.CANCELLED, result.getStatus());
        verify(stockService, times(1)).release("p1", 2);
    }

    @Test
    void cancel_whenAnotherRequestAlreadyCancelled_returnsOrder_withoutReleasingAgain() {
        CustomerOrder alreadyCancelled = existingOrder("o1", "alice", OrderStatus.CANCELLED);
        when(mongoTemplate.findById("o1", CustomerOrder.class)).thenReturn(alreadyCancelled);
        cancelUpdateReturns(null); // we lost the race: nothing matched status = CONFIRMED

        CustomerOrder result = service.cancelOrder("alice", false, "o1");

        assertEquals(OrderStatus.CANCELLED, result.getStatus());
        verify(stockService, never()).release(anyString(), anyInt());
    }

    @Test
    void cancel_paymentFailedOrder_is409() {
        when(mongoTemplate.findById("o1", CustomerOrder.class)).thenReturn(existingOrder("o1", "alice", OrderStatus.PAYMENT_FAILED));
        cancelUpdateReturns(null);

        ApiException ex = assertThrows(ApiException.class, () -> service.cancelOrder("alice", false, "o1"));

        assertEquals(HttpStatus.CONFLICT, ex.getStatus());
        verify(stockService, never()).release(anyString(), anyInt());
    }

    @Test
    void cancel_someoneElsesOrder_looksLikeNotFound() {
        when(mongoTemplate.findById("o1", CustomerOrder.class)).thenReturn(existingOrder("o1", "alice", OrderStatus.CONFIRMED));

        ApiException ex = assertThrows(ApiException.class, () -> service.cancelOrder("mallory", false, "o1"));

        assertEquals(HttpStatus.NOT_FOUND, ex.getStatus());
        verify(stockService, never()).release(anyString(), anyInt());
    }

    @Test
    void cancel_adminMayCancelAnyonesOrder() {
        when(mongoTemplate.findById("o1", CustomerOrder.class)).thenReturn(existingOrder("o1", "alice", OrderStatus.CONFIRMED));
        cancelUpdateReturns(existingOrder("o1", "alice", OrderStatus.CANCELLED));

        CustomerOrder result = service.cancelOrder("root", true, "o1");

        assertEquals(OrderStatus.CANCELLED, result.getStatus());
        verify(stockService).release("p1", 2);
    }

    @Test
    void cancel_missingOrder_is404() {
        when(mongoTemplate.findById("nope", CustomerOrder.class)).thenReturn(null);

        ApiException ex = assertThrows(ApiException.class, () -> service.cancelOrder("alice", false, "nope"));

        assertEquals(HttpStatus.NOT_FOUND, ex.getStatus());
    }

    // ----------------------------------------------------------------- get

    @Test
    void getOrder_ownerAndAdminCanReadIt_othersCannot() {
        CustomerOrder order = existingOrder("o1", "alice", OrderStatus.CONFIRMED);
        when(mongoTemplate.findById("o1", CustomerOrder.class)).thenReturn(order);

        assertSame(order, service.getOrder("alice", false, "o1"));
        assertSame(order, service.getOrder("root", true, "o1"));
        assertEquals(HttpStatus.NOT_FOUND,
                assertThrows(ApiException.class, () -> service.getOrder("mallory", false, "o1")).getStatus());
    }
}
