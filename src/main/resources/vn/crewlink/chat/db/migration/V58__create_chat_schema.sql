-- Migration: V58__create_chat_schema.sql
-- Module: chat
-- Chat 1-1 giữa hai tài khoản (users.id). Push đi qua module notification (template CHAT_MESSAGE),
-- nên chat không giữ bảng FCM token riêng.

-- Mỗi cặp người dùng có đúng một hội thoại.
-- Quy ước user_a_id < user_b_id (so sánh uuid của PostgreSQL) để A->B và B->A cùng trỏ về một dòng;
-- tạo bằng INSERT ... ON CONFLICT nên hai người bấm "Nhắn tin" cùng lúc không sinh trùng.
CREATE TABLE chat_conversations (
    id               UUID        PRIMARY KEY,
    user_a_id        UUID        NOT NULL REFERENCES users (id),
    user_b_id        UUID        NOT NULL REFERENCES users (id),
    last_message_id  UUID,
    last_message_at  TIMESTAMPTZ,
    created_at       TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at       TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT chk_chat_pair_order CHECK (user_a_id < user_b_id),
    CONSTRAINT uq_chat_pair        UNIQUE (user_a_id, user_b_id)
);

-- Trạng thái riêng của từng người trong hội thoại (mỗi hội thoại đúng 2 dòng).
CREATE TABLE chat_participants (
    conversation_id       UUID        NOT NULL REFERENCES chat_conversations (id) ON DELETE CASCADE,
    user_id               UUID        NOT NULL REFERENCES users (id),
    last_read_message_id  UUID,
    hidden_at             TIMESTAMPTZ,
    is_muted              BOOLEAN     NOT NULL DEFAULT FALSE,
    PRIMARY KEY (conversation_id, user_id)
);

CREATE TABLE chat_messages (
    id               UUID         PRIMARY KEY,
    conversation_id  UUID         NOT NULL REFERENCES chat_conversations (id) ON DELETE CASCADE,
    sender_id        UUID         NOT NULL REFERENCES users (id),
    content          TEXT         NOT NULL,
    type             VARCHAR(10)  NOT NULL DEFAULT 'TEXT',
    recalled_at      TIMESTAMPTZ,
    created_at       TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at       TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT chk_chat_message_type CHECK (type IN ('TEXT', 'IMAGE', 'FILE'))
);

-- Phân trang lịch sử theo cursor (created_at, id) và danh sách hội thoại của một người.
CREATE INDEX idx_chat_messages_conv_time ON chat_messages (conversation_id, created_at DESC, id DESC);
CREATE INDEX idx_chat_participants_user  ON chat_participants (user_id);
CREATE INDEX idx_chat_conversations_b    ON chat_conversations (user_b_id);
