package vn.crewlink.notification.internal;

import java.util.List;

/** Trang chuông IN_APP; hasMore khi query LIMIT size+1 còn dư. */
public record NotificationPage(List<NotificationView> items, int page, int size, boolean hasMore) {
}
