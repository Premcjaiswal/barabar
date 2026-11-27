-- Settlements: a record that one member paid another. See docs/DATABASE_SCHEMA.md sections 2.1 and 3.9.
-- Recording one moves no money; it only changes balances. Amounts are integer paise.

CREATE TABLE settlements (
    id                   BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    circle_id            BIGINT UNSIGNED NOT NULL,
    -- The payer.
    from_member_id       BIGINT UNSIGNED NOT NULL,
    -- The receiver.
    to_member_id         BIGINT UNSIGNED NOT NULL,
    amount_minor         BIGINT          NOT NULL,
    settled_on           DATE            NOT NULL,
    note                 VARCHAR(200)    NULL,
    created_by_member_id BIGINT UNSIGNED NOT NULL,
    idempotency_key      CHAR(36)        NULL,
    created_at           DATETIME(6)     NOT NULL,
    deleted_at           DATETIME(6)     NULL,
    PRIMARY KEY (id),
    -- A retried request with the same key finds the first row instead of creating a second.
    CONSTRAINT uq_settlement_idem UNIQUE (circle_id, idempotency_key),
    CONSTRAINT fk_settlements_circle FOREIGN KEY (circle_id) REFERENCES circles (id) ON DELETE CASCADE,
    -- Composite keys: payer, receiver and creator must all be members of this settlement's own circle.
    CONSTRAINT fk_settlements_from FOREIGN KEY (from_member_id, circle_id)
        REFERENCES circle_members (id, circle_id) ON DELETE RESTRICT,
    CONSTRAINT fk_settlements_to FOREIGN KEY (to_member_id, circle_id)
        REFERENCES circle_members (id, circle_id) ON DELETE RESTRICT,
    CONSTRAINT fk_settlements_created_by FOREIGN KEY (created_by_member_id, circle_id)
        REFERENCES circle_members (id, circle_id) ON DELETE RESTRICT,
    CONSTRAINT ck_settlements_amount CHECK (amount_minor BETWEEN 1 AND 10000000000),
    CONSTRAINT ck_settlements_parties CHECK (from_member_id <> to_member_id),
    INDEX ix_settlements_list (circle_id, deleted_at, settled_on DESC, id DESC),
    INDEX ix_settlements_from (from_member_id),
    INDEX ix_settlements_to (to_member_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;
