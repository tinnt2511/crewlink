package vn.crewlink.post;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.springframework.http.HttpMethod.DELETE;
import static org.springframework.http.HttpMethod.GET;
import static org.springframework.http.HttpMethod.POST;
import static org.springframework.http.HttpMethod.PUT;

import java.net.URI;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

/**
 * Blogs end-to-end (ADR-003/004/005): bản nháp → chờ duyệt → từ chối/duyệt → xuất bản → lưu trữ, revision mỗi lần
 * gửi duyệt/xuất bản, slug, HTML sinh từ JSON theo danh sách trắng, ảnh riêng tư, bình luận và cảm xúc dùng chung.
 */
class BlogIntegrationTest extends ContentTestSupport {

	private UUID tenant, otherTenant, an, binh, hr, admin;
	private String anToken, binhToken, hrToken, adminToken, outsiderToken, noPermissionToken;

	@BeforeEach
	void seed() {
		tenant = newTenant();
		otherTenant = newTenant();
		String[] writer = {PostPermissions.BLOG_READ, PostPermissions.BLOG_CREATE, PostPermissions.BLOG_UPDATE_OWN,
				PostPermissions.BLOG_DELETE_OWN, PostPermissions.CONTENT_INTERACT};
		UUID writerRole = newRole("BLOG_WRITER", writer);
		UUID reviewerRole = newRole("BLOG_REVIEWER", concat(writer, PostPermissions.BLOG_REVIEW, PostPermissions.BLOG_PUBLISH));
		UUID managerRole = newRole("BLOG_MANAGER", concat(writer, PostPermissions.BLOG_MANAGE));
		an = newUser(tenant, "Nguyễn Văn An", writerRole, "SELF");
		binh = newUser(tenant, "Trần Thị Bình", writerRole, "SELF");
		hr = newUser(tenant, "Lê HR", reviewerRole, "COMPANY");
		admin = newUser(tenant, "Quản trị", managerRole, "COMPANY");
		UUID outsider = newUser(otherTenant, "Người ngoài", writerRole, "SELF");
		UUID noPermission = newUser(tenant, "Không quyền", newRole("BLOG_NONE"), "COMPANY");
		anToken = login(an);
		binhToken = login(binh);
		hrToken = login(hr);
		adminToken = login(admin);
		outsiderToken = login(outsider);
		noPermissionToken = login(noPermission);
	}

	@Test
	@SuppressWarnings("unchecked")
	void draftIsReviewedRejectedResubmittedApprovedReadAndArchived() {
		UUID category = UUID.fromString((String) send(POST, adminToken, base() + "/categories", Map.of("name", "Tin tức")).getBody().get("id"));
		var created = send(POST, anToken, base() + "/blogs", blog("Chào mừng đến CrewLink", category, List.of("Văn hoá")));
		assertThat(created.getStatusCode()).as("%s", created.getBody()).isEqualTo(HttpStatus.CREATED);
		UUID id = UUID.fromString((String) created.getBody().get("id"));
		assertThat(created.getBody()).containsEntry("status", "DRAFT").containsEntry("slug", "chao-mung-den-crewlink")
				.containsEntry("readingTimeMin", 1).containsEntry("publishedAt", null);
		assertThat((String) created.getBody().get("bodyHtml")).isEqualTo("<h2>Giới thiệu</h2><p>Xin chào <strong>mọi người</strong>, "
				+ "xem <a href=\"https://crewlink.vn\" rel=\"noopener noreferrer nofollow\" target=\"_blank\">trang chủ</a></p>");
		assertThat((Map<String, Object>) created.getBody().get("category")).containsEntry("slug", "tin-tuc");
		assertThat(jdbc.queryForObject("SELECT body_json->>'type' FROM blogs WHERE id = ?", String.class, id)).isEqualTo("doc");

		// Bản nháp chỉ tác giả thấy; bài trùng tiêu đề nhận hậu tố số.
		assertThat(send(GET, binhToken, base() + "/blogs/" + id, null).getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
		assertThat((List<?>) send(GET, binhToken, base() + "/blogs", null).getBody().get("items")).isEmpty();
		assertThat(send(POST, binhToken, base() + "/blogs", blog("Chào mừng đến CrewLink", null, List.of())).getBody())
				.containsEntry("slug", "chao-mung-den-crewlink-2");

		// Gửi duyệt: khoá sửa, vào hàng chờ, lưu revision 1.
		assertThat(send(POST, anToken, base() + "/blogs/" + id + "/submit", null).getBody()).containsEntry("status", "PENDING_REVIEW");
		assertThat(send(PUT, anToken, base() + "/blogs/" + id, blog("Sửa khi chờ", null, List.of())).getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
		assertThat(send(GET, binhToken, base() + "/blogs/review-queue", null).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
		var queue = send(GET, hrToken, base() + "/blogs/review-queue", null);
		assertThat((List<Map<String, Object>>) queue.getBody().get("items")).extracting(b -> b.get("id")).containsExactly(id.toString());
		assertThat(send(GET, hrToken, base() + "/blogs/" + id, null).getStatusCode()).isEqualTo(HttpStatus.OK);
		assertThat(jdbc.queryForList("SELECT version_no FROM blog_revisions WHERE blog_id = ?", Integer.class, id)).containsExactly(1);

		// Từ chối phải có lý do; tác giả thấy lý do, sửa thì về nháp và slug đổi theo tiêu đề vì chưa từng xuất bản.
		assertThat(send(POST, hrToken, base() + "/blogs/" + id + "/reject", Map.of("reason", "")).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
		var rejected = send(POST, hrToken, base() + "/blogs/" + id + "/reject", Map.of("reason", "Thiếu ảnh minh hoạ"));
		assertThat(rejected.getBody()).containsEntry("status", "REJECTED");
		var seenRejected = send(GET, anToken, base() + "/blogs/" + id, null);
		assertThat((Map<String, Object>) seenRejected.getBody().get("lastReview")).containsEntry("decision", "REJECTED")
				.containsEntry("comment", "Thiếu ảnh minh hoạ");
		var edited = send(PUT, anToken, base() + "/blogs/" + id, blog("Chào mừng thành viên mới", category, List.of("Văn hoá", "Onboarding")));
		assertThat(edited.getBody()).containsEntry("status", "DRAFT").containsEntry("slug", "chao-mung-thanh-vien-moi");

		// Gửi lại → revision 2; người duyệt duyệt đúng revision đó.
		send(POST, anToken, base() + "/blogs/" + id + "/submit", null);
		assertThat(send(POST, anToken, base() + "/blogs/" + id + "/approve", null).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
		var approved = send(POST, hrToken, base() + "/blogs/" + id + "/approve", Map.of("comment", "Tốt"));
		assertThat(approved.getStatusCode()).as("%s", approved.getBody()).isEqualTo(HttpStatus.OK);
		assertThat(approved.getBody()).containsEntry("status", "PUBLISHED");
		assertThat(approved.getBody().get("publishedAt")).isNotNull();
		assertThat(jdbc.queryForMap("SELECT r.decision, v.version_no FROM blog_reviews r JOIN blog_revisions v ON v.id = r.revision_id "
				+ "WHERE r.blog_id = ? AND r.decision = 'APPROVED'", id)).containsEntry("version_no", 2);
		assertThat(send(POST, hrToken, base() + "/blogs/" + id + "/approve", null).getStatusCode()).isEqualTo(HttpStatus.CONFLICT);

		// Người đọc thấy bài đã xuất bản; lượt xem chỉ tính người khác tác giả.
		assertThat((List<Map<String, Object>>) send(GET, binhToken, base() + "/blogs", null).getBody().get("items"))
				.extracting(b -> b.get("id")).containsExactly(id.toString());
		assertThat(send(GET, binhToken, base() + "/blogs/" + id, null).getStatusCode()).isEqualTo(HttpStatus.OK);
		assertThat(send(GET, binhToken, base() + "/blogs/by-slug/chao-mung-thanh-vien-moi", null).getBody()).containsEntry("id", id.toString());
		send(GET, anToken, base() + "/blogs/" + id, null);
		assertThat(jdbc.queryForObject("SELECT view_count FROM blogs WHERE id = ?", Integer.class, id)).isEqualTo(2);
		for (String filter : List.of("q=thành viên", "categoryId=" + category, "tag=onboarding")) {
			assertThat((List<Map<String, Object>>) send(GET, binhToken, base() + "/blogs?" + filter, null).getBody().get("items"))
					.as(filter).extracting(b -> b.get("id")).containsExactly(id.toString());
		}
		assertThat((List<?>) send(GET, binhToken, base() + "/blogs?q=lương", null).getBody().get("items")).isEmpty();

		// Lịch sử chỉ tác giả/người duyệt/quản lý; bài đã xuất bản không sửa thẳng nếu thiếu BLOG_PUBLISH.
		assertThat((List<Map<String, Object>>) rest.exchange(base() + "/blogs/" + id + "/revisions", GET, auth(anToken, null), List.class).getBody())
				.extracting(r -> r.get("versionNo")).containsExactly(2, 1);
		assertThat((List<?>) rest.exchange(base() + "/blogs/" + id + "/reviews", GET, auth(hrToken, null), List.class).getBody()).hasSize(2);
		assertThat(send(GET, binhToken, base() + "/blogs/" + id + "/revisions", null).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
		assertThat(send(PUT, anToken, base() + "/blogs/" + id, blog("Sửa sau xuất bản", null, List.of())).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);

		// Bình luận/cảm xúc dùng chung với post, counter trên bảng blogs.
		assertThat(send(POST, binhToken, base() + "/blogs/" + id + "/comments", Map.of("content", "Bài hay!")).getStatusCode()).isEqualTo(HttpStatus.CREATED);
		assertThat(send(PUT, binhToken, base() + "/blogs/" + id + "/reactions", Map.of("type", "WOW")).getBody()).containsEntry("total", 1);
		assertThat(jdbc.queryForMap("SELECT comment_count, reaction_count FROM blogs WHERE id = ?", id))
				.containsEntry("comment_count", 1).containsEntry("reaction_count", 1);
		assertThat(jdbc.queryForObject("SELECT target_type FROM content_comments WHERE target_id = ?", String.class, id)).isEqualTo("BLOG");

		// Lưu trữ: rời danh sách, vẫn mở được nhưng không nhận tương tác mới.
		assertThat(send(POST, binhToken, base() + "/blogs/" + id + "/archive", null).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
		assertThat(send(POST, anToken, base() + "/blogs/" + id + "/archive", null).getBody()).containsEntry("status", "ARCHIVED");
		assertThat((List<?>) send(GET, binhToken, base() + "/blogs", null).getBody().get("items")).isEmpty();
		assertThat(send(GET, binhToken, base() + "/blogs/" + id, null).getStatusCode()).isEqualTo(HttpStatus.OK);
		assertThat(send(POST, binhToken, base() + "/blogs/" + id + "/comments", Map.of("content", "?")).getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
		assertThat((List<Map<String, Object>>) send(GET, anToken, base() + "/blogs/mine?status=ARCHIVED", null).getBody().get("items"))
				.extracting(b -> b.get("id")).containsExactly(id.toString());

		assertThat(jdbc.queryForList("SELECT action FROM audit_entries WHERE aggregate_id = ? ORDER BY occurred_at", String.class, id))
				.containsExactly("CREATED", "SUBMITTED", "REJECTED", "UPDATED", "SUBMITTED", "APPROVED", "ARCHIVED");
	}

	@Test
	@SuppressWarnings("unchecked")
	void publisherSkipsReviewButNobodyApprovesOwnBlogAndManagerModerates() {
		UUID direct = createBlog(hrToken, "Thông báo nghỉ lễ");
		var published = send(POST, hrToken, base() + "/blogs/" + direct + "/publish", null);
		assertThat(published.getBody()).containsEntry("status", "PUBLISHED");
		// BLOG_PUBLISH chỉ áp cho bài của chính mình.
		UUID ofAn = createBlog(anToken, "Bài của An");
		assertThat(send(POST, hrToken, base() + "/blogs/" + ofAn + "/publish", null).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);

		// Sửa bài đã xuất bản bằng BLOG_PUBLISH: vẫn xuất bản, thêm revision, slug giữ nguyên để link cũ còn sống.
		var editedLive = send(PUT, hrToken, base() + "/blogs/" + direct, blog("Thông báo nghỉ lễ 2/9 (cập nhật)", null, List.of()));
		assertThat(editedLive.getBody()).containsEntry("status", "PUBLISHED").containsEntry("slug", "thong-bao-nghi-le")
				.containsEntry("publishedAt", published.getBody().get("publishedAt"));
		assertThat(jdbc.queryForList("SELECT version_no FROM blog_revisions WHERE blog_id = ? ORDER BY version_no", Integer.class, direct))
				.containsExactly(1, 2);

		// Người duyệt không tự duyệt bài mình gửi; rút lại thì về nháp.
		UUID own = createBlog(hrToken, "Bài HR gửi duyệt");
		send(POST, hrToken, base() + "/blogs/" + own + "/submit", null);
		assertThat(send(POST, hrToken, base() + "/blogs/" + own + "/approve", null).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
		assertThat(send(POST, hrToken, base() + "/blogs/" + own + "/withdraw", null).getBody()).containsEntry("status", "DRAFT");
		assertThat(send(POST, hrToken, base() + "/blogs/" + own + "/withdraw", null).getStatusCode()).isEqualTo(HttpStatus.CONFLICT);

		// Quản lý gỡ bình luận người khác và xoá blog người khác; người thường thì không.
		String comment = (String) send(POST, binhToken, base() + "/blogs/" + direct + "/comments", Map.of("content", "Spam")).getBody().get("id");
		assertThat(send(DELETE, anToken, base() + "/blogs/" + direct + "/comments/" + comment, null).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
		assertThat(send(DELETE, adminToken, base() + "/blogs/" + direct + "/comments/" + comment, null).getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT);
		assertThat(jdbc.queryForObject("SELECT comment_count FROM blogs WHERE id = ?", Integer.class, direct)).isZero();
		assertThat(send(DELETE, binhToken, base() + "/blogs/" + direct, null).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
		assertThat(send(DELETE, adminToken, base() + "/blogs/" + direct, null).getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT);
		assertThat(jdbc.queryForObject("SELECT deleted_by FROM blogs WHERE id = ?", UUID.class, direct)).isEqualTo(admin);
		assertThat(send(GET, binhToken, base() + "/blogs/" + direct, null).getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
		// Quản lý xem được bản nháp của người khác.
		assertThat(send(GET, adminToken, base() + "/blogs/" + ofAn, null).getStatusCode()).isEqualTo(HttpStatus.OK);

		// Chuyên mục: chỉ quản lý tạo/sửa; trùng tên → 409; chuyên mục đã tắt không chọn được cho bài mới.
		assertThat(send(POST, hrToken, base() + "/categories", Map.of("name", "Sự kiện")).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
		UUID events = UUID.fromString((String) send(POST, adminToken, base() + "/categories", Map.of("name", "Sự kiện", "sortOrder", 2))
				.getBody().get("id"));
		assertThat(send(POST, adminToken, base() + "/categories", Map.of("name", "sự kiện")).getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
		assertThat(send(PUT, adminToken, base() + "/categories/" + events, Map.of("name", "Sự kiện", "active", false)).getBody())
				.containsEntry("active", false);
		assertThat(send(POST, anToken, base() + "/blogs", blog("Bài mới", events, List.of())).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
		assertThat((List<Map<String, Object>>) rest.exchange(base() + "/categories", GET, auth(anToken, null), List.class).getBody())
				.extracting(c -> c.get("name")).containsExactly("Sự kiện");

		// Lọc q không dấu, khớp chuỗi con, giữ thứ tự sortOrder; q rỗng/không có chữ số thì trả cả danh sách.
		send(POST, adminToken, base() + "/categories", Map.of("name", "Đào tạo", "sortOrder", 1));
		send(POST, adminToken, base() + "/categories", Map.of("name", "Kiến thức nội bộ", "sortOrder", 3));
		Map<String, List<String>> cases = new java.util.LinkedHashMap<>();
		cases.put("kiện", List.of("Sự kiện", "Kiến thức nội bộ"));
		cases.put("KIEN", List.of("Sự kiện", "Kiến thức nội bộ"));
		cases.put("dao tao", List.of("Đào tạo"));
		cases.put("noi", List.of("Kiến thức nội bộ"));
		cases.put("lương", List.of());
		cases.put(" ", List.of("Đào tạo", "Sự kiện", "Kiến thức nội bộ"));
		cases.put("%", List.of("Đào tạo", "Sự kiện", "Kiến thức nội bộ"));
		cases.forEach((q, expected) -> assertThat((List<Map<String, Object>>) rest.exchange(base() + "/categories?q={q}", GET,
				auth(anToken, null), List.class, q).getBody()).as("q=%s", q).extracting(c -> c.get("name")).containsExactlyElementsOf(expected));
	}

	@Test
	@SuppressWarnings("unchecked")
	void bodyHtmlComesFromWhitelistAndImagesMustBelongToTheBlog() {
		Map<String, Object> scriptText = doc(Map.of("type", "paragraph", "content", List.of(text("<script>alert(1)</script>"))));
		var escaped = send(POST, anToken, base() + "/blogs", Map.of("title", "XSS", "body", scriptText));
		assertThat(escaped.getBody()).containsEntry("bodyHtml", "<p>&lt;script&gt;alert(1)&lt;/script&gt;</p>");
		for (Map<String, Object> bad : List.of(
				doc(Map.of("type", "iframe")),
				doc(Map.of("type", "paragraph", "content", List.of(Map.of("type", "text", "text", "x",
						"marks", List.of(Map.of("type", "link", "attrs", Map.of("href", "javascript:alert(1)"))))))),
				Map.<String, Object>of("type", "paragraph"),
				doc(Map.of("type", "image", "attrs", Map.of("mediaId", UUID.randomUUID().toString()))))) {
			assertThat(send(POST, anToken, base() + "/blogs", Map.of("title", "Sai", "body", bad)).getStatusCode()).as("%s", bad)
					.isEqualTo(HttpStatus.BAD_REQUEST);
		}

		UUID id = createBlog(anToken, "Ảnh công trình");
		var image = upload(anToken, base() + "/blogs/" + id + "/media", "cong-trinh.png", PNG);
		assertThat(image.getStatusCode()).as("%s", image.getBody()).isEqualTo(HttpStatus.CREATED);
		UUID media = UUID.fromString((String) image.getBody().get("id"));
		assertThat(upload(anToken, base() + "/blogs/" + id + "/media", "bao-cao.pdf", "%PDF-1.4".getBytes()).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
		assertThat(upload(binhToken, base() + "/blogs/" + id + "/media", "x.png", PNG).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
		assertThat(jdbc.queryForMap("SELECT f.owner_module, f.owner_record_id FROM blog_media m JOIN stored_files f ON f.id = m.file_id WHERE m.id = ?", media))
				.containsEntry("owner_module", "BLOG").containsEntry("owner_record_id", id);

		var withImage = new HashMap<String, Object>(Map.of("title", "Ảnh công trình", "coverMediaId", media.toString(),
				"body", doc(Map.of("type", "image", "attrs", Map.of("mediaId", media.toString(), "alt", "Công trình \"A\"")))));
		var updated = send(PUT, anToken, base() + "/blogs/" + id, withImage);
		assertThat(updated.getStatusCode()).as("%s", updated.getBody()).isEqualTo(HttpStatus.OK);
		assertThat(updated.getBody()).containsEntry("coverMediaId", media.toString())
				.containsEntry("bodyHtml", "<img data-media-id=\"" + media + "\" alt=\"Công trình &quot;A&quot;\">");
		assertThat((List<?>) updated.getBody().get("media")).hasSize(1);

		// Ảnh của bản nháp: người khác không xin được link; xuất bản rồi thì được và tải đúng nội dung.
		assertThat(send(GET, binhToken, base() + "/blogs/" + id + "/media/" + media + "/url", null).getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
		send(POST, anToken, base() + "/blogs/" + id + "/submit", null);
		send(POST, hrToken, base() + "/blogs/" + id + "/approve", null);
		var link = send(GET, binhToken, base() + "/blogs/" + id + "/media/" + media + "/url", null);
		assertThat(link.getStatusCode()).isEqualTo(HttpStatus.OK);
		URI signed = URI.create((String) link.getBody().get("url"));
		assertThat(rest.getForEntity(signed.getRawPath() + "?" + signed.getRawQuery(), byte[].class).getBody()).isEqualTo(PNG);
		assertThat(send(GET, outsiderToken, base() + "/blogs/" + id + "/media/" + media + "/url", null).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
	}

	@Test
	@SuppressWarnings("unchecked")
	void companyBlogsStayInsideWhilePublicBlogsAreReadableWithoutLogin() {
		// Bài nội bộ (mặc định COMPANY) đi qua duyệt; bài PUBLIC có ảnh bìa, tác giả tự xuất bản.
		UUID internal = createBlog(anToken, "Lịch họp nội bộ");
		send(POST, anToken, base() + "/blogs/" + internal + "/submit", null);
		send(POST, hrToken, base() + "/blogs/" + internal + "/approve", null);
		var request = blog("Tuyển dụng kỹ sư", null, List.of("Tuyển dụng"));
		request.put("visibility", "PUBLIC");
		var created = send(POST, hrToken, base() + "/blogs", request);
		assertThat(created.getBody()).containsEntry("visibility", "PUBLIC").doesNotContainKey("groupId");
		UUID open = UUID.fromString((String) created.getBody().get("id"));
		UUID cover = UUID.fromString((String) upload(hrToken, base() + "/blogs/" + open + "/media", "bia.png", PNG).getBody().get("id"));
		request.put("coverMediaId", cover.toString());
		assertThat(send(PUT, hrToken, base() + "/blogs/" + open, request).getStatusCode()).isEqualTo(HttpStatus.OK);
		send(POST, hrToken, base() + "/blogs/" + open + "/publish", null);
		assertThat(jdbc.queryForObject("SELECT visibility FROM blogs WHERE id = ?", String.class, open)).isEqualTo("PUBLIC");

		// Bản nháp PUBLIC chưa xuất bản thì người ngoài vẫn không thấy.
		var draftRequest = blog("Nháp công khai", null, List.of());
		draftRequest.put("visibility", "PUBLIC");
		UUID publicDraft = UUID.fromString((String) send(POST, anToken, base() + "/blogs", draftRequest).getBody().get("id"));

		// Thành viên công ty thấy cả hai loại.
		assertThat((List<Map<String, Object>>) send(GET, binhToken, base() + "/blogs", null).getBody().get("items"))
				.extracting(b -> b.get("id"), b -> b.get("visibility"))
				.containsExactly(tuple(open.toString(), "PUBLIC"),
						tuple(internal.toString(), "COMPANY"));
		assertThat(send(GET, binhToken, base() + "/blogs/" + internal, null).getStatusCode()).isEqualTo(HttpStatus.OK);

		// Người ngoài, không token: chỉ bài PUBLIC đã xuất bản; bài nội bộ/bản nháp → 404 như không tồn tại.
		var page = rest.getForEntity(publicBase() + "/blogs", Map.class);
		assertThat(page.getStatusCode()).isEqualTo(HttpStatus.OK);
		assertThat((List<Map<String, Object>>) page.getBody().get("items")).extracting(b -> b.get("id")).containsExactly(open.toString());
		assertThat((List<?>) rest.getForEntity(publicBase() + "/blogs?tag=tuyen-dung", Map.class).getBody().get("items")).hasSize(1);
		var read = rest.getForEntity(publicBase() + "/blogs/" + open, Map.class);
		assertThat(read.getStatusCode()).isEqualTo(HttpStatus.OK);
		assertThat(read.getBody()).containsEntry("title", "Tuyển dụng kỹ sư").containsEntry("lastReview", null);
		assertThat((Map<String, Object>) read.getBody().get("reactions")).containsEntry("myReaction", null);
		assertThat(rest.getForEntity(publicBase() + "/blogs/by-slug/tuyen-dung-ky-su", Map.class).getBody()).containsEntry("id", open.toString());
		assertThat(jdbc.queryForObject("SELECT view_count FROM blogs WHERE id = ?", Integer.class, open)).isEqualTo(2);
		for (UUID hidden : List.of(internal, publicDraft, UUID.randomUUID())) {
			assertThat(rest.getForEntity(publicBase() + "/blogs/" + hidden, Map.class).getStatusCode()).as("%s", hidden).isEqualTo(HttpStatus.NOT_FOUND);
		}
		assertThat(rest.getForEntity(publicBase() + "/blogs/by-slug/lich-hop-noi-bo", Map.class).getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
		// Cursor là bài nội bộ → 400, không dò được bài nội bộ qua before; công ty khác không thấy bài công ty này.
		assertThat(rest.getForEntity(publicBase() + "/blogs?before=" + internal, Map.class).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
		assertThat((List<?>) rest.getForEntity("/api/public/blogs/tenants/" + otherTenant + "/blogs", Map.class).getBody().get("items")).isEmpty();

		// Ảnh của bài công khai ký link được không cần đăng nhập và tải đúng nội dung.
		var link = rest.getForEntity(publicBase() + "/blogs/" + open + "/media/" + cover + "/url", Map.class);
		assertThat(link.getStatusCode()).as("%s", link.getBody()).isEqualTo(HttpStatus.OK);
		URI signed = URI.create((String) link.getBody().get("url"));
		assertThat(rest.getForEntity(signed.getRawPath() + "?" + signed.getRawQuery(), byte[].class).getBody()).isEqualTo(PNG);
		assertThat(rest.getForEntity(publicBase() + "/blogs/" + internal + "/media/" + cover + "/url", Map.class).getStatusCode())
				.isEqualTo(HttpStatus.NOT_FOUND);

		// Tương tác vẫn cần đăng nhập: endpoint ghi chỉ có ở API nội bộ.
		assertThat(rest.postForEntity(base() + "/blogs/" + open + "/comments", Map.of("content", "Hay"), Map.class).getStatusCode())
				.isEqualTo(HttpStatus.UNAUTHORIZED);

		// Chuyển về COMPANY thì người ngoài mất quyền đọc ngay.
		request.put("visibility", "COMPANY");
		assertThat(send(PUT, hrToken, base() + "/blogs/" + open, request).getBody()).containsEntry("visibility", "COMPANY");
		assertThat(rest.getForEntity(publicBase() + "/blogs/" + open, Map.class).getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
		assertThat((List<?>) rest.getForEntity(publicBase() + "/blogs", Map.class).getBody().get("items")).isEmpty();
	}

	@Test
	void rejectsMissingTokenBadInputForeignCompanyAndMissingPermission() {
		UUID id = createBlog(anToken, "Bài gốc");
		// 401
		assertThat(rest.getForEntity(base() + "/blogs", Map.class).getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
		assertThat(rest.postForEntity(base() + "/blogs", blog("x", null, List.of()), Map.class).getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
		// 400
		assertThat(send(POST, anToken, base() + "/blogs", blog(" ", null, List.of())).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
		assertThat(send(POST, anToken, base() + "/blogs", Map.of("title", "Thiếu nội dung")).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
		assertThat(send(POST, anToken, base() + "/blogs", blog("x".repeat(256), null, List.of())).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
		assertThat(send(POST, anToken, base() + "/blogs", blog("x", UUID.randomUUID(), List.of())).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
		assertThat(send(GET, anToken, base() + "/blogs?before=" + UUID.randomUUID(), null).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
		assertThat(send(GET, anToken, base() + "/blogs/mine?status=UNKNOWN", null).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
		// Blog chỉ còn COMPANY/PUBLIC; GROUP/PRIVATE chỉ dành cho post.
		for (String visibility : List.of("GROUP", "PRIVATE")) {
			var request = blog("x", null, List.of());
			request.put("visibility", visibility);
			assertThat(send(POST, anToken, base() + "/blogs", request).getStatusCode()).as(visibility).isEqualTo(HttpStatus.BAD_REQUEST);
		}
		// 403: thiếu permission, người công ty khác, người không phải tác giả.
		assertThat(send(GET, noPermissionToken, base() + "/blogs", null).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
		assertThat(send(GET, outsiderToken, base() + "/blogs", null).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
		assertThat(send(POST, outsiderToken, base() + "/blogs", blog("x", null, List.of())).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
		assertThat(send(PUT, binhToken, base() + "/blogs/" + id, blog("x", null, List.of())).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
		assertThat(send(POST, binhToken, base() + "/blogs/" + id + "/submit", null).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
		assertThat(send(POST, anToken, base() + "/blogs/" + id + "/publish", null).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
		// 404: không tồn tại, công ty khác, slug không có.
		assertThat(send(GET, anToken, base() + "/blogs/" + UUID.randomUUID(), null).getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
		assertThat(send(GET, outsiderToken, "/api/blogs/tenants/" + otherTenant + "/blogs/" + id, null).getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
		assertThat(send(GET, anToken, base() + "/blogs/by-slug/khong-co", null).getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
		assertThat(send(PUT, adminToken, base() + "/categories/" + UUID.randomUUID(), Map.of("name", "x")).getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
		// Bản nháp chưa xuất bản thì không nhận bình luận/cảm xúc kể cả từ tác giả.
		assertThat(send(PUT, anToken, base() + "/blogs/" + id + "/reactions", Map.of("type", "LIKE")).getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
		assertThat(jdbc.queryForObject("SELECT count(*) FROM blogs WHERE tenant_id = ?", Integer.class, tenant)).isEqualTo(1);
	}

	private UUID createBlog(String token, String title) {
		var response = send(POST, token, base() + "/blogs", blog(title, null, List.of()));
		assertThat(response.getStatusCode()).as("%s", response.getBody()).isEqualTo(HttpStatus.CREATED);
		return UUID.fromString((String) response.getBody().get("id"));
	}

	private static HashMap<String, Object> blog(String title, UUID category, List<String> tags) {
		Map<String, Object> body = doc(
				Map.of("type", "heading", "attrs", Map.of("level", 2), "content", List.of(text("Giới thiệu"))),
				Map.of("type", "paragraph", "content", List.of(text("Xin chào "),
						Map.of("type", "text", "text", "mọi người", "marks", List.of(Map.of("type", "bold"))), text(", xem "),
						Map.of("type", "text", "text", "trang chủ", "marks", List.of(Map.of("type", "link", "attrs", Map.of("href", "https://crewlink.vn")))))));
		var request = new HashMap<String, Object>(Map.of("title", title, "summary", "Tóm tắt " + title, "body", body, "tags", tags));
		if (category != null) request.put("categoryId", category.toString());
		return request;
	}

	@SafeVarargs
	private static Map<String, Object> doc(Map<String, Object>... blocks) {
		return Map.of("type", "doc", "content", List.of(blocks));
	}

	private static Map<String, Object> text(String value) {
		return Map.of("type", "text", "text", value);
	}

	private static String[] concat(String[] base, String... extra) {
		String[] result = java.util.Arrays.copyOf(base, base.length + extra.length);
		System.arraycopy(extra, 0, result, base.length, extra.length);
		return result;
	}

	private String base() {
		return "/api/blogs/tenants/" + tenant;
	}

	private String publicBase() {
		return "/api/public/blogs/tenants/" + tenant;
	}
}
