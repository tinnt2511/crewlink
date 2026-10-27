package vn.crewlink.post.internal;

/** ADR-002: GROUP ánh xạ vào đơn vị tổ chức (org_units) — hệ thống chưa có module Groups riêng. */
enum Visibility { COMPANY, GROUP, PRIVATE }

/** Blog không có GROUP/PRIVATE: COMPANY cho mọi thành viên công ty, PUBLIC cho cả người ngoài không đăng nhập. */
enum BlogVisibility { COMPANY, PUBLIC }

/** ADR-004: Post đăng ngay, không có bước duyệt; moderator chỉ ẩn khi vi phạm. */
enum PostStatus { PUBLISHED, HIDDEN }

enum BlogStatus { DRAFT, PENDING_REVIEW, PUBLISHED, REJECTED, ARCHIVED }

enum ReviewDecision { APPROVED, REJECTED }

enum ReactionType { LIKE, LOVE, HAHA, WOW, SAD, ANGRY }

/** Giá trị target_type của bình luận/cảm xúc (ADR-006). */
enum TargetType { POST, BLOG }

enum MediaKind { IMAGE, FILE }
