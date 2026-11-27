-- Circles, their members, invitations and the activity log.
-- See docs/DATABASE_SCHEMA.md sections 2.1 and 3.4 to 3.6, 3.12.

CREATE TABLE circles (
    id                 BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    name               VARCHAR(60)     NOT NULL,
    description        VARCHAR(200)    NULL,
    icon               VARCHAR(20)     NOT NULL,
    currency           CHAR(3)         NOT NULL DEFAULT 'INR',
    simplify_debts     BOOLEAN         NOT NULL DEFAULT TRUE,
    created_by_user_id BIGINT UNSIGNED NOT NULL,
    version            INT             NOT NULL DEFAULT 0,
    created_at         DATETIME(6)     NOT NULL,
    updated_at         DATETIME(6)     NOT NULL,
    deleted_at         DATETIME(6)     NULL,
    PRIMARY KEY (id),
    CONSTRAINT fk_circles_created_by FOREIGN KEY (created_by_user_id) REFERENCES users (id) ON DELETE RESTRICT,
    CONSTRAINT ck_circles_currency CHECK (currency = 'INR'),
    INDEX ix_circles_deleted_at (deleted_at)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

CREATE TABLE circle_members (
    id           BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    circle_id    BIGINT UNSIGNED NOT NULL,
    user_id      BIGINT UNSIGNED NULL,
    display_name VARCHAR(80)     NOT NULL,
    role         VARCHAR(10)     NOT NULL,
    status       VARCHAR(10)     NOT NULL,
    joined_at    DATETIME(6)     NOT NULL,
    left_at      DATETIME(6)     NULL,
    PRIMARY KEY (id),
    -- One membership per user per circle. MySQL allows many NULLs, so placeholders do not collide.
    CONSTRAINT uq_member_circle_user UNIQUE (circle_id, user_id),
    -- The target of every composite foreign key that pins a member to its own circle.
    CONSTRAINT uq_member_id_circle UNIQUE (id, circle_id),
    CONSTRAINT fk_members_circle FOREIGN KEY (circle_id) REFERENCES circles (id) ON DELETE CASCADE,
    CONSTRAINT fk_members_user FOREIGN KEY (user_id) REFERENCES users (id) ON DELETE RESTRICT,
    CONSTRAINT ck_members_role CHECK (role IN ('ADMIN', 'MEMBER')),
    CONSTRAINT ck_members_status CHECK (status IN ('ACTIVE', 'LEFT', 'REMOVED')),
    INDEX ix_members_user_status (user_id, status),
    INDEX ix_members_circle_status (circle_id, status)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

CREATE TABLE invitations (
    id                   BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    circle_id            BIGINT UNSIGNED NOT NULL,
    member_id            BIGINT UNSIGNED NOT NULL,
    token_hash           CHAR(64)        NOT NULL,
    created_by_member_id BIGINT UNSIGNED NOT NULL,
    expires_at           DATETIME(6)     NOT NULL,
    accepted_at          DATETIME(6)     NULL,
    accepted_by_user_id  BIGINT UNSIGNED NULL,
    revoked_at           DATETIME(6)     NULL,
    created_at           DATETIME(6)     NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT uq_invitation_token_hash UNIQUE (token_hash),
    CONSTRAINT fk_invitations_circle FOREIGN KEY (circle_id) REFERENCES circles (id) ON DELETE CASCADE,
    -- Composite keys: the invited member and the inviter must both belong to this invitation's circle.
    CONSTRAINT fk_invitations_member FOREIGN KEY (member_id, circle_id)
        REFERENCES circle_members (id, circle_id) ON DELETE CASCADE,
    CONSTRAINT fk_invitations_created_by FOREIGN KEY (created_by_member_id, circle_id)
        REFERENCES circle_members (id, circle_id) ON DELETE RESTRICT,
    CONSTRAINT fk_invitations_accepted_by FOREIGN KEY (accepted_by_user_id) REFERENCES users (id) ON DELETE SET NULL,
    INDEX ix_invitations_member (member_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

CREATE TABLE activity_logs (
    id              BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    circle_id       BIGINT UNSIGNED NOT NULL,
    -- Single-column and nullable on purpose (docs/DATABASE_SCHEMA.md 2.1): set only by the server.
    actor_member_id BIGINT UNSIGNED NULL,
    type            VARCHAR(40)     NOT NULL,
    entity_type     VARCHAR(20)     NULL,
    entity_id       BIGINT UNSIGNED NULL,
    details         JSON            NOT NULL,
    created_at      DATETIME(6)     NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT fk_activity_circle FOREIGN KEY (circle_id) REFERENCES circles (id) ON DELETE CASCADE,
    CONSTRAINT fk_activity_actor FOREIGN KEY (actor_member_id) REFERENCES circle_members (id) ON DELETE SET NULL,
    INDEX ix_activity_circle (circle_id, id DESC)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;
