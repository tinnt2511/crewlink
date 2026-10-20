package vn.crewlink.chat.internal;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.crewlink.chat.ChatMessageSent;
import vn.crewlink.iam.UserDirectory;
import vn.crewlink.storage.FileCategory;
import vn.crewlink.storage.StorageService;
import vn.crewlink.storage.StoredFileResponse;

/**
 * Nghiệp vụ chat 1-1. Lỗi dùng exception chung để {@code GlobalExceptionHandler} trả ProblemDetail:
 * {@link IllegalArgumentException} → 400, {@link NoSuchElementException} → 404, {@link AccessDeniedException} → 403.
 * Người ngoài hội thoại nhận 404 chứ không phải 403 để không lộ việc hội thoại tồn tại.
 */
@Service
@Transactional
class ChatService {

	static final int DEFAULT_PAGE_SIZE = 30;
	static final int MAX_PAGE_SIZE = 100;
	static final int MAX_CONTENT_LENGTH = 4000;
	static final int MAX_CLIENT_MSG_ID_LENGTH = 64;
	static final int MAX_SEARCH_LENGTH = 100;
	static final int SEARCH_LIMIT = 50;
	static final int DEFAULT_CONTACT_PAGE_SIZE = 20;
	static final int MAX_CONTACT_PAGE_SIZE = 50;
	static final int MAX_CONTACT_PAGE = 10_000;
	/** Đủ để mở/tải xong tệp; lộ link (chuyển tiếp, lịch sử trình duyệt) thì cũng sớm hết hạn. */
	static final Duration ATTACHMENT_LINK_TTL = Duration.ofMinutes(10);
	static final Duration RECALL_WINDOW = Duration.ofHours(24);

	private final ChatConversationRepository conversations;
	private final ChatParticipantRepository participants;
	private final ChatMessageRepository messages;
	private final UserDirectory users;
	private final ChatMapper mapper;
	private final ApplicationEventPublisher events;
	private final StorageService storage;
	private final Clock clock;

	ChatService(ChatConversationRepository conversations, ChatParticipantRepository participants,
			ChatMessageRepository messages, UserDirectory users, ChatMapper mapper,
			ApplicationEventPublisher events, StorageService storage, @Qualifier("chatClock") Clock chatClock) {
		this.conversations = conversations;
		this.participants = participants;
		this.messages = messages;
		this.users = users;
		this.mapper = mapper;
		this.events = events;
		this.storage = storage;
		this.clock = chatClock;
	}

	/**
	 * Danh bạ: người mà {@link #requireReachable} cho phép nhắn — cùng công ty, còn hoạt động, đã gắn nhân viên.
	 * Không cần permission xem nhân viên vì chỉ lộ tên/avatar/phòng ban, đúng những gì chat vốn hiện cho người nhận.
	 */
	@Transactional(readOnly = true)
	ContactPage contacts(UUID me, String query, Integer page, Integer size) {
		String q = query == null ? null : query.strip();
		if (q != null && q.length() > MAX_SEARCH_LENGTH) {
			throw new IllegalArgumentException("Từ khoá tối đa " + MAX_SEARCH_LENGTH + " ký tự");
		}
		int p = page == null ? 0 : page;
		// Chặn trên để page * size không tràn int thành offset âm.
		if (p < 0 || p > MAX_CONTACT_PAGE) {
			throw new IllegalArgumentException("page phải từ 0 đến " + MAX_CONTACT_PAGE);
		}
		int s = size == null ? DEFAULT_CONTACT_PAGE_SIZE : Math.max(1, Math.min(size, MAX_CONTACT_PAGE_SIZE));
		UserDirectory.Profile self = users.profiles(Set.of(me)).get(me);
		UUID tenantId = self == null ? null : self.tenantId();
		List<UserDirectory.DirectoryEntry> rows = users.searchActive(tenantId, me, q, p * s, s + 1);
		boolean hasMore = rows.size() > s;
		List<ChatContactView> items = (hasMore ? rows.subList(0, s) : rows).stream().map(mapper::toView).toList();
		return new ContactPage(items, p, s, hasMore);
	}

	/** Gọi nhiều lần vẫn ra cùng một hội thoại. */
	ConversationView openConversation(UUID me, UUID otherUserId) {
		ChatConversation conversation = getOrCreateConversation(me, otherUserId);
		return toConversationViews(me, List.of(conversation)).get(0);
	}

	/** Chỉ hội thoại đã có ít nhất một tin và không bị ẩn, mới nhất lên đầu. */
	@Transactional(readOnly = true)
	List<ConversationView> listConversations(UUID me) {
		Map<UUID, ChatParticipant> mine = participants.findByIdUserId(me).stream()
				.collect(Collectors.toMap(ChatParticipant::getConversationId, Function.identity()));
		if (mine.isEmpty()) {
			return List.of();
		}
		List<ChatConversation> visible = conversations.findAllById(mine.keySet()).stream()
				.filter(c -> c.getLastMessageAt() != null)
				.filter(c -> !mine.get(c.getId()).isHiddenFor(c.getLastMessageAt()))
				.sorted(Comparator.comparing(ChatConversation::getLastMessageAt).reversed())
				.toList();
		return toConversationViews(me, visible);
	}

	MessageView sendMessage(UUID me, SendMessageRequest request) {
		if (request == null) {
			throw new IllegalArgumentException("Thiếu nội dung yêu cầu");
		}
		String content = validateContent(request.content());
		MessageType type = request.type() == null ? MessageType.TEXT : request.type();
		if (type != MessageType.TEXT) {
			throw new IllegalArgumentException("Ảnh/tệp gửi qua POST /conversations/{id}/attachments");
		}
		String clientMsgId = validateClientMsgId(request.clientMsgId());

		ChatConversation conversation;
		if (request.conversationId() != null) {
			conversation = requireConversationOf(me, request.conversationId());
			requireReachable(me, conversation.otherUser(me));
		} else if (request.recipientId() != null) {
			conversation = getOrCreateConversation(me, request.recipientId());
		} else {
			throw new IllegalArgumentException("Cần conversationId hoặc recipientId");
		}

		return deliver(me, conversation, new ChatMessage(conversation.getId(), me, content, type), clientMsgId);
	}

	/**
	 * Gửi ảnh/tệp vào hội thoại đã có. Tệp đọc hết vào bộ nhớ (tối đa 10 MB) để kiểm nội dung trước khi lưu —
	 * storage ghi ra đĩa/S3 ngoài transaction, lưu rồi mới từ chối thì để lại tệp mồ côi.
	 */
	MessageView sendAttachment(UUID me, UUID conversationId, String fileName, InputStream data, long declaredSize,
			String caption, String clientMsgId) {
		ChatConversation conversation = requireConversationOf(me, conversationId);
		requireReachable(me, conversation.otherUser(me));
		String text = caption == null ? "" : caption;
		if (text.length() > MAX_CONTENT_LENGTH) {
			throw new IllegalArgumentException("Chú thích tối đa " + MAX_CONTENT_LENGTH + " ký tự");
		}
		String msgId = validateClientMsgId(clientMsgId);
		if (declaredSize > ChatAttachments.MAX_BYTES) {
			throw new IllegalArgumentException("Tệp tối đa 10 MB");
		}
		byte[] bytes;
		try {
			// Đọc dư một byte để phát hiện tệp vượt giới hạn mà client khai sai kích thước.
			bytes = data.readNBytes((int) ChatAttachments.MAX_BYTES + 1);
		} catch (IOException e) {
			throw new IllegalArgumentException("Không đọc được tệp tải lên");
		}
		if (bytes.length == 0) {
			throw new IllegalArgumentException("Tệp rỗng");
		}
		if (bytes.length > ChatAttachments.MAX_BYTES) {
			throw new IllegalArgumentException("Tệp tối đa 10 MB");
		}
		ChatAttachments.Accepted accepted = ChatAttachments.accept(fileName, bytes);
		UserDirectory.Profile self = users.profiles(Set.of(me)).get(me);
		if (self == null || self.tenantId() == null) {
			// stored_files bắt buộc tenant; tài khoản chưa gắn nhân viên không có công ty để quy tệp về.
			throw new IllegalArgumentException("Tài khoản chưa gắn công ty, không gửi được tệp");
		}
		StoredFileResponse stored = storage.storeForRecord(self.tenantId(), accepted.displayName(), accepted.contentType(),
				new ByteArrayInputStream(bytes), accepted.type() == MessageType.IMAGE ? FileCategory.MEDIA_IMAGE : FileCategory.DOCUMENT,
				ChatFilePolicy.MODULE, conversation.getId(), me);
		ChatMessage message = new ChatMessage(conversation.getId(), me, text, accepted.type(),
				stored.id(), accepted.displayName(), stored.contentType(), stored.sizeBytes());
		return deliver(me, conversation, message, msgId);
	}

	/** Link xem/tải tệp sống ngắn; người ngoài hội thoại và tin đã thu hồi đều nhận 404. */
	@Transactional(readOnly = true)
	AttachmentLink attachmentLink(UUID me, UUID messageId) {
		ChatMessage message = messages.findById(messageId)
				.orElseThrow(() -> new NoSuchElementException("Không tìm thấy tin nhắn"));
		requireConversationOf(me, message.getConversationId());
		if (message.getFileId() == null || message.isRecalled()) {
			throw new NoSuchElementException("Tin nhắn không có tệp đính kèm");
		}
		// Tính hạn trước khi ký để hạn báo cho client không muộn hơn hạn thật của chữ ký.
		Instant expiresAt = clock.instant().plus(ATTACHMENT_LINK_TTL);
		String url = storage.generateSignedUrl(message.getFileId(), ATTACHMENT_LINK_TTL);
		return new AttachmentLink(url, expiresAt, message.getFileName(), message.getFileContentType(), message.getFileSize());
	}

	private MessageView deliver(UUID me, ChatConversation conversation, ChatMessage draft, String clientMsgId) {
		// Flush ngay để Hibernate sinh createdAt — tin cuối của hội thoại và DTO trả về đều cần nó.
		ChatMessage message = messages.saveAndFlush(draft);
		conversation.onNewMessage(message);
		// Người gửi coi như đã đọc tới tin của chính mình.
		participants.findById(new ChatParticipantId(conversation.getId(), me))
				.ifPresent(p -> p.markRead(message.getId()));

		UUID recipient = conversation.otherUser(me);
		events.publishEvent(new ChatMessageSent(message.getId(), conversation.getId(), me, recipient, clock.instant()));
		return mapper.toView(message, recipient, clientMsgId);
	}

	private static String validateClientMsgId(String clientMsgId) {
		if (clientMsgId != null && clientMsgId.length() > MAX_CLIENT_MSG_ID_LENGTH) {
			throw new IllegalArgumentException("clientMsgId tối đa " + MAX_CLIENT_MSG_ID_LENGTH + " ký tự");
		}
		return clientMsgId;
	}

	/** Trả null khi không có gì thay đổi (tin này cũ hơn tin đã đọc trước đó) để khỏi báo thừa cho người kia. */
	ReadEvent markRead(UUID me, UUID conversationId, UUID messageId) {
		ChatConversation conversation = requireConversationOf(me, conversationId);
		if (messageId == null) {
			throw new IllegalArgumentException("Thiếu messageId");
		}
		ChatMessage target = messages.findById(messageId)
				.filter(m -> m.getConversationId().equals(conversationId))
				.orElseThrow(() -> new NoSuchElementException("Không tìm thấy tin nhắn trong hội thoại"));
		ChatParticipant myself = requireParticipant(conversationId, me);

		if (myself.getLastReadMessageId() != null) {
			ChatMessage current = messages.findById(myself.getLastReadMessageId()).orElse(null);
			if (current != null && !isNewer(target, current)) {
				return null;
			}
		}
		myself.markRead(target.getId());
		return new ReadEvent(conversationId, me, target.getId(), conversation.otherUser(me));
	}

	@Transactional(readOnly = true)
	MessagePage getHistory(UUID me, UUID conversationId, UUID beforeId, Integer limit) {
		ChatConversation conversation = requireConversationOf(me, conversationId);
		int size = limit == null ? DEFAULT_PAGE_SIZE : Math.max(1, Math.min(limit, MAX_PAGE_SIZE));

		List<ChatMessage> rows;
		if (beforeId == null) {
			rows = messages.findLatest(conversationId, size + 1);
		} else {
			messages.findById(beforeId)
					.filter(m -> m.getConversationId().equals(conversationId))
					.orElseThrow(() -> new IllegalArgumentException("Tham số before không hợp lệ"));
			rows = messages.findBefore(conversationId, beforeId, size + 1);
		}

		boolean hasMore = rows.size() > size;
		List<ChatMessage> page = new ArrayList<>(hasMore ? rows.subList(0, size) : rows);
		UUID nextBefore = hasMore ? page.get(page.size() - 1).getId() : null;
		// Query trả từ mới đến cũ; đảo lại để client hiển thị luôn.
		Collections.reverse(page);

		List<MessageView> items = page.stream()
				.map(m -> mapper.toView(m, conversation.otherUser(m.getSenderId()), null))
				.toList();
		return new MessagePage(items, nextBefore);
	}

	@Transactional(readOnly = true)
	List<MessageView> search(UUID me, UUID conversationId, String keyword) {
		ChatConversation conversation = requireConversationOf(me, conversationId);
		if (keyword == null || keyword.isBlank()) {
			throw new IllegalArgumentException("Nhập từ khoá cần tìm");
		}
		String q = keyword.strip();
		if (q.length() > MAX_SEARCH_LENGTH) {
			throw new IllegalArgumentException("Từ khoá tối đa " + MAX_SEARCH_LENGTH + " ký tự");
		}
		return messages.search(conversationId, escapeLike(q), SEARCH_LIMIT).stream()
				.map(m -> mapper.toView(m, conversation.otherUser(m.getSenderId()), null))
				.toList();
	}

	MessageView recall(UUID me, UUID messageId) {
		if (messageId == null) {
			throw new IllegalArgumentException("Thiếu messageId");
		}
		ChatMessage message = messages.findById(messageId)
				.orElseThrow(() -> new NoSuchElementException("Không tìm thấy tin nhắn"));
		ChatConversation conversation = requireConversationOf(me, message.getConversationId());
		if (!message.getSenderId().equals(me)) {
			throw new AccessDeniedException("Chỉ người gửi mới thu hồi được tin nhắn");
		}
		if (!message.isRecalled()) {
			Instant now = clock.instant();
			if (Duration.between(message.getCreatedAt(), now).compareTo(RECALL_WINDOW) > 0) {
				throw new IllegalArgumentException("Chỉ thu hồi được tin nhắn trong vòng 24 giờ");
			}
			message.recall(now);
		}
		return mapper.toView(message, conversation.otherUser(me), null);
	}

	void hide(UUID me, UUID conversationId) {
		requireConversationOf(me, conversationId);
		requireParticipant(conversationId, me).hide(clock.instant());
	}

	@Transactional(readOnly = true)
	TypingEvent typing(UUID me, UUID conversationId, boolean isTyping) {
		ChatConversation conversation = requireConversationOf(me, conversationId);
		return new TypingEvent(conversationId, me, isTyping, conversation.otherUser(me));
	}

	private ChatConversation getOrCreateConversation(UUID me, UUID otherUserId) {
		if (otherUserId == null) {
			throw new IllegalArgumentException("Thiếu người nhận");
		}
		if (otherUserId.equals(me)) {
			throw new IllegalArgumentException("Không thể tự nhắn tin cho chính mình");
		}
		requireReachable(me, otherUserId);

		UserPair pair = UserPair.of(me, otherUserId);
		return conversations.findByUserAIdAndUserBId(pair.userA(), pair.userB())
				.orElseGet(() -> {
					conversations.insertIfAbsent(UUID.randomUUID(), pair.userA(), pair.userB());
					ChatConversation created = conversations.findByUserAIdAndUserBId(pair.userA(), pair.userB())
							.orElseThrow(() -> new IllegalStateException("Không tạo được hội thoại"));
					participants.insertIfAbsent(created.getId(), pair.userA());
					participants.insertIfAbsent(created.getId(), pair.userB());
					return created;
				});
	}

	private ChatConversation requireConversationOf(UUID me, UUID conversationId) {
		if (conversationId == null) {
			throw new IllegalArgumentException("Thiếu conversationId");
		}
		return conversations.findById(conversationId)
				.filter(c -> c.hasParticipant(me))
				.orElseThrow(() -> new NoSuchElementException("Không tìm thấy hội thoại"));
	}

	private ChatParticipant requireParticipant(UUID conversationId, UUID userId) {
		return participants.findById(new ChatParticipantId(conversationId, userId))
				.orElseThrow(() -> new NoSuchElementException("Không tìm thấy hội thoại"));
	}

	/**
	 * Người nhận phải tồn tại, còn hoạt động và cùng công ty với người gửi. Khác công ty trả 404 như
	 * không tồn tại để không dò được tài khoản của tenant khác. Tài khoản chưa gắn nhân viên (không có tenant)
	 * không bị chặn theo công ty vì triển khai single-tenant (ADR-002) vẫn có tài khoản quản trị kiểu này.
	 */
	private void requireReachable(UUID me, UUID otherUserId) {
		Map<UUID, UserDirectory.Profile> profiles = users.profiles(Set.of(me, otherUserId));
		UserDirectory.Profile other = profiles.get(otherUserId);
		if (other == null) {
			throw new NoSuchElementException("Người dùng không tồn tại");
		}
		UserDirectory.Profile self = profiles.get(me);
		if (self != null && self.tenantId() != null && other.tenantId() != null
				&& !self.tenantId().equals(other.tenantId())) {
			throw new NoSuchElementException("Người dùng không tồn tại");
		}
		if (!other.active()) {
			throw new AccessDeniedException("Tài khoản này đã bị khoá, không thể nhắn tin");
		}
	}

	private static String validateContent(String content) {
		if (content == null || content.isBlank()) {
			throw new IllegalArgumentException("Tin nhắn không được để trống");
		}
		if (content.length() > MAX_CONTENT_LENGTH) {
			throw new IllegalArgumentException("Tin nhắn tối đa " + MAX_CONTENT_LENGTH + " ký tự");
		}
		return content;
	}

	/** Cùng thứ tự với câu SQL: (created_at, id). */
	private static boolean isNewer(ChatMessage a, ChatMessage b) {
		int byTime = a.getCreatedAt().compareTo(b.getCreatedAt());
		return byTime != 0 ? byTime > 0 : UserPair.compareLikePostgres(a.getId(), b.getId()) > 0;
	}

	/** Người dùng gõ "50%" thì phải tìm đúng chuỗi "50%" chứ không phải wildcard. */
	static String escapeLike(String s) {
		return s.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
	}

	private List<ConversationView> toConversationViews(UUID me, List<ChatConversation> list) {
		if (list.isEmpty()) {
			return List.of();
		}
		List<UUID> otherIds = list.stream().map(c -> c.otherUser(me)).distinct().toList();
		Map<UUID, UserDirectory.Profile> userInfo = users.profiles(otherIds);

		List<UUID> lastIds = list.stream().map(ChatConversation::getLastMessageId).filter(Objects::nonNull).toList();
		Map<UUID, ChatMessage> lastMessages = messages.findAllById(lastIds).stream()
				.collect(Collectors.toMap(ChatMessage::getId, Function.identity()));

		Map<UUID, Long> unread = new HashMap<>();
		for (Object[] row : participants.countUnreadByConversation(me)) {
			unread.put((UUID) row[0], ((Number) row[1]).longValue());
		}

		List<ChatParticipantId> otherParticipantIds = list.stream()
				.map(c -> new ChatParticipantId(c.getId(), c.otherUser(me)))
				.toList();
		Map<UUID, UUID> otherLastRead = new HashMap<>();
		for (ChatParticipant p : participants.findAllById(otherParticipantIds)) {
			if (p.getLastReadMessageId() != null) {
				otherLastRead.put(p.getConversationId(), p.getLastReadMessageId());
			}
		}

		return list.stream().map(c -> {
			UUID other = c.otherUser(me);
			UserDirectory.Profile info = userInfo.get(other);
			ChatMessage last = c.getLastMessageId() == null ? null : lastMessages.get(c.getLastMessageId());
			return new ConversationView(
					c.getId(),
					info == null ? ChatUserView.unknown(other) : mapper.toView(info),
					last == null ? null : mapper.toView(last, c.otherUser(last.getSenderId()), null),
					c.getLastMessageAt(),
					unread.getOrDefault(c.getId(), 0L),
					otherLastRead.get(c.getId()));
		}).toList();
	}
}
