-- Expenses and each person's share of them. See docs/DATABASE_SCHEMA.md sections 2.1, 3.7 and 3.8.
-- Every amount is an integer number of paise.

CREATE TABLE expenses (
    id                   BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    circle_id            BIGINT UNSIGNED NOT NULL,
    description          VARCHAR(120)    NOT NULL,
    amount_minor         BIGINT          NOT NULL,
    paid_by_member_id    BIGINT UNSIGNED NOT NULL,
    category             VARCHAR(20)     NOT NULL,
    expense_date         DATE            NOT NULL,
    note                 VARCHAR(500)    NULL,
    split_type           VARCHAR(10)     NOT NULL,
    created_by_member_id BIGINT UNSIGNED NOT NULL,
    idempotency_key      CHAR(36)        NULL,
    version              INT             NOT NULL DEFAULT 0,
    created_at           DATETIME(6)     NOT NULL,
    updated_at           DATETIME(6)     NOT NULL,
    deleted_at           DATETIME(6)     NULL,
    -- Single-column on purpose (docs/DATABASE_SCHEMA.md 2.1): set only by the server.
    deleted_by_member_id BIGINT UNSIGNED NULL,
    PRIMARY KEY (id),
    -- A retried request with the same key finds the first row instead of creating a second.
    CONSTRAINT uq_expense_idem UNIQUE (circle_id, idempotency_key),
    -- The target of the composite foreign key from expense_splits.
    CONSTRAINT uq_expense_id_circle UNIQUE (id, circle_id),
    CONSTRAINT fk_expenses_circle FOREIGN KEY (circle_id) REFERENCES circles (id) ON DELETE CASCADE,
    -- Composite keys: the payer and the creator must be members of this expense's own circle.
    CONSTRAINT fk_expenses_paid_by FOREIGN KEY (paid_by_member_id, circle_id)
        REFERENCES circle_members (id, circle_id) ON DELETE RESTRICT,
    CONSTRAINT fk_expenses_created_by FOREIGN KEY (created_by_member_id, circle_id)
        REFERENCES circle_members (id, circle_id) ON DELETE RESTRICT,
    CONSTRAINT fk_expenses_deleted_by FOREIGN KEY (deleted_by_member_id)
        REFERENCES circle_members (id) ON DELETE SET NULL,
    CONSTRAINT ck_expenses_amount CHECK (amount_minor BETWEEN 1 AND 10000000000),
    CONSTRAINT ck_expenses_category
        CHECK (category IN ('FOOD', 'TRAVEL', 'HOME', 'SHOPPING', 'ENTERTAINMENT', 'OTHER')),
    CONSTRAINT ck_expenses_split_type CHECK (split_type IN ('EQUAL', 'EXACT', 'PERCENT', 'SHARES')),
    INDEX ix_expenses_list (circle_id, deleted_at, expense_date DESC, id DESC),
    INDEX ix_expenses_paid_by (paid_by_member_id),
    INDEX ix_expenses_category (circle_id, category)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

CREATE TABLE expense_splits (
    id          BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    expense_id  BIGINT UNSIGNED NOT NULL,
    -- Copied from the expense. It lets both foreign keys below include the circle.
    circle_id   BIGINT UNSIGNED NOT NULL,
    member_id   BIGINT UNSIGNED NOT NULL,
    share_minor BIGINT          NOT NULL,
    -- What was entered: NULL (equal), paise (exact), basis points (percent), hundredths of a share (shares).
    split_value BIGINT          NULL,
    PRIMARY KEY (id),
    CONSTRAINT uq_split_expense_member UNIQUE (expense_id, member_id),
    -- A split must name the same circle as its expense...
    CONSTRAINT fk_splits_expense FOREIGN KEY (expense_id, circle_id)
        REFERENCES expenses (id, circle_id) ON DELETE CASCADE,
    -- ...and its member must belong to that circle. Together these make it impossible for
    -- a member of one circle to appear in another circle's expense.
    CONSTRAINT fk_splits_member FOREIGN KEY (member_id, circle_id)
        REFERENCES circle_members (id, circle_id) ON DELETE RESTRICT,
    CONSTRAINT ck_splits_share CHECK (share_minor >= 0),
    INDEX ix_splits_member (member_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;
