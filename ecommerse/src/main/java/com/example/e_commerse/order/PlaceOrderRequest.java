package com.example.e_commerse.order;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;

import java.util.List;

public record PlaceOrderRequest(@NotEmpty @Valid List<OrderItemRequest> items) {
}
