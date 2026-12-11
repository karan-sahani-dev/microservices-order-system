package com.karan.notification_service.event;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

// Stock reserve na ho paane par aane wale Kafka event ka data model
@Getter
@Setter
@NoArgsConstructor
public class InventoryRejectedEvent {

    @NotNull
    @Positive
    private Long orderId;

    @NotNull
    @Positive
    private Long productId;

    @NotNull
    @Positive
    private Integer quantity;

    @NotNull
    @Positive
    private Long userId;

    // INSUFFICIENT_STOCK ya PRODUCT_NOT_FOUND
    @NotBlank
    private String reason;
}
