package vn.crewlink.chat.internal;

import java.io.IOException;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

/**
 * Realtime chính đi qua WebSocket (/app/chat.*); các API gửi/đọc/thu hồi ở đây vẫn đẩy sự kiện WebSocket
 * như bình thường để client không giữ được kết nối (hoặc Postman) dùng cùng một luồng.
 *
 * <p>Cố ý không có {@code @PreAuthorize}: chat là chức năng chung cho mọi tài khoản đăng nhập, không phân quyền
 * theo role. Ranh giới truy cập nằm ở dữ liệu (chỉ thành viên hội thoại, cùng công ty) trong {@link ChatService}.
 */
@RestController
@RequestMapping("/api/chat")
class ChatController {

	private final ChatService chatService;
	private final ChatRealtime realtime;

	ChatController(ChatService chatService, ChatRealtime realtime) {
		this.chatService = chatService;
		this.realtime = realtime;
	}

	/** Danh bạ để chọn người nhắn tin; nhân viên thường không gọi được API nhân viên/IAM vì thiếu quyền. */
	@GetMapping("/contacts")
	ContactPage contacts(@AuthenticationPrincipal Jwt jwt, @RequestParam(required = false) String q,
			@RequestParam(required = false) Integer page, @RequestParam(required = false) Integer size) {
		return chatService.contacts(userId(jwt), q, page, size);
	}

	@GetMapping("/conversations")
	List<ConversationView> listConversations(@AuthenticationPrincipal Jwt jwt) {
		return chatService.listConversations(userId(jwt));
	}

	@PostMapping("/conversations")
	ConversationView openConversation(@AuthenticationPrincipal Jwt jwt, @RequestBody OpenConversationRequest request) {
		return chatService.openConversation(userId(jwt), request.otherUserId());
	}

	@GetMapping("/conversations/{conversationId}/messages")
	MessagePage history(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID conversationId,
			@RequestParam(required = false) UUID before, @RequestParam(required = false) Integer limit) {
		return chatService.getHistory(userId(jwt), conversationId, before, limit);
	}

	@GetMapping("/conversations/{conversationId}/messages/search")
	List<MessageView> search(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID conversationId,
			@RequestParam("q") String keyword) {
		return chatService.search(userId(jwt), conversationId, keyword);
	}

	@PostMapping("/conversations/{conversationId}/messages")
	@ResponseStatus(HttpStatus.CREATED)
	MessageView send(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID conversationId,
			@RequestBody SendMessageRequest body) {
		MessageView message = chatService.sendMessage(userId(jwt),
				new SendMessageRequest(conversationId, null, body.content(), body.type(), body.clientMsgId()));
		realtime.messageCreated(message);
		return message;
	}

	/** Ảnh/tệp ≤ 10 MB, multipart: file, caption?, clientMsgId?. Đẩy realtime như tin chữ. */
	@PostMapping(value = "/conversations/{conversationId}/attachments", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
	@ResponseStatus(HttpStatus.CREATED)
	MessageView sendAttachment(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID conversationId,
			@RequestParam("file") MultipartFile file, @RequestParam(required = false) String caption,
			@RequestParam(required = false) String clientMsgId) throws IOException {
		MessageView message = chatService.sendAttachment(userId(jwt), conversationId, file.getOriginalFilename(),
				file.getInputStream(), file.getSize(), caption, clientMsgId);
		realtime.messageCreated(message);
		return message;
	}

	/** URL có chữ ký sống 10 phút để <img>/tải tệp — thẻ img không gửi được header Authorization. */
	@GetMapping("/messages/{messageId}/attachment")
	AttachmentLink attachment(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID messageId) {
		return chatService.attachmentLink(userId(jwt), messageId);
	}

	@PostMapping("/conversations/{conversationId}/read")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	void markRead(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID conversationId, @RequestBody ReadRequest body) {
		realtime.read(chatService.markRead(userId(jwt), conversationId, body.messageId()));
	}

	@PostMapping("/messages/{messageId}/recall")
	MessageView recall(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID messageId) {
		MessageView message = chatService.recall(userId(jwt), messageId);
		realtime.messageRecalled(message);
		return message;
	}

	@PostMapping("/conversations/{conversationId}/hide")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	void hide(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID conversationId) {
		chatService.hide(userId(jwt), conversationId);
	}

	private static UUID userId(Jwt jwt) {
		return UUID.fromString(jwt.getSubject());
	}
}
