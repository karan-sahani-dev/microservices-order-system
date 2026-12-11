package com.karan.inventory_service.service;

import com.karan.inventory_service.entity.Inventory;
import com.karan.inventory_service.exception.InsufficientStockException;
import com.karan.inventory_service.exception.InventoryNotFoundException;
import com.karan.inventory_service.repository.InventoryRepository;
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
class InventoryServiceTest {

    @Mock
    private InventoryRepository inventoryRepository;

    @InjectMocks
    private InventoryService inventoryService;

    @Test
    void tryReserveStock_whenRowUpdated_returnsReserved() {
        when(inventoryRepository.reserveStock(303L, 2)).thenReturn(1);

        assertThat(inventoryService.tryReserveStock(303L, 2))
                .isEqualTo(StockReservationResult.RESERVED);
        verify(inventoryRepository, never()).findByProductId(anyLong());
    }

    @Test
    void tryReserveStock_whenProductMissing_returnsProductNotFound() {
        when(inventoryRepository.reserveStock(404L, 1)).thenReturn(0);
        when(inventoryRepository.findByProductId(404L)).thenReturn(Optional.empty());

        assertThat(inventoryService.tryReserveStock(404L, 1))
                .isEqualTo(StockReservationResult.PRODUCT_NOT_FOUND);
    }

    @Test
    void tryReserveStock_whenNotEnoughStock_returnsInsufficientStock() {
        when(inventoryRepository.reserveStock(303L, 999)).thenReturn(0);
        when(inventoryRepository.findByProductId(303L))
                .thenReturn(Optional.of(new Inventory(303L, 10)));

        assertThat(inventoryService.tryReserveStock(303L, 999))
                .isEqualTo(StockReservationResult.INSUFFICIENT_STOCK);
    }

    @Test
    void tryReserveStock_rejectsInvalidInputBeforeDatabase() {
        assertThatThrownBy(() -> inventoryService.tryReserveStock(0L, 1))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> inventoryService.tryReserveStock(303L, 0))
                .isInstanceOf(IllegalArgumentException.class);
        verifyNoInteractions(inventoryRepository);
    }

    @Test
    void reserveStock_whenRowUpdated_returnsInventory() {
        Inventory inventory = new Inventory(303L, 10);
        when(inventoryRepository.reserveStock(303L, 1)).thenReturn(1);
        when(inventoryRepository.findByProductId(303L)).thenReturn(Optional.of(inventory));

        assertThat(inventoryService.reserveStock(303L, 1)).isSameAs(inventory);
    }

    @Test
    void reserveStock_whenNotEnoughStock_throwsInsufficientStock() {
        when(inventoryRepository.reserveStock(303L, 999)).thenReturn(0);
        when(inventoryRepository.findByProductId(303L))
                .thenReturn(Optional.of(new Inventory(303L, 10)));

        assertThatThrownBy(() -> inventoryService.reserveStock(303L, 999))
                .isInstanceOf(InsufficientStockException.class)
                .hasMessageContaining("303");
    }

    @Test
    void reserveStock_whenProductMissing_throwsNotFound() {
        when(inventoryRepository.reserveStock(404L, 1)).thenReturn(0);
        when(inventoryRepository.findByProductId(404L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> inventoryService.reserveStock(404L, 1))
                .isInstanceOf(InventoryNotFoundException.class);
    }

    @Test
    void getInventory_whenMissing_throwsNotFound() {
        when(inventoryRepository.findByProductId(404L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> inventoryService.getInventory(404L))
                .isInstanceOf(InventoryNotFoundException.class)
                .hasMessageContaining("404");
    }

    @Test
    void getInventory_rejectsInvalidProductId() {
        assertThatThrownBy(() -> inventoryService.getInventory(-1L))
                .isInstanceOf(IllegalArgumentException.class);
        verifyNoInteractions(inventoryRepository);
    }

    @Test
    void addStock_upsertsAndReturnsCurrentInventory() {
        Inventory inventory = new Inventory(303L, 15);
        when(inventoryRepository.findByProductId(303L)).thenReturn(Optional.of(inventory));

        assertThat(inventoryService.addStock(303L, 5)).isSameAs(inventory);
        verify(inventoryRepository).addStock(303L, 5);
    }

    @Test
    void addStock_rejectsNonPositiveQuantity() {
        assertThatThrownBy(() -> inventoryService.addStock(303L, 0))
                .isInstanceOf(IllegalArgumentException.class);
        verify(inventoryRepository, never()).addStock(anyLong(), anyInt());
    }
}
