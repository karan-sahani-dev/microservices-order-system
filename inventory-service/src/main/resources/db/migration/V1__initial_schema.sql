-- Day 19 tak Hibernate (ddl-auto=update) ne jo schema banaya tha, wahi.
-- Purane databases baseline (version 1) ho jaate hain; naye database par ye chalta hai.

CREATE TABLE inventory (
    id                BIGINT NOT NULL AUTO_INCREMENT,
    product_id        BIGINT NOT NULL,
    quantity          INT    NOT NULL,
    reserved_quantity INT    NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_inventory_product_id (product_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

CREATE TABLE inventory_reservations (
    order_id         BIGINT      NOT NULL,
    product_id       BIGINT      NOT NULL,
    quantity         INT         NOT NULL,
    rejection_reason VARCHAR(64) NULL,
    status           ENUM ('PENDING', 'REJECTED', 'RESERVED') NOT NULL,
    user_id          BIGINT      NOT NULL,
    PRIMARY KEY (order_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;
