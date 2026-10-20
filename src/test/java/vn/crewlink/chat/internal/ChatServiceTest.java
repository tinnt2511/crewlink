package vn.crewlink.chat.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.io.ByteArrayInputStream;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.test.util.ReflectionTestUtils;
import vn.crewlink.chat.ChatMessageSent;
import vn.crewlink.iam.UserDirectory;
import vn.crewlink.storage.FileAccessType;
import vn.crewlink.storage.FileCategory;
import vn.crewlink.storage.StorageService;
import vn.crewlink.storage.StoredFileResponse;

/** Unit test nghiệp vụ, không cần DB. Luồng end-to-end qua DB/JWT/WebSocket nằm ở ChatIntegrationTest. */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class ChatServiceTest {

	static final UUID TENANT = UUID.fromString("aaaaaaaa-0000-0000-0000-000000000001");
	static final UUID OTHER_TENANT = UUID.fromString("aaaaaaaa-0000-0000-0000-000000000002");
	static final UUID AN = UUID.fromString("11111111-1111-1111-1111-111111111111");
	static final UUID BINH = UUID.fromString("22222222-2222-2222-2222-222222222222");
	static final UUID CUONG = UUID.fromString("33333333-3333-3333-3333-333333333333");
	static final UUID LOCKED = UUID.fromString("99999999-9999-9999-9999-999999999999");
	static final UUID STRANGER = UUID.fromString("88888888-8888-8888-8888-888888888888");
	static final Instant NOW = Instant.parse("2026-10-03T03:00:00Z");

	@Mock ChatConversationRepository conversations;
	@Mock ChatParticipantRepository participants;
	@Mock ChatMessageRepository messages;
	@Mock UserDirectory users;
	@Mock ApplicationEventPublisher events;
	@Mock StorageService storage;

	ChatService service;
	ChatConversation anBinh;

	@BeforeEach
	void setUp() {
		service = new ChatService(conversations, participants, messages, users, new ChatMapperImpl(), events, storage,
				Clock.fixed(NOW, ZoneOffset.UTC));
		Map<UUID, UserDirectory.Profile> directory = new HashMap<>();
		directory.put(AN, new UserDirectory.Profile(AN, TENANT, "An", null, true));
		directory.put(BINH, new UserDirectory.Profile(BINH, TENANT, "Bình", null, true));
		directory.put(CUONG, new UserDirectory.Profile(CUONG, TENANT, "Cường", null, true));
		directory.put(LOCKED, new UserDirectory.Profile(LOCKED, TENANT, "Khoá", null, false));
		directory.put(STRANGER, new UserDirectory.Profile(STRANGER, OTHER_TENANT, "Người công ty khác", null, true));
		when(users.profiles(anyCollection())).thenAnswer(inv -> {
			Map<UUID, UserDirectory.Profile> result = new HashMap<>();
			for (Object id : (Collection<?>) inv.getArgument(0)) {
				if (directory.containsKey(id)) {
					result.put((UUID) id, directory.get(id));
				}
			}
			return result;
		});

		anBinh = withId(new ChatConversation(UserPair.of(AN, BINH)), UUID.randomUUID());
		when(conversations.findById(anBinh.getId())).thenReturn(Optional.of(anBinh));
		// Giả lập Hibernate: flush sinh id UUIDv7 và createdAt cho tin mới.
		when(messages.saveAndFlush(any(ChatMessage.class))).thenAnswer(inv -> {
			ChatMessage m = inv.getArgument(0);
			ReflectionTestUtils.setField(m, "id", UUID.randomUUID());
			ReflectionTestUtils.setField(m, "createdAt", NOW);
			return m;
		});
	}

	@Test
	void userPairSortsLikePostgresForHighBitUuid() {
		UUID high = UUID.fromString("f0000000-0000-0000-0000-000000000000");
		// UUID.compareTo của Java coi f000... là số ÂM nên xếp trước 1111...; PostgreSQL thì ngược lại.
		assertThat(high.compareTo(AN)).isNegative();
		UserPair pair = UserPair.of(high, AN);
		assertThat(pair.userA()).isEqualTo(AN);
		assertThat(pair.userB()).isEqualTo(high);
		assertThat(UserPair.of(AN, high)).isEqualTo(pair);
	}

	@Test
	void openConversationCreatesOnceWithSortedPair() {
		ChatConversation created = withId(new ChatConversation(UserPair.of(AN, BINH)), UUID.randomUUID());
		when(conversations.findByUserAIdAndUserBId(AN, BINH))
				.thenReturn(Optional.empty())
				.thenReturn(Optional.of(created));

		// Bình mở với An: vẫn phải lưu theo thứ tự (AN, BINH).
		var view = service.openConversation(BINH, AN);

		assertThat(view.id()).isEqualTo(created.getId());
		assertThat(view.otherUser().fullName()).isEqualTo("An");
		verify(conversations).insertIfAbsent(any(UUID.class), eq(AN), eq(BINH));
		verify(participants).insertIfAbsent(created.getId(), AN);
		verify(participants).insertIfAbsent(created.getId(), BINH);
	}

	@Test
	void openConversationReusesExisting() {
		when(conversations.findByUserAIdAndUserBId(AN, BINH)).thenReturn(Optional.of(anBinh));

		var view = service.openConversation(AN, BINH);

		assertThat(view.id()).isEqualTo(anBinh.getId());
		assertThat(view.otherUser().id()).isEqualTo(BINH);
		verify(conversations, never()).insertIfAbsent(any(), any(), any());
	}

	@Test
	void openConversationRejectsSelfLockedUnknownAndOtherTenant() {
		assertThatThrownBy(() -> service.openConversation(AN, AN)).isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> service.openConversation(AN, LOCKED)).isInstanceOf(AccessDeniedException.class);
		assertThatThrownBy(() -> service.openConversation(AN, UUID.randomUUID())).isInstanceOf(NoSuchElementException.class);
		assertThatThrownBy(() -> service.openConversation(AN, STRANGER)).isInstanceOf(NoSuchElementException.class);
	}

	@Test
	void sendMessageStoresUpdatesLastMessageMarksSenderReadAndPublishesEvent() {
		ChatParticipant binhState = new ChatParticipant(new ChatParticipantId(anBinh.getId(), BINH));
		when(participants.findById(new ChatParticipantId(anBinh.getId(), BINH))).thenReturn(Optional.of(binhState));

		MessageView view = service.sendMessage(BINH, new SendMessageRequest(anBinh.getId(), null, "Chào An", null, "tmp-1"));

		assertThat(view.senderId()).isEqualTo(BINH);
		assertThat(view.recipientId()).isEqualTo(AN);
		assertThat(view.content()).isEqualTo("Chào An");
		assertThat(view.type()).isEqualTo(MessageType.TEXT);
		assertThat(view.clientMsgId()).isEqualTo("tmp-1");
		assertThat(view.createdAt()).isEqualTo(NOW);
		assertThat(anBinh.getLastMessageId()).isEqualTo(view.id());
		assertThat(binhState.getLastReadMessageId()).isEqualTo(view.id());

		ArgumentCaptor<Object> event = ArgumentCaptor.forClass(Object.class);
		verify(events).publishEvent(event.capture());
		assertThat(event.getValue()).isEqualTo(new ChatMessageSent(view.id(), anBinh.getId(), BINH, AN, NOW));
	}

	@Test
	void sendMessageFromOutsiderIsNotFound() {
		assertThatThrownBy(() -> service.sendMessage(CUONG, new SendMessageRequest(anBinh.getId(), null, "xin vào", null, null)))
				.isInstanceOf(NoSuchElementException.class);
		verify(messages, never()).saveAndFlush(any());
		verify(events, never()).publishEvent(any());
	}

	@Test
	void sendMessageRejectsBlankTooLongAndNonText() {
		assertThatThrownBy(() -> service.sendMessage(AN, new SendMessageRequest(anBinh.getId(), null, "   ", null, null)))
				.isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> service.sendMessage(AN, new SendMessageRequest(anBinh.getId(), null, "x".repeat(4001), null, null)))
				.isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> service.sendMessage(AN, new SendMessageRequest(anBinh.getId(), null, "ảnh", MessageType.IMAGE, null)))
				.isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> service.sendMessage(AN, new SendMessageRequest(null, null, "hi", null, null)))
				.isInstanceOf(IllegalArgumentException.class);
	}

	@Test
	void historyReturnsOldestFirstWithCursorWhenMore() {
		List<ChatMessage> newestFirst = new ArrayList<>();
		for (int i = 5; i >= 1; i--) {
			newestFirst.add(message(AN, "tin " + i, NOW.plusSeconds(i)));
		}
		// limit = 4 → service xin 5 dòng để biết còn trang sau hay không.
		when(messages.findLatest(anBinh.getId(), 5)).thenReturn(newestFirst);

		MessagePage page = service.getHistory(AN, anBinh.getId(), null, 4);

		assertThat(page.items()).extracting(MessageView::content).containsExactly("tin 2", "tin 3", "tin 4", "tin 5");
		assertThat(page.nextBefore()).isEqualTo(newestFirst.get(3).getId());
	}

	@Test
	void historyLastPageHasNoCursor() {
		when(messages.findLatest(eq(anBinh.getId()), anyInt())).thenReturn(List.of(message(AN, "duy nhất", NOW)));

		MessagePage page = service.getHistory(AN, anBinh.getId(), null, null);

		assertThat(page.items()).hasSize(1);
		assertThat(page.nextBefore()).isNull();
	}

	@Test
	void recallWithinWindowHidesContent() {
		ChatMessage m = message(AN, "lỡ gửi", NOW.minus(Duration.ofHours(1)));
		when(messages.findById(m.getId())).thenReturn(Optional.of(m));

		MessageView view = service.recall(AN, m.getId());

		assertThat(view.recalled()).isTrue();
		assertThat(view.content()).isNull();
		assertThat(m.getContent()).isEqualTo(ChatMessage.RECALLED_CONTENT);
	}

	@Test
	void recallAfterWindowIsRejected() {
		ChatMessage m = message(AN, "cũ", NOW.minus(Duration.ofHours(25)));
		when(messages.findById(m.getId())).thenReturn(Optional.of(m));

		assertThatThrownBy(() -> service.recall(AN, m.getId())).isInstanceOf(IllegalArgumentException.class);
	}

	@Test
	void recallOthersMessageIsForbidden() {
		ChatMessage m = message(BINH, "của Bình", NOW);
		when(messages.findById(m.getId())).thenReturn(Optional.of(m));

		assertThatThrownBy(() -> service.recall(AN, m.getId())).isInstanceOf(AccessDeniedException.class);
	}

	@Test
	void markReadIgnoresOlderMessage() {
		ChatMessage older = message(BINH, "cũ", NOW.minusSeconds(10));
		ChatMessage newer = message(BINH, "mới", NOW);
		ChatParticipant anState = new ChatParticipant(new ChatParticipantId(anBinh.getId(), AN));
		anState.markRead(newer.getId());
		when(participants.findById(new ChatParticipantId(anBinh.getId(), AN))).thenReturn(Optional.of(anState));
		when(messages.findById(older.getId())).thenReturn(Optional.of(older));
		when(messages.findById(newer.getId())).thenReturn(Optional.of(newer));

		assertThat(service.markRead(AN, anBinh.getId(), older.getId())).isNull();
		assertThat(anState.getLastReadMessageId()).isEqualTo(newer.getId());
	}

	@Test
	void contactsSearchesOwnTenantExcludingSelfAndReportsMore() {
		List<UserDirectory.DirectoryEntry> rows = new ArrayList<>();
		for (int i = 0; i < 3; i++) {
			rows.add(new UserDirectory.DirectoryEntry(UUID.randomUUID(), "Người " + i, null, "Phòng Kỹ thuật", "Kỹ sư"));
		}
		// size = 2 → service xin 3 dòng để biết còn trang sau.
		when(users.searchActive(TENANT, AN, "bình", 2, 3)).thenReturn(rows);

		ContactPage page = service.contacts(AN, "  bình ", 1, 2);

		assertThat(page.items()).hasSize(2);
		assertThat(page.items().get(0).orgUnitName()).isEqualTo("Phòng Kỹ thuật");
		assertThat(page.hasMore()).isTrue();
		assertThat(page.page()).isEqualTo(1);
		assertThat(page.size()).isEqualTo(2);
	}

	@Test
	void contactsClampsSizeAndRejectsBadInput() {
		when(users.searchActive(any(), any(), any(), anyInt(), anyInt())).thenReturn(List.of());

		assertThat(service.contacts(AN, null, null, 1000).size()).isEqualTo(ChatService.MAX_CONTACT_PAGE_SIZE);
		assertThat(service.contacts(AN, null, null, null).size()).isEqualTo(ChatService.DEFAULT_CONTACT_PAGE_SIZE);
		assertThatThrownBy(() -> service.contacts(AN, "x".repeat(101), null, null)).isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> service.contacts(AN, null, -1, null)).isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> service.contacts(AN, null, ChatService.MAX_CONTACT_PAGE + 1, null))
				.isInstanceOf(IllegalArgumentException.class);
	}

	static final byte[] PNG = {(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A, 0, 0, 0, 0};

	@Test
	void sendAttachmentStoresPrivateFileBoundToConversation() {
		UUID fileId = UUID.randomUUID();
		when(storage.storeForRecord(eq(TENANT), eq("Ảnh họp.png"), eq("image/png"), any(), eq(FileCategory.MEDIA_IMAGE),
				eq(ChatFilePolicy.MODULE), eq(anBinh.getId()), eq(AN)))
				.thenReturn(new StoredFileResponse(fileId, TENANT, "_nh_h_p.png", "image/png", PNG.length,
						FileAccessType.PRIVATE_SIGNED, FileCategory.MEDIA_IMAGE, null, null, NOW));

		MessageView view = service.sendAttachment(AN, anBinh.getId(), "C:\\fakepath\\Ảnh họp.png",
				new ByteArrayInputStream(PNG), PNG.length, null, "tmp-9");

		assertThat(view.type()).isEqualTo(MessageType.IMAGE);
		assertThat(view.content()).isEmpty();
		assertThat(view.clientMsgId()).isEqualTo("tmp-9");
		// Giữ tên gốc tiếng Việt (bỏ đường dẫn), không phải tên ASCII storage làm sạch.
		assertThat(view.attachment()).isEqualTo(new AttachmentView("Ảnh họp.png", "image/png", PNG.length));
		verify(events).publishEvent(any(ChatMessageSent.class));
	}

	@Test
	void sendAttachmentRejectsBadFilesBeforeStoring() {
		assertThatThrownBy(() -> service.sendAttachment(AN, anBinh.getId(), "virus.exe",
				new ByteArrayInputStream(new byte[] {1, 2, 3}), 3, null, null)).isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> service.sendAttachment(AN, anBinh.getId(), "trang.html",
				new ByteArrayInputStream(new byte[] {'<', 'h'}), 2, null, null)).isInstanceOf(IllegalArgumentException.class);
		// Đuôi ảnh nhưng nội dung không phải ảnh.
		assertThatThrownBy(() -> service.sendAttachment(AN, anBinh.getId(), "fake.png",
				new ByteArrayInputStream("not an image".getBytes()), 12, null, null)).isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> service.sendAttachment(AN, anBinh.getId(), "rong.pdf",
				new ByteArrayInputStream(new byte[0]), 0, null, null)).isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> service.sendAttachment(AN, anBinh.getId(), "lon.pdf",
				new ByteArrayInputStream(new byte[0]), ChatAttachments.MAX_BYTES + 1, null, null)).isInstanceOf(IllegalArgumentException.class);
		// Người ngoài hội thoại: 404 như mọi API chat khác.
		assertThatThrownBy(() -> service.sendAttachment(CUONG, anBinh.getId(), "a.pdf",
				new ByteArrayInputStream("%PDF".getBytes()), 4, null, null)).isInstanceOf(NoSuchElementException.class);
		verify(storage, never()).storeForRecord(any(), any(), any(), any(), any(), any(), any(), any());
	}

	@Test
	void attachmentLinkHiddenForRecalledOrTextMessages() {
		ChatMessage text = message(AN, "chữ", NOW);
		when(messages.findById(text.getId())).thenReturn(Optional.of(text));
		assertThatThrownBy(() -> service.attachmentLink(BINH, text.getId())).isInstanceOf(NoSuchElementException.class);

		ChatMessage file = withId(new ChatMessage(anBinh.getId(), AN, "", MessageType.FILE, UUID.randomUUID(), "a.pdf",
				"application/pdf", 10), UUID.randomUUID());
		when(messages.findById(file.getId())).thenReturn(Optional.of(file));
		when(storage.generateSignedUrl(file.getFileId(), ChatService.ATTACHMENT_LINK_TTL)).thenReturn("http://x/signed");
		assertThat(service.attachmentLink(BINH, file.getId()).url()).isEqualTo("http://x/signed");

		file.recall(NOW);
		assertThat(new ChatMapperImpl().toView(file, BINH, null).attachment()).isNull();
		assertThatThrownBy(() -> service.attachmentLink(BINH, file.getId())).isInstanceOf(NoSuchElementException.class);
	}

	@Test
	void displayNameStripsPathAndKeepsExtensionWhenTruncating() {
		assertThat(ChatAttachments.displayName("../../etc/Báo cáo.pdf")).isEqualTo("Báo cáo.pdf");
		String longName = ChatAttachments.displayName("a".repeat(400) + ".docx");
		assertThat(longName).hasSize(ChatAttachments.MAX_NAME_LENGTH).endsWith(".docx");
		assertThatThrownBy(() -> ChatAttachments.displayName("  ")).isInstanceOf(IllegalArgumentException.class);
	}

	@Test
	void escapeLikeEscapesWildcards() {
		assertThat(ChatService.escapeLike("50%_a\\b")).isEqualTo("50\\%\\_a\\\\b");
	}

	private ChatMessage message(UUID sender, String content, Instant createdAt) {
		ChatMessage m = withId(new ChatMessage(anBinh.getId(), sender, content, MessageType.TEXT), UUID.randomUUID());
		ReflectionTestUtils.setField(m, "createdAt", createdAt);
		return m;
	}

	private static <T> T withId(T entity, UUID id) {
		ReflectionTestUtils.setField(entity, "id", id);
		return entity;
	}
}
