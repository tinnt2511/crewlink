package vn.crewlink.chat;

import java.time.Instant;
import java.util.UUID;

/**
 * Phát sau khi một tin nhắn chat được lưu. Không mang nội dung tin: listener cần nội dung thì đọc lại
 * từ Postgres, để payload trong event_publication không giữ bản sao tin nhắn riêng tư.
 */
public record ChatMessageSent(UUID messageId, UUID conversationId, UUID senderId, UUID recipientId, Instant occurredAt) {
}
