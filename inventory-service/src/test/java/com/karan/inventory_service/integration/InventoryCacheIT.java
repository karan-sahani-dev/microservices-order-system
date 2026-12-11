package com.karan.inventory_service.integration;

import com.karan.inventory_service.exception.InsufficientStockException;
import com.karan.inventory_service.service.InventoryQueryService;
import com.karan.inventory_service.service.InventoryService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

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

    // Spring Data Redis 4 (Lettuce) cache writes (put/evict) asynchronous hain:
    // command bhejke wait nahi karte, isliye Redis mein result aane ka thoda intezaar.
    private void awaitCached(long productId) {
        await().atMost(Duration.ofSeconds(5))
                .until(() -> redis.hasKey(cacheKey(productId)));
    }

    private void awaitEvicted(long productId) {
        await().atMost(Duration.ofSeconds(5))
                .until(() -> !redis.hasKey(cacheKey(productId)));
    }

    @Test
    void read_populatesCacheAndSuccessfulReservationEvictsIt() {
        long productId = nextId();
        inventoryService.addStock(productId, 5);

        inventoryQueryService.getInventory(productId);

        awaitCached(productId);
        assertThat(redis.opsForValue().get(cacheKey(productId)))
                .contains("\"availableQuantity\":5");
        assertThat(redis.getExpire(cacheKey(productId))).isPositive();

        inventoryService.reserveStock(productId, 1);

        awaitEvicted(productId);
        assertThat(inventoryQueryService.getInventory(productId).getAvailableQuantity()).isEqualTo(4);
    }

    @Test
    void failedReservation_keepsCachedEntry() {
        long productId = nextId();
        inventoryService.addStock(productId, 2);
        inventoryQueryService.getInventory(productId);
        awaitCached(productId);

        assertThatThrownBy(() -> inventoryService.reserveStock(productId, 99))
                .isInstanceOf(InsufficientStockException.class);

        // Koi late DEL bhi nahi aana chahiye: entry 500ms tak bani rehni chahiye
        await().during(Duration.ofMillis(500)).atMost(Duration.ofSeconds(2))
                .until(() -> redis.hasKey(cacheKey(productId)));
    }

    @Test
    void addingStock_evictsCachedEntry() {
        long productId = nextId();
        inventoryService.addStock(productId, 2);
        inventoryQueryService.getInventory(productId);
        awaitCached(productId);

        inventoryService.addStock(productId, 3);

        awaitEvicted(productId);
        assertThat(inventoryQueryService.getInventory(productId).getQuantity()).isEqualTo(5);
    }
}
