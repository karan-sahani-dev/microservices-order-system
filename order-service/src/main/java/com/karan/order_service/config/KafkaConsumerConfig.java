package com.karan.order_service.config;

import com.karan.order_service.exception.OrderStatusConflictException;
import jakarta.validation.ConstraintViolationException;
import lombok.extern.slf4j.Slf4j;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.common.TopicPartition;
import org.apache.kafka.common.serialization.StringSerializer;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.NestedExceptionUtils;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.core.ProducerFactory;
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.util.backoff.ExponentialBackOff;
import tools.jackson.core.JacksonException;

import java.util.Map;

@Slf4j
@Configuration
public class KafkaConsumerConfig {

    @Bean
    public DefaultErrorHandler kafkaErrorHandler(
            ProducerFactory<String, Object> producerFactory,
            @Value("${app.kafka.retry.initial-interval-ms}") long initialIntervalMs,
            @Value("${app.kafka.retry.multiplier}") double multiplier,
            @Value("${app.kafka.retry.max-interval-ms}") long maxIntervalMs,
            @Value("${app.kafka.retry.max-elapsed-ms}") long maxElapsedMs) {

        // Listener message ko String ke roop mein padhta hai, isliye DLT
        // mein bhi same String bina JSON re-encoding ke jayegi.
        // Ye template bean nahi hai, taaki Boot ka default KafkaTemplate
        // (OrderEventPublisher wala) disable na ho.
        KafkaTemplate<String, Object> dltTemplate = new KafkaTemplate<>(
                producerFactory.copyWithConfigurationOverride(Map.of(
                        ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG,
                        StringSerializer.class
                ))
        );

        // Failed record ko DLT ke same partition mein bhejo.
        var recoverer = new DeadLetterPublishingRecoverer(
                dltTemplate,
                (record, exception) -> {
                    log.warn(
                            "Sending record to DLT: topic={}, partition={}, offset={}, key={}, reason={}",
                            record.topic(),
                            record.partition(),
                            record.offset(),
                            record.key(),
                            NestedExceptionUtils.getMostSpecificCause(exception).getMessage()
                    );
                    return new TopicPartition(
                            record.topic() + ".DLT",
                            record.partition()
                    );
                }
        );

        // DLT publish fail ho toh record lose nahi hoga; dobara retry hoga.
        recoverer.setFailIfSendResultIsError(true);

        // Temporary failures ke liye badhta hua delay: 2s, 4s, 8s ... max 30s.
        // Order abhi commit nahi hua (OrderNotYetAvailableException) toh
        // ~5 minute tak retry; phir bhi na mile toh DLT.
        ExponentialBackOff backOff =
                new ExponentialBackOff(initialIntervalMs, multiplier);
        backOff.setMaxInterval(maxIntervalMs);
        backOff.setMaxElapsedTime(maxElapsedMs);

        var errorHandler = new DefaultErrorHandler(recoverer, backOff);

        // Permanent failures: retry se kabhi theek nahi honge, seedha DLT.
        // - JacksonException: invalid JSON
        // - ConstraintViolationException: event validation fail
        // - IllegalArgumentException: outcome details order se match nahi karte
        // - OrderStatusConflictException: final status ka opposite outcome
        errorHandler.addNotRetryableExceptions(
                JacksonException.class,
                ConstraintViolationException.class,
                IllegalArgumentException.class,
                OrderStatusConflictException.class
        );

        return errorHandler;
    }
}
