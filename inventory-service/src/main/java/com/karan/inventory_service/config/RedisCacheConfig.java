package com.karan.inventory_service.config;

import com.karan.inventory_service.dto.InventoryResponse;
import org.springframework.boot.cache.autoconfigure.CacheProperties;
import org.springframework.boot.cache.autoconfigure.RedisCacheManagerBuilderCustomizer;
import org.springframework.cache.annotation.EnableCaching;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.cache.RedisCacheConfiguration;
import org.springframework.data.redis.cache.RedisCacheWriter;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.serializer.JacksonJsonRedisSerializer;
import org.springframework.data.redis.serializer.RedisSerializationContext;
import org.springframework.data.redis.serializer.StringRedisSerializer;

@Configuration
@EnableCaching
public class RedisCacheConfig {
    @Bean
    public RedisCacheManagerBuilderCustomizer inventoryCacheCustomizer(
            CacheProperties cacheProperties,
            RedisConnectionFactory connectionFactory
    ) {
        JacksonJsonRedisSerializer<InventoryResponse> valueSerializer =
                new JacksonJsonRedisSerializer<>(InventoryResponse.class);

        RedisCacheConfiguration inventoryConfiguration =
                RedisCacheConfiguration.defaultCacheConfig()
                        .entryTtl(cacheProperties.getRedis().getTimeToLive())
                        .disableCachingNullValues()
                        .serializeKeysWith(
                                RedisSerializationContext.SerializationPair
                                        .fromSerializer(new StringRedisSerializer())
                        )
                        .serializeValuesWith(
                                RedisSerializationContext.SerializationPair
                                        .fromSerializer(valueSerializer)
                        );

        // Spring Data Redis 4 default mein cache put/evict asynchronous hain (Lettuce):
        // command bhejke wait nahi karta. immediateWrites: reservation return hone se
        // pehle purani stock entry Redis se hat chuki hogi.
        RedisCacheWriter cacheWriter = RedisCacheWriter.create(
                connectionFactory,
                writer -> writer.immediateWrites()
        );

        return builder -> builder
                .cacheWriter(cacheWriter)
                .withCacheConfiguration("inventory-stock", inventoryConfiguration)
                .transactionAware();
    }
}
