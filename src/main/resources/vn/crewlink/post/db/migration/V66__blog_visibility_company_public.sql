-- Migration: V66__blog_visibility_company_public.sql
-- Module: post
-- Blog chỉ còn hai phạm vi: COMPANY (mọi thành viên công ty) và PUBLIC (người ngoài đọc không cần đăng nhập).
-- GROUP/PRIVATE của blog bị bỏ nên group_id không còn ý nghĩa. Post giữ nguyên COMPANY/GROUP/PRIVATE.

ALTER TABLE blogs DROP CONSTRAINT ck_blogs_group;
ALTER TABLE blogs DROP CONSTRAINT ck_blogs_visibility;

-- Bài GROUP/PRIVATE cũ về COMPANY (hẹp nhất còn lại) — không bao giờ tự mở ra PUBLIC.
UPDATE blogs SET visibility = 'COMPANY' WHERE visibility IN ('GROUP', 'PRIVATE');

ALTER TABLE blogs DROP COLUMN group_id;
ALTER TABLE blogs ADD CONSTRAINT ck_blogs_visibility CHECK (visibility IN ('COMPANY', 'PUBLIC'));

-- Trang blog công khai chỉ đọc bài PUBLIC đã xuất bản, mới xuất bản trước.
CREATE INDEX ix_blogs_public ON blogs (tenant_id, published_at DESC, id DESC)
    WHERE deleted_at IS NULL AND status = 'PUBLISHED' AND visibility = 'PUBLIC';
