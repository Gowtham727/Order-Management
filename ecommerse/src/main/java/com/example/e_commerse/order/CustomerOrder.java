package com.example.e_commerse.order;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.Instant;
import java.util.List;

@Document(collection = "orders")
@Data
@AllArgsConstructor
@NoArgsConstructor
public class CustomerOrder {
    @Id
    private String id;

    @Indexed
    private String username;

    private List<OrderItem> items;

    // Rounded to cents. Prices are doubles in this project; use BigDecimal/Decimal128 for real money.
    private double total;

    private OrderStatus status;
    private Instant createdAt;
    private Instant updatedAt;
}
