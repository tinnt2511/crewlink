-- Migration: V59__add_chat_attachments.sql
-- Module: chat
-- Tin IMAGE/FILE trỏ tới tệp trong stored_files (PRIVATE_SIGNED, gắn owner_module = 'CHAT', owner_record_id =
-- conversation_id). file_name giữ tên gốc để hiển thị: storage làm sạch tên về ASCII nên "Báo cáo.pdf" thành
-- "B_o_c_o.pdf". content là chú thích kèm tệp, có thể rỗng.

ALTER TABLE chat_messages
    ADD COLUMN file_id           UUID REFERENCES stored_files (id),
    ADD COLUMN file_name         VARCHAR(255),
    ADD COLUMN file_content_type VARCHAR(100),
    ADD COLUMN file_size         BIGINT;

-- TEXT không có tệp; IMAGE/FILE bắt buộc đủ thông tin tệp.
ALTER TABLE chat_messages ADD CONSTRAINT chk_chat_message_attachment CHECK (
    (type = 'TEXT' AND file_id IS NULL AND file_name IS NULL AND file_content_type IS NULL AND file_size IS NULL)
    OR (type IN ('IMAGE', 'FILE') AND file_id IS NOT NULL AND file_name IS NOT NULL
        AND file_content_type IS NOT NULL AND file_size > 0)
);
