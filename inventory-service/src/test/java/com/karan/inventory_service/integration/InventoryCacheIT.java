package com.karan.inventory_service.integration;

import com.karan.inventory_service.exception.InsufficientStockException;
import com.karan.inventory_service.service.InventoryQueryService;
import com.karan.inventory_service.service.InventoryService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;


import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

// Redis cache-aside aur commit ke baad eviction.
class InventoryCacheIT extends AbstractIntegrationTest {

    @Autowired
    private InventoryService inventoryService;

    @Autowired
    private InventoryQueryService inventoryQueryService;

    @Autowired
    private StringRedisTemplate redis;

    private static String cacheKey(long productId) {
        return "inventory-stock::" + productId;
    }

    // RedisCacheConfig immediateWrites use karta hai: put/evict method return hone se
    // pehle Redis mein ho chuke hote hain, isliye turant check (intezaar nahi).
    // Writes phir se asynchronous hue toh ye tests fail honge (Day 22 finding).
    private void assertCached(long productId) {
        assertThat(redis.hasKey(cacheKey(productId))).isTrue();
    }

    private void assertEvicted(long productId) {
        assertThat(redis.hasKey(cacheKey(productId))).isFalse();
    }

    @Test
    void read_populatesCacheAndSuccessfulReservationEvictsIt() {
        long productId = nextId();
        inventoryService.addStock(productId, 5);

        inventoryQueryService.getInventory(productId);

        assertCached(productId);
        assertThat(redis.opsForValue().get(cacheKey(productId)))
                .contains("\"availableQuantity\":5");
        assertThat(redis.getExpire(cacheKey(productId))).isPositive();

        inventoryService.reserveStock(productId, 1);

        assertEvicted(productId);
        assertThat(inventoryQueryService.getInventory(productId).getAvailableQuantity()).isEqualTo(4);
    }

    @Test
    void failedReservation_keepsCachedEntry() {
        long productId = nextId();
        inventoryService.addStock(productId, 2);
        inventoryQueryService.getInventory(productId);
        assertCached(productId);

        assertThatThrownBy(() -> inventoryService.reserveStock(productId, 99))
                .isInstanceOf(InsufficientStockException.class);

        assertCached(productId);
    }

    @Test
    void addingStock_evictsCachedEntry() {
        long productId = nextId();
        inventoryService.addStock(productId, 2);
        inventoryQueryService.getInventory(productId);
        assertCached(productId);

        inventoryService.addStock(productId, 3);

        assertEvicted(productId);
        assertThat(inventoryQueryService.getInventory(productId).getQuantity()).isEqualTo(5);
    }
}
