package com.karan.order_service.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

// Outbox publisher ke @Scheduled method ko enable karta hai.
@Configuration
@EnableScheduling
public class SchedulingConfig {
}
