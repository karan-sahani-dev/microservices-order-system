package com.karan.inventory_service.integration;

import com.karan.inventory_service.entity.Inventory;
import com.karan.inventory_service.service.InventoryService;
import com.karan.inventory_service.service.StockReservationResult;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

// Real MySQL par native upsert aur conditional UPDATE ka behaviour.
class InventoryStockSqlIT extends AbstractIntegrationTest {

    @Autowired
    private InventoryService inventoryService;

    @Test
    void addStock_createsRowThenIncrementsQuantity() {
        long productId = nextId();

        Inventory created = inventoryService.addStock(productId, 5);
        Inventory incremented = inventoryService.addStock(productId, 3);

        assertThat(created.getQuantity()).isEqualTo(5);
        assertThat(incremented.getQuantity()).isEqualTo(8);
        assertThat(incremented.getReservedQuantity()).isZero();
        assertThat(incremented.getId()).isEqualTo(created.getId());
    }

    @Test
    void tryReserveStock_allowsExactlyAvailableQuantityThenRejects() {
        long productId = nextId();
        inventoryService.addStock(productId, 3);

        assertThat(inventoryService.tryReserveStock(productId, 3))
                .isEqualTo(StockReservationResult.RESERVED);
        assertThat(inventoryService.tryReserveStock(productId, 1))
                .isEqualTo(StockReservationResult.INSUFFICIENT_STOCK);

        Inventory inventory = inventoryService.getInventory(productId);
        assertThat(inventory.getReservedQuantity()).isEqualTo(3);
        assertThat(inventory.getAvailableQuantity()).isZero();
    }

    @Test
    void tryReserveStock_forUnknownProduct_returnsProductNotFound() {
        assertThat(inventoryService.tryReserveStock(nextId(), 1))
                .isEqualTo(StockReservationResult.PRODUCT_NOT_FOUND);
    }

    @Test
    void concurrentReservations_neverOversell() throws Exception {
        long productId = nextId();
        inventoryService.addStock(productId, 10);

        int threads = 20;
        ExecutorService executor = Executors.newFixedThreadPool(threads);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<StockReservationResult>> results = new ArrayList<>();

        try {
            for (int i = 0; i < threads; i++) {
                results.add(executor.submit(() -> {
                    start.await();
                    return inventoryService.tryReserveStock(productId, 1);
                }));
            }

            // Saare threads ek saath reserve karne ki koshish karte hain
            start.countDown();

            int reserved = 0;
            int insufficient = 0;
            for (Future<StockReservationResult> result : results) {
                StockReservationResult outcome = result.get(30, TimeUnit.SECONDS);
                if (outcome == StockReservationResult.RESERVED) {
                    reserved++;
                } else if (outcome == StockReservationResult.INSUFFICIENT_STOCK) {
                    insufficient++;
                }
            }

            assertThat(reserved).isEqualTo(10);
            assertThat(insufficient).isEqualTo(10);

            Inventory inventory = inventoryService.getInventory(productId);
            assertThat(inventory.getReservedQuantity()).isEqualTo(10);
            assertThat(inventory.getAvailableQuantity()).isZero();
        } finally {
            executor.shutdownNow();
        }
    }
}
