package vn.crewlink.chat.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.Map;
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
import org.springframework.test.util.ReflectionTestUtils;
import vn.crewlink.chat.ChatMessageSent;
import vn.crewlink.iam.UserDirectory;
import vn.crewlink.platform.NotificationCommand;
import vn.crewlink.platform.NotificationService;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class ChatPushListenerTest {

	static final UUID TENANT = UUID.fromString("aaaaaaaa-0000-0000-0000-000000000001");
	static final UUID AN = UUID.fromString("11111111-1111-1111-1111-111111111111");
	static final UUID BINH = UUID.fromString("22222222-2222-2222-2222-222222222222");
	static final UUID CONV = UUID.fromString("cccccccc-cccc-cccc-cccc-cccccccccccc");
	static final UUID MESSAGE = UUID.fromString("dddddddd-dddd-dddd-dddd-dddddddddddd");

	@Mock ChatMessageRepository messages;
	@Mock ChatParticipantRepository participants;
	@Mock UserDirectory users;
	@Mock NotificationService notifications;

	ChatPushListener listener;
	ChatMessage message;

	@BeforeEach
	void setUp() {
		listener = new ChatPushListener(messages, participants, users, notifications);
		message = new ChatMessage(CONV, AN, "Chào  Bình,\nmai họp nhé", MessageType.TEXT);
		ReflectionTestUtils.setField(message, "id", MESSAGE);
		when(messages.findById(MESSAGE)).thenReturn(Optional.of(message));
		when(participants.findById(new ChatParticipantId(CONV, BINH)))
				.thenReturn(Optional.of(new ChatParticipant(new ChatParticipantId(CONV, BINH))));
		when(users.profiles(anyCollection())).thenReturn(Map.of(
				AN, new UserDirectory.Profile(AN, TENANT, "Nguyễn Văn An", null, true),
				BINH, new UserDirectory.Profile(BINH, TENANT, "Trần Bình", null, true)));
	}

	@Test
	void notifiesRecipientThroughNotificationModule() {
		listener.on(event());

		ArgumentCaptor<NotificationCommand> captor = ArgumentCaptor.forClass(NotificationCommand.class);
		verify(notifications).notify(captor.capture());
		NotificationCommand command = captor.getValue();
		assertThat(command.tenantId()).isEqualTo(TENANT);
		assertThat(command.recipientUserId()).isEqualTo(BINH);
		assertThat(command.templateCode()).isEqualTo("CHAT_MESSAGE");
		assertThat(command.params()).containsEntry("senderName", "Nguyễn Văn An")
				.containsEntry("preview", "Chào Bình, mai họp nhé");
		assertThat(command.data()).containsEntry("path", "/chat/" + CONV);
		assertThat(command.idempotencyKey()).isEqualTo("chat:message:" + MESSAGE);
	}

	@Test
	void skipsWhenRecipientMutedConversation() {
		ChatParticipant muted = new ChatParticipant(new ChatParticipantId(CONV, BINH));
		ReflectionTestUtils.setField(muted, "muted", true);
		when(participants.findById(new ChatParticipantId(CONV, BINH))).thenReturn(Optional.of(muted));

		listener.on(event());

		verify(notifications, never()).notify(any());
	}

	@Test
	void skipsRecalledMessageSoContentDoesNotLeak() {
		message.recall(Instant.now());

		listener.on(event());

		verify(notifications, never()).notify(any());
	}

	@Test
	void skipsRecipientWithoutTenant() {
		when(users.profiles(anyCollection())).thenReturn(Map.of(
				BINH, new UserDirectory.Profile(BINH, null, null, null, true)));

		listener.on(event());

		verify(notifications, never()).notify(any());
	}

	@Test
	void notificationFailureDoesNotPropagate() {
		when(notifications.notify(any())).thenThrow(new IllegalStateException("notification down"));

		listener.on(event());
	}

	@Test
	void attachmentWithoutCaptionDescribesFile() {
		ChatMessage image = new ChatMessage(CONV, AN, "", MessageType.IMAGE, UUID.randomUUID(), "a.png", "image/png", 10);
		ChatMessage file = new ChatMessage(CONV, AN, "", MessageType.FILE, UUID.randomUUID(), "Báo cáo.pdf", "application/pdf", 10);
		ChatMessage captioned = new ChatMessage(CONV, AN, "Xem giúp", MessageType.FILE, UUID.randomUUID(), "a.pdf", "application/pdf", 10);

		assertThat(ChatPushListener.previewText(image)).isEqualTo("📷 Đã gửi một ảnh");
		assertThat(ChatPushListener.previewText(file)).isEqualTo("📎 Báo cáo.pdf");
		assertThat(ChatPushListener.previewText(captioned)).isEqualTo("Xem giúp");
	}

	@Test
	void previewTruncatesLongContent() {
		assertThat(ChatPushListener.preview("a".repeat(500)))
				.hasSize(ChatPushListener.MAX_PREVIEW_LENGTH).endsWith("…");
	}

	private static ChatMessageSent event() {
		return new ChatMessageSent(MESSAGE, CONV, AN, BINH, Instant.parse("2026-10-06T03:00:00Z"));
	}
}
