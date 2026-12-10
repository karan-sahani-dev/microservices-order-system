package com.karan.order_service.service;

import com.karan.order_service.entity.Order;
import com.karan.order_service.entity.OutboxEvent;
import com.karan.order_service.event.OrderPlacedEvent;
import com.karan.order_service.repository.OrderRepository;
import com.karan.order_service.repository.OutboxEventRepository;
import jakarta.persistence.EntityNotFoundException;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class OrderService {

    private static final String ORDER_PLACED = "OrderPlaced";

    private final OrderRepository orderRepository;
    private final OutboxEventRepository outboxRepository;
    private final JsonMapper jsonMapper;

    @Value("${app.kafka.topics.order-placed}")
    private String orderPlacedTopic;

    // Order aur OrderPlaced event ek hi MySQL transaction mein save hote hain.
    // Kafka publish OutboxPublisher commit ke baad background mein karega.
    @Transactional
    public Order createOrder(Long userId, Long productId, int quantity) {
        Order order = new Order(userId, productId, quantity);

        Order savedOrder = orderRepository.save(order);

        OrderPlacedEvent event = new OrderPlacedEvent(
                savedOrder.getId(),
                savedOrder.getProductId(),
                savedOrder.getQuantity(),
                savedOrder.getUserId()
        );

        outboxRepository.save(new OutboxEvent(
                savedOrder.getId(),
                ORDER_PLACED,
                orderPlacedTopic,
                savedOrder.getId().toString(),
                jsonMapper.writeValueAsString(event)
        ));

        return savedOrder;
    }

    public Order getOrderById(Long id) {
        return orderRepository.findById(id)
                .orElseThrow(() -> new EntityNotFoundException(
                        "Order not found with id: " + id));
    }
}
