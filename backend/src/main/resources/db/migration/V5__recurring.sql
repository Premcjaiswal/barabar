-- Repeating expenses: a template plus a schedule, from which a daily job creates ordinary
-- expenses. See docs/DATABASE_SCHEMA.md sections 2.1, 3.10 and 3.11 and docs/ARCHITECTURE.md 5.8.

CREATE TABLE recurring_expenses (
    id                   BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    circle_id            BIGINT UNSIGNED NOT NULL,
    description          VARCHAR(120)    NOT NULL,
    amount_minor         BIGINT          NOT NULL,
    paid_by_member_id    BIGINT UNSIGNED NOT NULL,
    category             VARCHAR(20)     NOT NULL,
    note                 VARCHAR(500)    NULL,
    split_type           VARCHAR(10)     NOT NULL,
    frequency            VARCHAR(10)     NOT NULL,
    -- Monthly only: the day of the month it falls on. A 31 runs on the last day of shorter months.
    anchor_day           TINYINT         NULL,
    start_date           DATE            NOT NULL,
    -- The date of the next expense to create.
    next_run_date        DATE            NOT NULL,
    end_date             DATE            NULL,
    status               VARCHAR(10)     NOT NULL,
    -- Set when the system paused it because someone in it is no longer in the circle.
    needs_attention      BOOLEAN         NOT NULL DEFAULT FALSE,
    created_by_member_id BIGINT UNSIGNED NOT NULL,
    version              INT             NOT NULL DEFAULT 0,
    created_at           DATETIME(6)     NOT NULL,
    updated_at           DATETIME(6)     NOT NULL,
    PRIMARY KEY (id),
    -- The target of the composite foreign key from recurring_expense_splits.
    CONSTRAINT uq_recurring_id_circle UNIQUE (id, circle_id),
    CONSTRAINT fk_recurring_circle FOREIGN KEY (circle_id) REFERENCES circles (id) ON DELETE CASCADE,
    -- Composite keys: the payer and the creator must be members of this template's own circle.
    CONSTRAINT fk_recurring_paid_by FOREIGN KEY (paid_by_member_id, circle_id)
        REFERENCES circle_members (id, circle_id) ON DELETE RESTRICT,
    CONSTRAINT fk_recurring_created_by FOREIGN KEY (created_by_member_id, circle_id)
        REFERENCES circle_members (id, circle_id) ON DELETE RESTRICT,
    CONSTRAINT ck_recurring_amount CHECK (amount_minor BETWEEN 1 AND 10000000000),
    CONSTRAINT ck_recurring_category
        CHECK (category IN ('FOOD', 'TRAVEL', 'HOME', 'SHOPPING', 'ENTERTAINMENT', 'OTHER')),
    CONSTRAINT ck_recurring_split_type CHECK (split_type IN ('EQUAL', 'EXACT', 'PERCENT', 'SHARES')),
    CONSTRAINT ck_recurring_frequency CHECK (frequency IN ('WEEKLY', 'MONTHLY')),
    CONSTRAINT ck_recurring_status CHECK (status IN ('ACTIVE', 'PAUSED', 'ENDED')),
    CONSTRAINT ck_recurring_anchor CHECK (anchor_day IS NULL OR anchor_day BETWEEN 1 AND 31),
    CONSTRAINT ck_recurring_dates CHECK (end_date IS NULL OR end_date >= start_date),
    INDEX ix_recurring_due (status, next_run_date),
    INDEX ix_recurring_circle (circle_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

CREATE TABLE recurring_expense_splits (
    id           BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    recurring_id BIGINT UNSIGNED NOT NULL,
    -- Copied from the template. It lets both foreign keys below include the circle.
    circle_id    BIGINT UNSIGNED NOT NULL,
    member_id    BIGINT UNSIGNED NOT NULL,
    -- What was entered, as in expense_splits: NULL (equal), paise, basis points or hundredths of a share.
    split_value  BIGINT          NULL,
    PRIMARY KEY (id),
    CONSTRAINT uq_recurring_split_member UNIQUE (recurring_id, member_id),
    CONSTRAINT fk_recurring_splits_template FOREIGN KEY (recurring_id, circle_id)
        REFERENCES recurring_expenses (id, circle_id) ON DELETE CASCADE,
    CONSTRAINT fk_recurring_splits_member FOREIGN KEY (member_id, circle_id)
        REFERENCES circle_members (id, circle_id) ON DELETE RESTRICT,
    INDEX ix_recurring_splits_member (member_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

-- An expense remembers the template that created it. Single-column on purpose
-- (docs/DATABASE_SCHEMA.md 2.1): set only by the server, and cleared when the template is deleted.
ALTER TABLE expenses
    ADD COLUMN recurring_id BIGINT UNSIGNED NULL AFTER split_type,
    ADD CONSTRAINT fk_expenses_recurring FOREIGN KEY (recurring_id)
        REFERENCES recurring_expenses (id) ON DELETE SET NULL,
    -- One expense per template per date: the job cannot create an occurrence twice, even if run twice at once.
    ADD CONSTRAINT uq_expense_recurrence UNIQUE (recurring_id, expense_date);
