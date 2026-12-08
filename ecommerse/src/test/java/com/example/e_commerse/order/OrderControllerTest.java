package com.example.e_commerse.order;

import com.example.e_commerse.exception.ApiException;
import com.example.e_commerse.exception.GlobalExceptionHandler;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.time.Instant;
import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Controller + validation + error format, with OrderService mocked. Authorization rules
 * (401/403) live in SecurityConfig and are not exercised here.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class OrderControllerTest {

    @Mock
    OrderService orderService;

    private MockMvc mockMvc;

    private final Authentication alice = new UsernamePasswordAuthenticationToken(
            "alice", null, List.of(new SimpleGrantedAuthority("ROLE_USER")));
    private final Authentication root = new UsernamePasswordAuthenticationToken(
            "root", null, List.of(new SimpleGrantedAuthority("ROLE_ADMIN")));

    private static final String ONE_ITEM = "{\"items\":[{\"productId\":\"p1\",\"quantity\":2}]}";

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.standaloneSetup(new OrderController(orderService))
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();
    }

    private CustomerOrder order(String id, OrderStatus status) {
        Instant now = Instant.now();
        return new CustomerOrder(id, "alice", List.of(new OrderItem("p1", "Mug", 10.5, 2)), 21.0, status, now, now);
    }

    @Test
    void post_newOrder_returns201() throws Exception {
        when(orderService.placeOrder(eq("alice"), any(PlaceOrderRequest.class), eq("key-1")))
                .thenReturn(new OrderService.PlaceResult(order("o1", OrderStatus.CONFIRMED), false));

        mockMvc.perform(post("/api/orders").principal(alice)
                        .header("Idempotency-Key", "key-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(ONE_ITEM))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").value("o1"))
                .andExpect(jsonPath("$.status").value("CONFIRMED"));
    }

    @Test
    void post_retryWithSameKey_returns200AndReplayHeader() throws Exception {
        when(orderService.placeOrder(eq("alice"), any(PlaceOrderRequest.class), eq("key-1")))
                .thenReturn(new OrderService.PlaceResult(order("o1", OrderStatus.CONFIRMED), true));

        mockMvc.perform(post("/api/orders").principal(alice)
                        .header("Idempotency-Key", "key-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(ONE_ITEM))
                .andExpect(status().isOk())
                .andExpect(header().string("Idempotent-Replay", "true"))
                .andExpect(jsonPath("$.id").value("o1"));
    }

    @Test
    void post_withoutKey_passesNullToTheService() throws Exception {
        when(orderService.placeOrder(eq("alice"), any(PlaceOrderRequest.class), eq(null)))
                .thenReturn(new OrderService.PlaceResult(order("o2", OrderStatus.CONFIRMED), false));

        mockMvc.perform(post("/api/orders").principal(alice)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(ONE_ITEM))
                .andExpect(status().isCreated());
    }

    @Test
    void post_emptyItemList_returns400WithStructuredError() throws Exception {
        mockMvc.perform(post("/api/orders").principal(alice)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"items\":[]}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.message").exists());

        verify(orderService, never()).placeOrder(any(), any(), any());
    }

    @Test
    void post_quantityZero_returns400() throws Exception {
        mockMvc.perform(post("/api/orders").principal(alice)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"items\":[{\"productId\":\"p1\",\"quantity\":0}]}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void post_malformedJson_returns400() throws Exception {
        mockMvc.perform(post("/api/orders").principal(alice)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{not json"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Malformed request body"));
    }

    @Test
    void post_insufficientStock_returns409WithTheServiceMessage() throws Exception {
        when(orderService.placeOrder(any(), any(), any()))
                .thenThrow(ApiException.conflict("Insufficient stock for: Mug"));

        mockMvc.perform(post("/api/orders").principal(alice)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(ONE_ITEM))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.status").value(409))
                .andExpect(jsonPath("$.message").value("Insufficient stock for: Mug"));
    }

    @Test
    void cancel_returnsTheCancelledOrder() throws Exception {
        when(orderService.cancelOrder("alice", false, "o1")).thenReturn(order("o1", OrderStatus.CANCELLED));

        mockMvc.perform(post("/api/orders/o1/cancel").principal(alice))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CANCELLED"));
    }

    @Test
    void get_unknownOrder_returns404() throws Exception {
        when(orderService.getOrder("alice", false, "nope")).thenThrow(ApiException.notFound("Order not found"));

        mockMvc.perform(get("/api/orders/nope").principal(alice))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("Order not found"));
    }

    @Test
    void get_asAdmin_tellsTheServiceTheCallerIsAdmin() throws Exception {
        when(orderService.getOrder("root", true, "o1")).thenReturn(order("o1", OrderStatus.CONFIRMED));

        mockMvc.perform(get("/api/orders/o1").principal(root))
                .andExpect(status().isOk());

        verify(orderService).getOrder("root", true, "o1");
    }

    @Test
    void list_returnsMyOrders() throws Exception {
        when(orderService.myOrders("alice")).thenReturn(List.of(order("o1", OrderStatus.CONFIRMED), order("o2", OrderStatus.CANCELLED)));

        mockMvc.perform(get("/api/orders").principal(alice))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].id").value("o1"));
    }
}
