package com.karan.order_service.service;

import com.karan.order_service.entity.Order;
import com.karan.order_service.entity.OrderStatus;
import com.karan.order_service.entity.OutboxEvent;
import com.karan.order_service.repository.OrderRepository;
import com.karan.order_service.repository.OutboxEventRepository;
import jakarta.persistence.EntityNotFoundException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class OrderServiceTest {

    @Mock
    private OrderRepository orderRepository;

    @Mock
    private OutboxEventRepository outboxRepository;

    private final JsonMapper jsonMapper = JsonMapper.builder().build();

    private OrderService orderService;

    @BeforeEach
    void setUp() {
        orderService = new OrderService(orderRepository, outboxRepository, jsonMapper);
        ReflectionTestUtils.setField(orderService, "orderPlacedTopic", "order-placed");
    }

    @Test
    void createOrder_savesPendingOrderAndOutboxEvent() {
        // Database IDENTITY id ko simulate karte hain
        when(orderRepository.save(any(Order.class))).thenAnswer(invocation -> {
            Order order = invocation.getArgument(0);
            ReflectionTestUtils.setField(order, "id", 11L);
            return order;
        });

        Order saved = orderService.createOrder(1L, 303L, 2);

        assertThat(saved.getId()).isEqualTo(11L);
        assertThat(saved.getStatus()).isEqualTo(OrderStatus.PENDING);

        ArgumentCaptor<OutboxEvent> captor = ArgumentCaptor.forClass(OutboxEvent.class);
        verify(outboxRepository).save(captor.capture());

        OutboxEvent outbox = captor.getValue();
        assertThat(outbox.getAggregateId()).isEqualTo(11L);
        assertThat(outbox.getEventType()).isEqualTo("OrderPlaced");
        assertThat(outbox.getTopic()).isEqualTo("order-placed");
        assertThat(outbox.getMessageKey()).isEqualTo("11");
        assertThat(outbox.getPublishedAt()).isNull();
    }

    @Test
    void createOrder_payloadMatchesFormatConsumersExpect() {
        when(orderRepository.save(any(Order.class))).thenAnswer(invocation -> {
            Order order = invocation.getArgument(0);
            ReflectionTestUtils.setField(order, "id", 11L);
            return order;
        });

        orderService.createOrder(1L, 303L, 2);

        ArgumentCaptor<OutboxEvent> captor = ArgumentCaptor.forClass(OutboxEvent.class);
        verify(outboxRepository).save(captor.capture());

        // inventory aur notification exactly ye 4 fields padhte hain
        JsonNode payload = jsonMapper.readTree(captor.getValue().getPayload());
        assertThat(payload.size()).isEqualTo(4);
        assertThat(payload.get("orderId").asLong()).isEqualTo(11L);
        assertThat(payload.get("productId").asLong()).isEqualTo(303L);
        assertThat(payload.get("quantity").asInt()).isEqualTo(2);
        assertThat(payload.get("userId").asLong()).isEqualTo(1L);
    }

    @Test
    void createOrder_withInvalidQuantity_savesNothing() {
        assertThatThrownBy(() -> orderService.createOrder(1L, 303L, 0))
                .isInstanceOf(IllegalArgumentException.class);

        verifyNoInteractions(orderRepository, outboxRepository);
    }

    @Test
    void getOrderById_returnsExistingOrder() {
        Order order = new Order(1L, 303L, 1);
        when(orderRepository.findById(5L)).thenReturn(Optional.of(order));

        assertThat(orderService.getOrderById(5L)).isSameAs(order);
    }

    @Test
    void getOrderById_whenMissing_throwsNotFound() {
        when(orderRepository.findById(99L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> orderService.getOrderById(99L))
                .isInstanceOf(EntityNotFoundException.class)
                .hasMessageContaining("99");
    }
}
