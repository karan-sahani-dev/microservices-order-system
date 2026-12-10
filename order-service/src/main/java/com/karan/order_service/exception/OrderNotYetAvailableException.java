package com.karan.order_service.exception;

// Inventory outcome order commit hone se pehle aa sakta hai.
// Ye temporary situation hai, isliye Kafka listener isko retry karega.
public class OrderNotYetAvailableException extends RuntimeException {

    public OrderNotYetAvailableException(Long orderId) {
        super("Order not available yet: " + orderId);
    }
}
