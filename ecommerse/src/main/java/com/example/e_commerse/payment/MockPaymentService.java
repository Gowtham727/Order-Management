package com.example.e_commerse.payment;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.util.concurrent.ThreadLocalRandom;

/**
 * Stand-in for a payment gateway. Fails with probability app.payment.failure-rate
 * (0.0 = never fails, 1.0 = always fails) so the failure path can be exercised on demand.
 */
@Service
public class MockPaymentService {

    private final double failureRate;

    public MockPaymentService(@Value("${app.payment.failure-rate:0.0}") double failureRate) {
        this.failureRate = failureRate;
    }

    /** @return true if the charge succeeded */
    public boolean charge(String orderId, double amount) {
        return ThreadLocalRandom.current().nextDouble() >= failureRate;
    }
}
