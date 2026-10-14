package vn.crewlink.notification.internal;

import org.mapstruct.Mapper;

@Mapper(componentModel = "spring")
interface NotificationMapper {

	NotificationView toView(NotificationHistory history);

	NotificationPreferenceView toView(NotificationPreference preference);
}
