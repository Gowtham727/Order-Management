package com.example.e_commerse.payment;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MockPaymentServiceTest {

    @Test
    void failureRateZero_alwaysSucceeds() {
        MockPaymentService payments = new MockPaymentService(0.0);

        for (int i = 0; i < 1000; i++) {
            assertTrue(payments.charge("o" + i, 10.0));
        }
    }

    @Test
    void failureRateOne_alwaysFails() {
        MockPaymentService payments = new MockPaymentService(1.0);

        for (int i = 0; i < 1000; i++) {
            assertFalse(payments.charge("o" + i, 10.0));
        }
    }
}
