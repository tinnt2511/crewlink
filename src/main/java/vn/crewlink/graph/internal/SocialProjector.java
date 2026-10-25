package vn.crewlink.graph.internal;

import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.stereotype.Component;
import vn.crewlink.events.CalendarEventChanged;
import vn.crewlink.groups.GroupDeleted;
import vn.crewlink.groups.GroupMembershipChanged;

/**
 * Lắng nghe event của module groups và events (sau commit, qua outbox của Spring Modulith) và đồng bộ sang Neo4j.
 * Event chỉ là tín hiệu "nhóm/sự kiện này đã đổi"; trạng thái được đọc lại ở {@link SocialGraphWriter}.
 */
@Component
class SocialProjector {
	private final SocialGraphWriter writer;

	SocialProjector(SocialGraphWriter writer) { this.writer = writer; }

	@ApplicationModuleListener
	void on(GroupMembershipChanged event) {
		writer.syncGroup(event.tenantId(), event.groupId());
	}

	@ApplicationModuleListener
	void on(GroupDeleted event) {
		writer.syncGroup(event.tenantId(), event.groupId());
	}

	@ApplicationModuleListener
	void on(CalendarEventChanged event) {
		writer.syncEvent(event.tenantId(), event.eventId());
	}
}
