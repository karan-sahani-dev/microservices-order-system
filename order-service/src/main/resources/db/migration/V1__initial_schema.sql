-- Day 20 tak Hibernate (ddl-auto=update) ne jo schema banaya tha, wahi.
-- Purane databases baseline (version 1) ho jaate hain; naye database par ye chalta hai.

CREATE TABLE orders (
    id         BIGINT      NOT NULL AUTO_INCREMENT,
    created_at DATETIME(6) NOT NULL,
    product_id BIGINT      NOT NULL,
    quantity   INT         NOT NULL,
    status     ENUM ('CANCELLED', 'CONFIRMED', 'PENDING') NOT NULL,
    user_id    BIGINT      NOT NULL,
    PRIMARY KEY (id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

CREATE TABLE outbox_events (
    id           BIGINT       NOT NULL AUTO_INCREMENT,
    aggregate_id BIGINT       NOT NULL,
    attempts     INT          NOT NULL,
    created_at   DATETIME(6)  NOT NULL,
    event_type   VARCHAR(64)  NOT NULL,
    last_error   VARCHAR(500) NULL,
    message_key  VARCHAR(64)  NOT NULL,
    payload      TEXT         NOT NULL,
    published_at DATETIME(6)  NULL,
    topic        VARCHAR(128) NOT NULL,
    PRIMARY KEY (id),
    KEY idx_outbox_published_at (published_at, id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;
