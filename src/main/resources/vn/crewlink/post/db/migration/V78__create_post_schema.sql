-- Migration: V78__create_post_schema.sql
-- Module: post
-- Posts (bài ngắn trên bảng tin) và Blogs (bài dài có duyệt) là hai aggregate riêng (ADR-001), dùng chung tag,
-- bình luận và cảm xúc. "Group" trong ADR-002 ánh xạ vào đơn vị tổ chức (org_units) vì hệ thống chưa có module Groups.
-- Nội dung xoá mềm (deleted_at) để nhật ký audit còn trỏ được tới bản ghi (ADR-005).

CREATE TABLE posts (
    id uuid PRIMARY KEY,
    tenant_id uuid NOT NULL REFERENCES tenants (id),
    author_user_id uuid NOT NULL REFERENCES users (id),
    group_id uuid REFERENCES org_units (id),
    content text NOT NULL,
    visibility varchar(16) NOT NULL,
    status varchar(16) NOT NULL,
    edited_at timestamptz,
    pinned_at timestamptz,
    pinned_by uuid REFERENCES users (id),
    hidden_at timestamptz,
    hidden_by uuid REFERENCES users (id),
    hidden_reason varchar(500),
    comment_count integer NOT NULL DEFAULT 0,
    reaction_count integer NOT NULL DEFAULT 0,
    deleted_at timestamptz,
    deleted_by uuid REFERENCES users (id),
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT ck_posts_content_length CHECK (char_length(content) BETWEEN 1 AND 5000),
    CONSTRAINT ck_posts_visibility CHECK (visibility IN ('COMPANY', 'GROUP', 'PRIVATE')),
    CONSTRAINT ck_posts_group CHECK ((visibility = 'GROUP') = (group_id IS NOT NULL)),
    CONSTRAINT ck_posts_status CHECK (status IN ('PUBLISHED', 'HIDDEN')),
    CONSTRAINT ck_posts_hidden CHECK ((status = 'HIDDEN') = (hidden_at IS NOT NULL) AND (hidden_at IS NULL) = (hidden_by IS NULL)),
    CONSTRAINT ck_posts_pinned CHECK ((pinned_at IS NULL) = (pinned_by IS NULL)),
    CONSTRAINT ck_posts_deleted CHECK ((deleted_at IS NULL) = (deleted_by IS NULL)),
    -- Bài đã gỡ/đã ẩn không được ghim, kẻo chiếm chỗ ghim mà không ai thấy.
    CONSTRAINT ck_posts_pinned_visible CHECK (pinned_at IS NULL OR (deleted_at IS NULL AND status = 'PUBLISHED')),
    CONSTRAINT ck_posts_counters CHECK (comment_count >= 0 AND reaction_count >= 0)
);
-- ADR-008: feed cursor theo (created_at, id).
CREATE INDEX ix_posts_feed ON posts (tenant_id, visibility, group_id, created_at DESC, id DESC)
    WHERE deleted_at IS NULL AND status = 'PUBLISHED';
CREATE INDEX ix_posts_author ON posts (author_user_id, created_at DESC, id DESC) WHERE deleted_at IS NULL;
CREATE INDEX ix_posts_pinned ON posts (tenant_id, pinned_at DESC) WHERE pinned_at IS NOT NULL;

-- Tệp trỏ tới stored_files (bảng media chung của storage), PRIVATE_SIGNED, owner_module = 'POST', owner_record_id = post_id.
CREATE TABLE post_media (
    id uuid PRIMARY KEY,
    post_id uuid NOT NULL REFERENCES posts (id),
    file_id uuid NOT NULL REFERENCES stored_files (id),
    kind varchar(8) NOT NULL,
    sort_order integer NOT NULL,
    file_name varchar(255) NOT NULL,
    content_type varchar(100) NOT NULL,
    size_bytes bigint NOT NULL,
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT ck_post_media_kind CHECK (kind IN ('IMAGE', 'FILE')),
    UNIQUE (post_id, sort_order),
    UNIQUE (post_id, file_id)
);

CREATE TABLE post_mentions (
    id uuid PRIMARY KEY,
    post_id uuid NOT NULL REFERENCES posts (id),
    mentioned_user_id uuid NOT NULL REFERENCES users (id),
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now(),
    UNIQUE (post_id, mentioned_user_id)
);
CREATE INDEX ix_post_mentions_user ON post_mentions (mentioned_user_id);

-- Tag dùng chung cho Post và Blog, riêng từng công ty.
CREATE TABLE tags (
    id uuid PRIMARY KEY,
    tenant_id uuid NOT NULL REFERENCES tenants (id),
    name varchar(50) NOT NULL,
    slug varchar(60) NOT NULL,
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now(),
    UNIQUE (tenant_id, slug)
);

CREATE TABLE post_tags (
    id uuid PRIMARY KEY,
    post_id uuid NOT NULL REFERENCES posts (id),
    tag_id uuid NOT NULL REFERENCES tags (id),
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now(),
    UNIQUE (post_id, tag_id)
);
CREATE INDEX ix_post_tags_tag ON post_tags (tag_id, post_id);

CREATE TABLE blog_categories (
    id uuid PRIMARY KEY,
    tenant_id uuid NOT NULL REFERENCES tenants (id),
    name varchar(100) NOT NULL,
    slug varchar(120) NOT NULL,
    sort_order integer NOT NULL DEFAULT 0,
    active boolean NOT NULL DEFAULT true,
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now(),
    UNIQUE (tenant_id, slug)
);

-- body_json là nguồn gốc (ProseMirror/TipTap); body_html do server sinh lại từ body_json theo danh sách trắng (ADR-003).
CREATE TABLE blogs (
    id uuid PRIMARY KEY,
    tenant_id uuid NOT NULL REFERENCES tenants (id),
    author_user_id uuid NOT NULL REFERENCES users (id),
    group_id uuid REFERENCES org_units (id),
    category_id uuid REFERENCES blog_categories (id),
    title varchar(255) NOT NULL,
    slug varchar(300) NOT NULL,
    summary varchar(500),
    body_json jsonb NOT NULL,
    body_html text NOT NULL,
    cover_media_id uuid,
    visibility varchar(16) NOT NULL,
    status varchar(16) NOT NULL,
    reading_time_min smallint NOT NULL,
    view_count integer NOT NULL DEFAULT 0,
    comment_count integer NOT NULL DEFAULT 0,
    reaction_count integer NOT NULL DEFAULT 0,
    submitted_at timestamptz,
    published_at timestamptz,
    archived_at timestamptz,
    deleted_at timestamptz,
    deleted_by uuid REFERENCES users (id),
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT ck_blogs_title CHECK (char_length(title) >= 1),
    CONSTRAINT ck_blogs_visibility CHECK (visibility IN ('COMPANY', 'GROUP', 'PRIVATE')),
    CONSTRAINT ck_blogs_group CHECK ((visibility = 'GROUP') = (group_id IS NOT NULL)),
    CONSTRAINT ck_blogs_status CHECK (status IN ('DRAFT', 'PENDING_REVIEW', 'PUBLISHED', 'REJECTED', 'ARCHIVED')),
    CONSTRAINT ck_blogs_published CHECK (status <> 'PUBLISHED' OR published_at IS NOT NULL),
    CONSTRAINT ck_blogs_archived CHECK ((status = 'ARCHIVED') = (archived_at IS NOT NULL)),
    CONSTRAINT ck_blogs_deleted CHECK ((deleted_at IS NULL) = (deleted_by IS NULL)),
    CONSTRAINT ck_blogs_counters CHECK (view_count >= 0 AND comment_count >= 0 AND reaction_count >= 0),
    UNIQUE (tenant_id, slug)
);
CREATE INDEX ix_blogs_published ON blogs (tenant_id, published_at DESC, id DESC) WHERE deleted_at IS NULL AND status = 'PUBLISHED';
CREATE INDEX ix_blogs_category ON blogs (category_id, published_at DESC) WHERE deleted_at IS NULL AND status = 'PUBLISHED';
CREATE INDEX ix_blogs_author ON blogs (author_user_id, created_at DESC, id DESC) WHERE deleted_at IS NULL;
CREATE INDEX ix_blogs_review_queue ON blogs (tenant_id, submitted_at) WHERE deleted_at IS NULL AND status = 'PENDING_REVIEW';
-- Cấu hình 'simple' vì Postgres không có từ điển tiếng Việt; biểu thức phải trùng với câu truy vấn để index được dùng.
CREATE INDEX ix_blogs_search ON blogs USING gin (to_tsvector('simple', title || ' ' || coalesce(summary, '')));

-- Ảnh của blog (bìa và ảnh nhúng trong nội dung), owner_module = 'BLOG', owner_record_id = blog_id.
CREATE TABLE blog_media (
    id uuid PRIMARY KEY,
    blog_id uuid NOT NULL REFERENCES blogs (id),
    file_id uuid NOT NULL REFERENCES stored_files (id),
    file_name varchar(255) NOT NULL,
    content_type varchar(100) NOT NULL,
    size_bytes bigint NOT NULL,
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now(),
    UNIQUE (blog_id, file_id)
);
CREATE INDEX ix_blog_media_blog ON blog_media (blog_id);
ALTER TABLE blogs ADD CONSTRAINT fk_blogs_cover FOREIGN KEY (cover_media_id) REFERENCES blog_media (id);

CREATE TABLE blog_tags (
    id uuid PRIMARY KEY,
    blog_id uuid NOT NULL REFERENCES blogs (id),
    tag_id uuid NOT NULL REFERENCES tags (id),
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now(),
    UNIQUE (blog_id, tag_id)
);
CREATE INDEX ix_blog_tags_tag ON blog_tags (tag_id, blog_id);

-- Snapshot mỗi lần gửi duyệt hoặc xuất bản để đối chiếu khi có tranh chấp nội dung.
CREATE TABLE blog_revisions (
    id uuid PRIMARY KEY,
    blog_id uuid NOT NULL REFERENCES blogs (id),
    version_no integer NOT NULL,
    title varchar(255) NOT NULL,
    summary varchar(500),
    body_json jsonb NOT NULL,
    created_by uuid NOT NULL REFERENCES users (id),
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now(),
    UNIQUE (blog_id, version_no)
);

CREATE TABLE blog_reviews (
    id uuid PRIMARY KEY,
    blog_id uuid NOT NULL REFERENCES blogs (id),
    revision_id uuid NOT NULL REFERENCES blog_revisions (id),
    reviewer_id uuid NOT NULL REFERENCES users (id),
    decision varchar(16) NOT NULL,
    comment varchar(2000),
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT ck_blog_reviews_decision CHECK (decision IN ('APPROVED', 'REJECTED')),
    -- Từ chối phải có lý do để tác giả biết cần sửa gì.
    CONSTRAINT ck_blog_reviews_reason CHECK (decision = 'APPROVED' OR char_length(comment) >= 1)
);
CREATE INDEX ix_blog_reviews_blog ON blog_reviews (blog_id, created_at);

-- ADR-006: bình luận/cảm xúc tham chiếu đa hình (target_type, target_id), không có FK cứng tới posts/blogs.
CREATE TABLE content_comments (
    id uuid PRIMARY KEY,
    tenant_id uuid NOT NULL REFERENCES tenants (id),
    target_type varchar(16) NOT NULL,
    target_id uuid NOT NULL,
    author_user_id uuid NOT NULL REFERENCES users (id),
    content varchar(2000) NOT NULL,
    edited_at timestamptz,
    deleted_at timestamptz,
    deleted_by uuid REFERENCES users (id),
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT ck_content_comments_target CHECK (target_type IN ('POST', 'BLOG')),
    CONSTRAINT ck_content_comments_content CHECK (char_length(content) >= 1),
    CONSTRAINT ck_content_comments_deleted CHECK ((deleted_at IS NULL) = (deleted_by IS NULL))
);
CREATE INDEX ix_content_comments_target ON content_comments (target_type, target_id, created_at, id) WHERE deleted_at IS NULL;

-- Mỗi người một cảm xúc trên một nội dung; UNIQUE chặn hai request song song cùng thêm.
CREATE TABLE content_reactions (
    id uuid PRIMARY KEY,
    tenant_id uuid NOT NULL REFERENCES tenants (id),
    target_type varchar(16) NOT NULL,
    target_id uuid NOT NULL,
    user_id uuid NOT NULL REFERENCES users (id),
    reaction_type varchar(16) NOT NULL,
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT ck_content_reactions_target CHECK (target_type IN ('POST', 'BLOG')),
    CONSTRAINT ck_content_reactions_type CHECK (reaction_type IN ('LIKE', 'LOVE', 'HAHA', 'WOW', 'SAD', 'ANGRY')),
    UNIQUE (target_type, target_id, user_id)
);
CREATE INDEX ix_content_reactions_target ON content_reactions (target_type, target_id, created_at, id);
CREATE INDEX ix_content_reactions_user ON content_reactions (user_id, target_type, target_id);
