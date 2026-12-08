package com.example.e_commerse.exception;

import java.time.Instant;

/** Consistent error body: { timestamp, status, error, message }. */
public record ApiError(Instant timestamp, int status, String error, String message) {
}
