package vn.crewlink.notification.internal;

import java.time.Instant;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Set;
import java.util.UUID;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import vn.crewlink.notification.NotificationQueued;
import vn.crewlink.platform.NotificationChannel;
import vn.crewlink.platform.NotificationCommand;
import vn.crewlink.platform.NotificationService;
import vn.crewlink.platform.PlatformSettings;
import vn.crewlink.platform.SettingService;

@Service
class NotificationServiceImpl implements NotificationService {

	private final NotificationTemplateRepository templates;
	private final NotificationPreferenceRepository preferences;
	private final NotificationMessageRepository messages;
	private final NotificationHistoryRepository histories;
	private final SettingService settings;
	private final ApplicationEventPublisher events;
	private final JdbcTemplate jdbc;
	private final TemplateRenderer renderer = new TemplateRenderer();

	NotificationServiceImpl(NotificationTemplateRepository templates, NotificationPreferenceRepository preferences,
			NotificationMessageRepository messages, NotificationHistoryRepository histories, SettingService settings,
			ApplicationEventPublisher events, JdbcTemplate jdbc) {
		this.templates = templates;
		this.preferences = preferences;
		this.messages = messages;
		this.histories = histories;
		this.settings = settings;
		this.events = events;
		this.jdbc = jdbc;
	}

	@Override
	@Transactional
	public UUID notify(NotificationCommand command) {
		if (command.tenantId() == null || command.recipientUserId() == null
				|| command.templateCode() == null || command.templateCode().isBlank()) {
			throw new IllegalArgumentException("tenantId, recipientUserId và templateCode là bắt buộc");
		}
		validateData(command.data());
		String key = blankToNull(command.idempotencyKey());
		if (key != null) {
			var existingHistory = histories.findByTenantIdAndIdempotencyKey(command.tenantId(), key);
			if (existingHistory.isPresent()) {
				return existingHistory.get().getMessageId();
			}
			var existingMessage = messages.findByTenantIdAndIdempotencyKey(command.tenantId(), key);
			if (existingMessage.isPresent()) {
				return existingMessage.get().getId();
			}
		}

		String locale = settings.get(command.tenantId(), command.recipientUserId(), PlatformSettings.USER_LOCALE);
		if (locale == null || locale.isBlank()) {
			locale = "vi";
		}
		NotificationTemplate template = resolveTemplate(command.tenantId(), command.templateCode(), locale);
		requireParams(template, command.params());
		List<String> channels = intersect(command, template);
		boolean skipped = channels.isEmpty();
		Instant now = Instant.now();
		Instant nextAttempt = null;
		if (!skipped) {
			nextAttempt = command.scheduledAt() != null && command.scheduledAt().isAfter(now)
					? command.scheduledAt()
					: now;
		}
		NotificationMessage message = messages.save(new NotificationMessage(
				command.tenantId(),
				command.recipientUserId(),
				template.getId(),
				template.getCode(),
				renderer.render(template.getTitleTemplate(), command.params()),
				renderer.render(template.getBodyTemplate(), command.params()),
				command.data(),
				channels,
				skipped ? "SKIPPED" : "PENDING",
				key,
				command.scheduledAt(),
				nextAttempt));
		if (!skipped && !nextAttempt.isAfter(now)) {
			events.publishEvent(new NotificationQueued(message.getId(), command.tenantId(), now));
		}
		return message.getId();
	}

	@Override
	@Transactional
	public void markRead(UUID tenantId, UUID userId, UUID historyId) {
		int updated = jdbc.update("""
				UPDATE notification_history
				SET read_at = now(), updated_at = now()
				WHERE id = ? AND recipient_user_id = ? AND tenant_id = ? AND read_at IS NULL
				""", historyId, userId, tenantId);
		if (updated == 0) {
			Integer owned = jdbc.queryForObject("""
					SELECT count(*) FROM notification_history
					WHERE id = ? AND recipient_user_id = ? AND tenant_id = ?
					""", Integer.class, historyId, userId, tenantId);
			if (owned == null || owned == 0) {
				throw new NoSuchElementException("Không thấy thông báo");
			}
		}
	}

	@Override
	@Transactional
	public void markAllRead(UUID tenantId, UUID userId) {
		jdbc.update("""
				UPDATE notification_history
				SET read_at = now(), updated_at = now()
				WHERE recipient_user_id = ? AND tenant_id = ? AND read_at IS NULL
				  AND jsonb_exists(channels_result, 'IN_APP')
				""", userId, tenantId);
	}

	private void validateData(Map<String, String> data) {
		if (data == null || data.isEmpty()) {
			return;
		}
		String path = data.get("path");
		if (path == null || !path.startsWith("/") || path.startsWith("//") || path.contains("://")) {
			throw new IllegalArgumentException("data.path phải là path web tương đối bắt đầu bằng /");
		}
	}

	private NotificationTemplate resolveTemplate(UUID tenantId, String code, String locale) {
		return templates.findByTenantIdAndCodeAndLocaleAndActiveTrue(tenantId, code, locale)
				.or(() -> templates.findByTenantIdIsNullAndCodeAndLocaleAndActiveTrue(code, locale))
				.or(() -> "vi".equals(locale)
						? java.util.Optional.empty()
						: templates.findByTenantIdAndCodeAndLocaleAndActiveTrue(tenantId, code, "vi"))
				.or(() -> "vi".equals(locale)
						? java.util.Optional.empty()
						: templates.findByTenantIdIsNullAndCodeAndLocaleAndActiveTrue(code, "vi"))
				.orElseThrow(() -> new IllegalArgumentException("Không có template active " + code + " cho locale " + locale));
	}

	private void requireParams(NotificationTemplate template, Map<String, String> params) {
		List<String> schema = template.getDataSchema() == null ? List.of() : template.getDataSchema();
		for (String name : schema) {
			if (params == null || params.get(name) == null || params.get(name).isBlank()) {
				throw new IllegalArgumentException("Thiếu param " + name);
			}
		}
	}

	private List<String> intersect(NotificationCommand command, NotificationTemplate template) {
		Set<NotificationChannel> candidate = command.channels() == null
				? parseChannels(template.getChannelDefault())
				: EnumSet.noneOf(NotificationChannel.class);
		if (command.channels() != null) {
			candidate.addAll(command.channels());
		}
		preferences.findByTenantIdAndSubjectTypeAndSubjectId(command.tenantId(), "USER", command.recipientUserId())
				.ifPresent(preference -> {
					if (!preference.isInAppEnabled()) {
						candidate.remove(NotificationChannel.IN_APP);
					}
					if (!preference.isMailEnabled()) {
						candidate.remove(NotificationChannel.MAIL);
					}
					if (!preference.isPushEnabled()) {
						candidate.remove(NotificationChannel.PUSH);
					}
				});
		List<String> names = new ArrayList<>();
		for (NotificationChannel channel : NotificationChannel.values()) {
			if (candidate.contains(channel)) {
				names.add(channel.name());
			}
		}
		return names;
	}

	private Set<NotificationChannel> parseChannels(String raw) {
		Set<NotificationChannel> channels = EnumSet.noneOf(NotificationChannel.class);
		if (raw == null || raw.isBlank()) {
			return channels;
		}
		for (String part : raw.split(",")) {
			String name = part.trim();
			if (!name.isEmpty()) {
				channels.add(NotificationChannel.valueOf(name));
			}
		}
		return channels;
	}

	private String blankToNull(String value) {
		return value == null || value.isBlank() ? null : value;
	}
}
