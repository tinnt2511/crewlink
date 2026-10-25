package vn.crewlink.events.internal;

import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.stereotype.Component;
import vn.crewlink.groups.GroupDeleted;
import vn.crewlink.groups.GroupMembershipChanged;

/** Phản ứng với thay đổi của module nhóm qua domain event, không gọi thẳng vào groups.internal. */
@Component
class EventGroupListener {
	private final EventService service;

	EventGroupListener(EventService service) { this.service = service; }

	/** Nhóm bị xoá thì lịch của nhóm không còn ai quản lý: huỷ hết. */
	@ApplicationModuleListener
	void onGroupDeleted(GroupDeleted event) {
		service.cancelGroupEvents(event.tenantId(), event.groupId());
	}

	/** Rời nhóm thì bỏ các trả lời tham dự và lời mời từ thời điểm rời trở đi. */
	@ApplicationModuleListener
	void onMembershipChanged(GroupMembershipChanged event) {
		if (event.role() == null)
			service.removeFutureParticipation(event.tenantId(), event.groupId(), event.employeeId(), event.occurredAt());
	}
}
