package com.karan.inventory_service.entity;

import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class InventoryTest {

    @Test
    void constructor_startsWithNothingReserved() {
        Inventory inventory = new Inventory(303L, 10);

        assertThat(inventory.getProductId()).isEqualTo(303L);
        assertThat(inventory.getQuantity()).isEqualTo(10);
        assertThat(inventory.getReservedQuantity()).isZero();
        assertThat(inventory.getAvailableQuantity()).isEqualTo(10);
    }

    @Test
    void constructor_allowsZeroQuantity() {
        assertThat(new Inventory(303L, 0).getAvailableQuantity()).isZero();
    }

    @Test
    void constructor_rejectsInvalidValues() {
        assertThatThrownBy(() -> new Inventory(null, 10))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new Inventory(0L, 10))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new Inventory(303L, -1))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void availableQuantity_isQuantityMinusReserved() {
        Inventory inventory = new Inventory(303L, 20);
        // Reservation database UPDATE se hoti hai; yahan seedha set karte hain
        ReflectionTestUtils.setField(inventory, "reservedQuantity", 14);

        assertThat(inventory.getAvailableQuantity()).isEqualTo(6);
    }
}
