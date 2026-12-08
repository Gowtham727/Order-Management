package com.example.e_commerse.order;

/**
 * PENDING         stock reserved, payment not finished yet (short-lived)
 * CONFIRMED       paid; stock stays deducted
 * PAYMENT_FAILED  payment declined; stock was released
 * CANCELLED       cancelled after confirmation; stock was released
 */
public enum OrderStatus {
    PENDING,
    CONFIRMED,
    PAYMENT_FAILED,
    CANCELLED
}
