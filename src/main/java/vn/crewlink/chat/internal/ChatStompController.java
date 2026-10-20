package vn.crewlink.chat.internal;

import java.security.Principal;
import java.util.NoSuchElementException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.messaging.handler.annotation.MessageExceptionHandler;
import org.springframework.messaging.handler.annotation.MessageMapping;
import org.springframework.messaging.handler.annotation.Payload;
import org.springframework.messaging.simp.annotation.SendToUser;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Controller;

/** Nhận khung STOMP từ client (địa chỉ /app/chat.*). Xác thực JWT đã làm ở CONNECT. */
@Controller
class ChatStompController {

	private static final Logger log = LoggerFactory.getLogger(ChatStompController.class);

	private final ChatService chatService;
	private final ChatRealtime realtime;

	ChatStompController(ChatService chatService, ChatRealtime realtime) {
		this.chatService = chatService;
		this.realtime = realtime;
	}

	/** Payload: {conversationId | recipientId, content, type?, clientMsgId?} */
	@MessageMapping("/chat.send")
	void send(@Payload SendMessageRequest request, Principal principal) {
		realtime.messageCreated(chatService.sendMessage(ChatPrincipal.userIdOf(principal), request));
	}

	/** Payload: {conversationId, messageId} */
	@MessageMapping("/chat.read")
	void read(@Payload ReadRequest request, Principal principal) {
		realtime.read(chatService.markRead(ChatPrincipal.userIdOf(principal), request.conversationId(), request.messageId()));
	}

	/** Payload: {conversationId, typing} */
	@MessageMapping("/chat.typing")
	void typing(@Payload TypingRequest request, Principal principal) {
		realtime.typing(chatService.typing(ChatPrincipal.userIdOf(principal), request.conversationId(), request.typing()));
	}

	/** Payload: {messageId} */
	@MessageMapping("/chat.recall")
	void recall(@Payload RecallRequest request, Principal principal) {
		realtime.messageRecalled(chatService.recall(ChatPrincipal.userIdOf(principal), request.messageId()));
	}

	/** STOMP không có HTTP status nên mã lỗi đi trong payload, cùng ý nghĩa với 400/403/404 của REST. */
	@MessageExceptionHandler({IllegalArgumentException.class, NoSuchElementException.class, AccessDeniedException.class})
	@SendToUser(destinations = ChatRealtime.ERRORS, broadcast = false)
	ChatErrorView handleChatError(Exception e) {
		String code = e instanceof NoSuchElementException ? "NOT_FOUND"
				: e instanceof AccessDeniedException ? "FORBIDDEN" : "BAD_REQUEST";
		return new ChatErrorView(code, e.getMessage());
	}

	@MessageExceptionHandler(Exception.class)
	@SendToUser(destinations = ChatRealtime.ERRORS, broadcast = false)
	ChatErrorView handleUnexpected(Exception e) {
		log.error("Lỗi khi xử lý tin nhắn WebSocket", e);
		return new ChatErrorView("INTERNAL_ERROR", "Có lỗi xảy ra, vui lòng thử lại");
	}
}
