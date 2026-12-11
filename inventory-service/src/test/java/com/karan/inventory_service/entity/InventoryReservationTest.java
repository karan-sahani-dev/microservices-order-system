package com.karan.inventory_service.entity;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class InventoryReservationTest {

    private static InventoryReservation pending() {
        return new InventoryReservation(7L, 303L, 2, 1L);
    }

    @Test
    void constructor_startsPending() {
        InventoryReservation reservation = pending();

        assertThat(reservation.getOrderId()).isEqualTo(7L);
        assertThat(reservation.getProductId()).isEqualTo(303L);
        assertThat(reservation.getQuantity()).isEqualTo(2);
        assertThat(reservation.getUserId()).isEqualTo(1L);
        assertThat(reservation.getStatus()).isEqualTo(ReservationStatus.PENDING);
        assertThat(reservation.getRejectionReason()).isNull();
    }

    @Test
    void constructor_rejectsInvalidValues() {
        assertThatThrownBy(() -> new InventoryReservation(null, 303L, 1, 1L))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new InventoryReservation(7L, 0L, 1, 1L))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new InventoryReservation(7L, 303L, 0, 1L))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new InventoryReservation(7L, 303L, 1, -1L))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void markReserved_whenPending_setsReserved() {
        InventoryReservation reservation = pending();

        reservation.markReserved();

        assertThat(reservation.getStatus()).isEqualTo(ReservationStatus.RESERVED);
        assertThat(reservation.getRejectionReason()).isNull();
    }

    @Test
    void markRejected_whenPending_storesReason() {
        InventoryReservation reservation = pending();

        reservation.markRejected("INSUFFICIENT_STOCK");

        assertThat(reservation.getStatus()).isEqualTo(ReservationStatus.REJECTED);
        assertThat(reservation.getRejectionReason()).isEqualTo("INSUFFICIENT_STOCK");
    }

    @Test
    void markRejected_requiresReasonOf1To64Characters() {
        assertThatThrownBy(() -> pending().markRejected(null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> pending().markRejected("  "))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> pending().markRejected("x".repeat(65)))
                .isInstanceOf(IllegalArgumentException.class);

        InventoryReservation reservation = pending();
        reservation.markRejected("x".repeat(64));
        assertThat(reservation.getStatus()).isEqualTo(ReservationStatus.REJECTED);
    }

    @Test
    void finalOutcome_cannotChange() {
        InventoryReservation reserved = pending();
        reserved.markReserved();

        assertThatThrownBy(reserved::markReserved)
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> reserved.markRejected("INSUFFICIENT_STOCK"))
                .isInstanceOf(IllegalStateException.class);

        InventoryReservation rejected = pending();
        rejected.markRejected("PRODUCT_NOT_FOUND");

        assertThatThrownBy(rejected::markReserved)
                .isInstanceOf(IllegalStateException.class);
        assertThat(rejected.getRejectionReason()).isEqualTo("PRODUCT_NOT_FOUND");
    }
}
