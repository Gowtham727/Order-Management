package com.example.e_commerse.order;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/** One line of an order. Name and price are copied at order time so later catalog edits don't change history. */
@Data
@AllArgsConstructor
@NoArgsConstructor
public class OrderItem {
    private String productId;
    private String productName;
    private double unitPrice;
    private int quantity;
}
