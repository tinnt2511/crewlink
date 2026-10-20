package vn.crewlink.chat.internal;

import java.util.UUID;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Component;
import vn.crewlink.storage.RecordFilePolicy;

/**
 * Tệp đính kèm chat gắn với hội thoại (owner_record_id = conversation_id). Chỉ hai thành viên hội thoại đọc/ghi
 * được — STORAGE_READ cho cả công ty xem tệp, quá rộng với tin nhắn riêng. Storage gọi policy này cả lúc lưu
 * lẫn lúc sinh signed URL.
 */
@Component
class ChatFilePolicy implements RecordFilePolicy {

	static final String MODULE = "CHAT";

	private final ChatConversationRepository conversations;

	ChatFilePolicy(ChatConversationRepository conversations) {
		this.conversations = conversations;
	}

	@Override
	public String module() {
		return MODULE;
	}

	@Override
	public boolean canRead(UUID tenantId, UUID conversationId) {
		return isParticipant(conversationId);
	}

	@Override
	public boolean canWrite(UUID tenantId, UUID conversationId) {
		return isParticipant(conversationId);
	}

	private boolean isParticipant(UUID conversationId) {
		Authentication auth = SecurityContextHolder.getContext().getAuthentication();
		if (!(auth instanceof JwtAuthenticationToken jwt) || jwt.getToken().getSubject() == null) {
			return false;
		}
		UUID me = UUID.fromString(jwt.getToken().getSubject());
		return conversations.findById(conversationId).map(c -> c.hasParticipant(me)).orElse(false);
	}
}
