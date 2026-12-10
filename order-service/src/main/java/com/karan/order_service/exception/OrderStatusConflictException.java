package com.karan.order_service.exception;

// Final order status ko opposite outcome se change karne ki koshish.
// Retry se kabhi theek nahi hoga, isliye record seedha DLT mein jayega.
public class OrderStatusConflictException extends RuntimeException {

    public OrderStatusConflictException(String message) {
        super(message);
    }
}
