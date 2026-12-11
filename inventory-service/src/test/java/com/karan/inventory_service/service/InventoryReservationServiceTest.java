package com.karan.inventory_service.service;

import com.karan.inventory_service.entity.InventoryReservation;
import com.karan.inventory_service.entity.ReservationStatus;
import com.karan.inventory_service.event.OrderPlacedEvent;
import com.karan.inventory_service.repository.InventoryReservationRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class InventoryReservationServiceTest {

    @Mock
    private InventoryReservationRepository reservationRepository;

    @Mock
    private InventoryService inventoryService;

    @InjectMocks
    private InventoryReservationService reservationService;

    private static OrderPlacedEvent orderPlaced(long orderId, long productId, int quantity, long userId) {
        OrderPlacedEvent event = new OrderPlacedEvent();
        event.setOrderId(orderId);
        event.setProductId(productId);
        event.setQuantity(quantity);
        event.setUserId(userId);
        return event;
    }

    // Pehli lookup: koi reservation nahi; insert ke baad reload: PENDING row
    private void givenNewReservation(InventoryReservation inserted) {
        when(reservationRepository.findById(7L))
                .thenReturn(Optional.empty(), Optional.of(inserted));
    }

    @Test
    void reserveForOrder_newOrderWithStock_marksReserved() {
        givenNewReservation(new InventoryReservation(7L, 303L, 2, 1L));
        when(inventoryService.tryReserveStock(303L, 2)).thenReturn(StockReservationResult.RESERVED);

        InventoryReservation result = reservationService.reserveForOrder(orderPlaced(7L, 303L, 2, 1L));

        assertThat(result.getStatus()).isEqualTo(ReservationStatus.RESERVED);
        verify(reservationRepository).insertReservation(7L, 303L, 2, 1L);
    }

    @Test
    void reserveForOrder_insufficientStock_marksRejectedWithReason() {
        givenNewReservation(new InventoryReservation(7L, 303L, 999, 1L));
        when(inventoryService.tryReserveStock(303L, 999))
                .thenReturn(StockReservationResult.INSUFFICIENT_STOCK);

        InventoryReservation result = reservationService.reserveForOrder(orderPlaced(7L, 303L, 999, 1L));

        assertThat(result.getStatus()).isEqualTo(ReservationStatus.REJECTED);
        assertThat(result.getRejectionReason()).isEqualTo("INSUFFICIENT_STOCK");
    }

    @Test
    void reserveForOrder_unknownProduct_marksRejectedWithReason() {
        givenNewReservation(new InventoryReservation(7L, 404L, 1, 1L));
        when(inventoryService.tryReserveStock(404L, 1))
                .thenReturn(StockReservationResult.PRODUCT_NOT_FOUND);

        InventoryReservation result = reservationService.reserveForOrder(orderPlaced(7L, 404L, 1, 1L));

        assertThat(result.getStatus()).isEqualTo(ReservationStatus.REJECTED);
        assertThat(result.getRejectionReason()).isEqualTo("PRODUCT_NOT_FOUND");
    }

    @Test
    void reserveForOrder_replayOfReservedOrder_returnsSavedOutcomeWithoutReservingAgain() {
        InventoryReservation existing = new InventoryReservation(7L, 303L, 1, 1L);
        existing.markReserved();
        when(reservationRepository.findById(7L)).thenReturn(Optional.of(existing));

        InventoryReservation result = reservationService.reserveForOrder(orderPlaced(7L, 303L, 1, 1L));

        assertThat(result).isSameAs(existing);
        verifyNoInteractions(inventoryService);
        verify(reservationRepository, never()).insertReservation(anyLong(), anyLong(), anyInt(), anyLong());
    }

    @Test
    void reserveForOrder_replayOfRejectedOrder_keepsRejection() {
        InventoryReservation existing = new InventoryReservation(9L, 303L, 999, 1L);
        existing.markRejected("INSUFFICIENT_STOCK");
        when(reservationRepository.findById(9L)).thenReturn(Optional.of(existing));

        InventoryReservation result = reservationService.reserveForOrder(orderPlaced(9L, 303L, 999, 1L));

        assertThat(result.getStatus()).isEqualTo(ReservationStatus.REJECTED);
        verifyNoInteractions(inventoryService);
    }

    @Test
    void reserveForOrder_replayWithDifferentDetails_throwsIllegalArgument() {
        InventoryReservation existing = new InventoryReservation(7L, 303L, 1, 1L);
        existing.markReserved();
        when(reservationRepository.findById(7L)).thenReturn(Optional.of(existing));

        assertThatThrownBy(() -> reservationService.reserveForOrder(orderPlaced(7L, 303L, 99, 1L)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Conflicting");
        verifyNoInteractions(inventoryService);
    }

    @Test
    void reserveForOrder_existingPendingReservation_throwsIllegalState() {
        when(reservationRepository.findById(7L))
                .thenReturn(Optional.of(new InventoryReservation(7L, 303L, 1, 1L)));

        assertThatThrownBy(() -> reservationService.reserveForOrder(orderPlaced(7L, 303L, 1, 1L)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("not final");
        verifyNoInteractions(inventoryService);
    }

    @Test
    void reserveForOrder_whenInsertedRowDisappears_throwsIllegalState() {
        when(reservationRepository.findById(7L)).thenReturn(Optional.empty());
        when(inventoryService.tryReserveStock(303L, 1)).thenReturn(StockReservationResult.RESERVED);

        assertThatThrownBy(() -> reservationService.reserveForOrder(orderPlaced(7L, 303L, 1, 1L)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("disappeared");
    }
}
