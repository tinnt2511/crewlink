package vn.crewlink.post;

import static org.assertj.core.api.Assertions.assertThat;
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
 * Posts end-to-end: JWT thật từ /api/auth/login, dữ liệu kiểm trực tiếp trong Postgres. Nhân viên được gán phạm vi
 * SELF để kiểm chứng họ vẫn thấy bảng tin công ty mình; HR có phạm vi COMPANY và quyền kiểm duyệt.
 */
class PostIntegrationTest extends ContentTestSupport {

	private UUID tenant, otherTenant, an, binh, hr, engineering, teamA, sales;
	private String anToken, binhToken, hrToken, outsiderToken, noPermissionToken;

	@BeforeEach
	void seed() {
		tenant = newTenant();
		otherTenant = newTenant();
		UUID memberRole = newRole("POST_MEMBER", PostPermissions.POST_READ, PostPermissions.POST_CREATE,
				PostPermissions.POST_UPDATE_OWN, PostPermissions.POST_DELETE_OWN, PostPermissions.CONTENT_INTERACT);
		UUID moderatorRole = newRole("POST_MOD", PostPermissions.POST_READ, PostPermissions.POST_CREATE,
				PostPermissions.POST_UPDATE_OWN, PostPermissions.POST_DELETE_OWN, PostPermissions.CONTENT_INTERACT,
				PostPermissions.POST_MODERATE);
		UUID emptyRole = newRole("POST_NONE");
		an = newUser(tenant, "Nguyễn Văn An", memberRole, "SELF");
		binh = newUser(tenant, "Trần Thị Bình", memberRole, "SELF");
		hr = newUser(tenant, "Lê HR", moderatorRole, "COMPANY");
		UUID outsider = newUser(otherTenant, "Người ngoài", memberRole, "SELF");
		UUID noPermission = newUser(tenant, "Không quyền", emptyRole, "COMPANY");
		// An ở Tổ A thuộc Phòng Kỹ thuật; Bình ở Phòng Kinh doanh.
		engineering = newUnit(tenant, "Phòng Kỹ thuật", null);
		teamA = newUnit(tenant, "Tổ A", engineering);
		sales = newUnit(tenant, "Phòng Kinh doanh", null);
		assign(an, teamA);
		assign(binh, sales);
		anToken = login(an);
		binhToken = login(binh);
		hrToken = login(hr);
		outsiderToken = login(outsider);
		noPermissionToken = login(noPermission);
	}

	@Test
	@SuppressWarnings("unchecked")
	void authorPostsWithTagsAndMentionsAndColleaguesReactAndComment() {
		var created = send(POST, anToken, base() + "/posts", Map.of(
				"content", "  Chào cả nhà, cảm ơn @[" + binh + "] đã hỗ trợ!  ", "tags", List.of("Ra mắt", "ra mat", "An toàn")));
		assertThat(created.getStatusCode()).as("%s", created.getBody()).isEqualTo(HttpStatus.CREATED);
		UUID post = UUID.fromString((String) created.getBody().get("id"));
		assertThat(created.getBody()).containsEntry("content", "Chào cả nhà, cảm ơn @[" + binh + "] đã hỗ trợ!")
				.containsEntry("visibility", "COMPANY").containsEntry("status", "PUBLISHED").containsEntry("commentCount", 0)
				.containsEntry("pinned", false).containsEntry("edited", false);
		assertThat((Map<String, Object>) created.getBody().get("author")).containsEntry("id", an.toString())
				.containsEntry("fullName", "Nguyễn Văn An").doesNotContainKeys("phone", "email");
		// "Ra mắt" và "ra mat" cùng slug nên chỉ là một tag.
		assertThat((List<Map<String, Object>>) created.getBody().get("tags")).extracting(t -> t.get("slug"))
				.containsExactlyInAnyOrder("ra-mat", "an-toan");
		assertThat((List<Map<String, Object>>) created.getBody().get("mentions")).extracting(m -> m.get("fullName"))
				.containsExactly("Trần Thị Bình");
		assertThat(jdbc.queryForObject("SELECT mentioned_user_id FROM post_mentions WHERE post_id = ?", UUID.class, post)).isEqualTo(binh);

		// Chỉ tác giả sửa được, kể cả HR cũng không sửa lời người khác; sửa thì thay tag/mention theo nội dung mới.
		var edited = send(PUT, anToken, base() + "/posts/" + post, Map.of("content", "Bản đã sửa", "tags", List.of("An toàn")));
		assertThat(edited.getStatusCode()).isEqualTo(HttpStatus.OK);
		assertThat(edited.getBody()).containsEntry("content", "Bản đã sửa").containsEntry("edited", true);
		assertThat((List<?>) edited.getBody().get("mentions")).isEmpty();
		assertThat(jdbc.queryForObject("SELECT count(*) FROM post_tags WHERE post_id = ?", Integer.class, post)).isEqualTo(1);
		assertThat(send(PUT, binhToken, base() + "/posts/" + post, Map.of("content", "x")).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
		assertThat(send(PUT, hrToken, base() + "/posts/" + post, Map.of("content", "x")).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);

		// Cảm xúc: gửi lặp không nhân đôi, đổi loại thì không đổi tổng; bỏ cảm xúc lặp lại cũng không lỗi.
		for (int i = 0; i < 2; i++) {
			assertThat(send(PUT, binhToken, base() + "/posts/" + post + "/reactions", Map.of("type", "LIKE")).getStatusCode()).isEqualTo(HttpStatus.OK);
		}
		var changed = send(PUT, binhToken, base() + "/posts/" + post + "/reactions", Map.of("type", "LOVE"));
		assertThat(changed.getBody()).containsEntry("total", 1).containsEntry("myReaction", "LOVE");
		var hrReacted = send(PUT, hrToken, base() + "/posts/" + post + "/reactions", Map.of("type", "LIKE"));
		assertThat(hrReacted.getBody()).containsEntry("total", 2).containsEntry("byType", Map.of("LIKE", 1, "LOVE", 1));
		assertThat(jdbc.queryForObject("SELECT reaction_count FROM posts WHERE id = ?", Integer.class, post)).isEqualTo(2);
		assertThat(send(DELETE, hrToken, base() + "/posts/" + post + "/reactions", null).getBody()).containsEntry("total", 1);
		assertThat(send(DELETE, hrToken, base() + "/posts/" + post + "/reactions", null).getStatusCode()).isEqualTo(HttpStatus.OK);
		assertThat(jdbc.queryForObject("SELECT reaction_count FROM posts WHERE id = ?", Integer.class, post)).isEqualTo(1);
		var reactors = send(GET, anToken, base() + "/posts/" + post + "/reactions?type=LOVE", null);
		assertThat((List<Map<String, Object>>) reactors.getBody().get("items")).extracting(r -> ((Map<String, Object>) r.get("user")).get("id"))
				.containsExactly(binh.toString());

		var comment = send(POST, binhToken, base() + "/posts/" + post + "/comments", Map.of("content", "Chúc mừng team!"));
		assertThat(comment.getStatusCode()).as("%s", comment.getBody()).isEqualTo(HttpStatus.CREATED);
		assertThat(comment.getBody()).containsEntry("targetType", "POST").containsEntry("targetId", post.toString());
		send(POST, anToken, base() + "/posts/" + post + "/comments", Map.of("content", "Cảm ơn Bình"));
		send(POST, hrToken, base() + "/posts/" + post + "/comments", Map.of("content", "Tuyệt vời"));

		// Bình luận đọc từ cũ đến mới, phân trang bằng after.
		var firstPage = send(GET, anToken, base() + "/posts/" + post + "/comments?limit=2", null);
		assertThat((List<Map<String, Object>>) firstPage.getBody().get("items")).extracting(c -> c.get("content"))
				.containsExactly("Chúc mừng team!", "Cảm ơn Bình");
		var secondPage = send(GET, anToken, base() + "/posts/" + post + "/comments?limit=2&after=" + firstPage.getBody().get("nextAfter"), null);
		assertThat((List<Map<String, Object>>) secondPage.getBody().get("items")).extracting(c -> c.get("content")).containsExactly("Tuyệt vời");
		assertThat(secondPage.getBody().get("nextAfter")).isNull();

		// Chỉ người viết sửa bình luận; người khác (không kiểm duyệt) không xoá được, người viết thì được.
		String binhComment = (String) comment.getBody().get("id");
		var commentEdited = send(PUT, binhToken, base() + "/posts/" + post + "/comments/" + binhComment, Map.of("content", "Chúc mừng cả team!"));
		assertThat(commentEdited.getBody()).containsEntry("content", "Chúc mừng cả team!");
		assertThat(commentEdited.getBody().get("editedAt")).isNotNull();
		assertThat(send(PUT, anToken, base() + "/posts/" + post + "/comments/" + binhComment, Map.of("content", "x")).getStatusCode())
				.isEqualTo(HttpStatus.FORBIDDEN);
		assertThat(send(DELETE, anToken, base() + "/posts/" + post + "/comments/" + binhComment, null).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
		assertThat(send(DELETE, binhToken, base() + "/posts/" + post + "/comments/" + binhComment, null).getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT);
		assertThat(jdbc.queryForObject("SELECT deleted_by FROM content_comments WHERE id = ?", UUID.class, UUID.fromString(binhComment))).isEqualTo(binh);

		var seenByBinh = send(GET, binhToken, base() + "/posts/" + post, null);
		assertThat(seenByBinh.getBody()).containsEntry("commentCount", 2);
		assertThat((Map<String, Object>) seenByBinh.getBody().get("reactions")).containsEntry("total", 1).containsEntry("myReaction", "LOVE");
		var seenByAn = send(GET, anToken, base() + "/posts/" + post, null);
		assertThat((Map<String, Object>) seenByAn.getBody().get("reactions")).containsEntry("myReaction", null);

		// Lọc bảng tin theo tag (nhận cả tên có dấu) và trang cá nhân theo tác giả.
		UUID other = createPost(binhToken, "Bài không tag");
		var byTag = send(GET, binhToken, base() + "/posts?tag=An toàn", null);
		assertThat((List<Map<String, Object>>) byTag.getBody().get("items")).extracting(p -> p.get("id")).containsExactly(post.toString());
		var byAuthor = send(GET, anToken, base() + "/posts?authorId=" + binh, null);
		assertThat((List<Map<String, Object>>) byAuthor.getBody().get("items")).extracting(p -> p.get("id")).containsExactly(other.toString());
		var tagSuggestions = rest.exchange(base() + "/tags?q=an", GET, auth(anToken, null), List.class);
		assertThat((List<Map<String, Object>>) tagSuggestions.getBody()).extracting(t -> t.get("name")).containsExactly("An toàn");

		assertThat(jdbc.queryForList("SELECT action FROM audit_entries WHERE aggregate_id = ? ORDER BY occurred_at", String.class, post))
				.containsExactly("CREATED", "UPDATED");
		assertThat(jdbc.queryForList("SELECT action FROM audit_entries WHERE aggregate_id = ?", String.class, UUID.fromString(binhComment)))
				.containsExactly("DELETED");
	}

	@Test
	@SuppressWarnings("unchecked")
	void feedPagesNewestFirstAndModeratorPinsHidesAndRemoves() {
		UUID first = createPost(anToken, "Bài 1"), second = createPost(binhToken, "Bài 2"), third = createPost(anToken, "Bài 3");

		var page = send(GET, binhToken, base() + "/posts?limit=2", null);
		assertThat(page.getStatusCode()).isEqualTo(HttpStatus.OK);
		assertThat((List<Map<String, Object>>) page.getBody().get("items")).extracting(p -> p.get("id"))
				.containsExactly(third.toString(), second.toString());
		var next = send(GET, binhToken, base() + "/posts?limit=2&before=" + page.getBody().get("nextBefore"), null);
		assertThat((List<Map<String, Object>>) next.getBody().get("items")).extracting(p -> p.get("id")).containsExactly(first.toString());
		assertThat(next.getBody().get("nextBefore")).isNull();

		// Bảng tin công ty khác không lẫn vào.
		var otherFeed = send(GET, outsiderToken, "/api/posts/tenants/" + otherTenant + "/posts", null);
		assertThat((List<?>) otherFeed.getBody().get("items")).isEmpty();

		// Ghim: chỉ người kiểm duyệt; ghim lặp lại không đổi thời điểm.
		assertThat(send(PUT, anToken, base() + "/posts/" + first + "/pin", null).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
		var pinned = send(PUT, hrToken, base() + "/posts/" + first + "/pin", null);
		assertThat(pinned.getStatusCode()).isEqualTo(HttpStatus.OK);
		assertThat(pinned.getBody()).containsEntry("pinned", true);
		var pinnedAgain = send(PUT, hrToken, base() + "/posts/" + first + "/pin", null);
		assertThat(pinnedAgain.getBody().get("pinnedAt")).isEqualTo(pinned.getBody().get("pinnedAt"));
		var pinnedList = rest.exchange(base() + "/posts/pinned", GET, auth(anToken, null), List.class);
		assertThat((List<Map<String, Object>>) pinnedList.getBody()).extracting(p -> p.get("id")).containsExactly(first.toString());
		assertThat(jdbc.queryForObject("SELECT pinned_by FROM posts WHERE id = ?", UUID.class, first)).isEqualTo(hr);

		// Giới hạn số bài ghim.
		for (int i = 0; i < 4; i++) {
			UUID extra = createPost(anToken, "Thông báo " + i);
			assertThat(send(PUT, hrToken, base() + "/posts/" + extra + "/pin", null).getStatusCode()).isEqualTo(HttpStatus.OK);
		}
		assertThat(send(PUT, hrToken, base() + "/posts/" + second + "/pin", null).getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
		var unpinned = send(DELETE, hrToken, base() + "/posts/" + first + "/pin", null);
		assertThat(unpinned.getBody()).containsEntry("pinned", false);

		// Ẩn (ADR-004): cần lý do; bài ẩn mất khỏi bảng tin của người khác, chỉ tác giả và người kiểm duyệt còn mở được.
		assertThat(send(PUT, hrToken, base() + "/posts/" + second + "/hide", Map.of("reason", " ")).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
		assertThat(send(PUT, anToken, base() + "/posts/" + second + "/hide", Map.of("reason", "Spam")).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
		var hidden = send(PUT, hrToken, base() + "/posts/" + second + "/hide", Map.of("reason", "Nội dung quảng cáo"));
		assertThat(hidden.getBody()).containsEntry("status", "HIDDEN").containsEntry("hiddenReason", "Nội dung quảng cáo");
		assertThat(send(GET, anToken, base() + "/posts/" + second, null).getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
		assertThat(send(GET, binhToken, base() + "/posts/" + second, null).getBody()).containsEntry("status", "HIDDEN");
		assertThat((List<Map<String, Object>>) send(GET, anToken, base() + "/posts?limit=50", null).getBody().get("items"))
				.extracting(p -> p.get("id")).doesNotContain(second.toString());
		assertThat(send(POST, binhToken, base() + "/posts/" + second + "/comments", Map.of("content", "?")).getStatusCode())
				.isEqualTo(HttpStatus.CONFLICT);
		assertThat(send(PUT, hrToken, base() + "/posts/" + second + "/pin", null).getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
		var unhidden = send(DELETE, hrToken, base() + "/posts/" + second + "/hide", null);
		assertThat(unhidden.getBody()).containsEntry("status", "PUBLISHED").containsEntry("hiddenReason", null);
		assertThat(jdbc.queryForMap("SELECT status, hidden_at FROM posts WHERE id = ?", second))
				.containsEntry("status", "PUBLISHED").containsEntry("hidden_at", null);

		// Người khác không gỡ được bài; người kiểm duyệt gỡ được, bài gỡ biến mất khỏi bảng tin và trả 404.
		assertThat(send(DELETE, binhToken, base() + "/posts/" + third, null).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
		assertThat(send(DELETE, hrToken, base() + "/posts/" + third, null).getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT);
		assertThat(jdbc.queryForMap("SELECT deleted_by, pinned_at FROM posts WHERE id = ?", third))
				.containsEntry("deleted_by", hr).containsEntry("pinned_at", null);
		assertThat(send(GET, anToken, base() + "/posts/" + third, null).getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
		// Tác giả tự gỡ bài của mình.
		assertThat(send(DELETE, binhToken, base() + "/posts/" + second, null).getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT);
		assertThat(jdbc.queryForList("SELECT action FROM audit_entries WHERE aggregate_id = ? ORDER BY occurred_at", String.class, first))
				.containsExactly("CREATED", "PINNED", "UNPINNED");
		assertThat(jdbc.queryForList("SELECT action FROM audit_entries WHERE aggregate_id = ? ORDER BY occurred_at", String.class, second))
				.containsExactly("CREATED", "HIDDEN", "UNHIDDEN", "DELETED");
	}

	@Test
	@SuppressWarnings("unchecked")
	void groupPostsReachUnitMembersAndPrivatePostsOnlyAuthorAndModerator() {
		// Bài của Phòng Kỹ thuật hiện cho An (ở Tổ A, đơn vị con), không hiện cho Bình (Phòng Kinh doanh).
		var groupPost = send(POST, anToken, base() + "/posts", Map.of("content", "Họp phòng kỹ thuật 9h", "visibility", "GROUP",
				"groupId", engineering.toString()));
		assertThat(groupPost.getStatusCode()).as("%s", groupPost.getBody()).isEqualTo(HttpStatus.CREATED);
		UUID group = UUID.fromString((String) groupPost.getBody().get("id"));
		assertThat(jdbc.queryForMap("SELECT visibility, group_id FROM posts WHERE id = ?", group))
				.containsEntry("visibility", "GROUP").containsEntry("group_id", engineering);
		UUID privatePost = UUID.fromString((String) send(POST, anToken, base() + "/posts",
				Map.of("content", "Ghi chú riêng", "visibility", "PRIVATE")).getBody().get("id"));
		UUID companyPost = createPost(binhToken, "Bài toàn công ty");

		assertThat((List<Map<String, Object>>) send(GET, binhToken, base() + "/posts", null).getBody().get("items"))
				.extracting(p -> p.get("id")).containsExactly(companyPost.toString());
		assertThat(send(GET, binhToken, base() + "/posts/" + group, null).getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
		assertThat(send(GET, binhToken, base() + "/posts/" + privatePost, null).getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
		assertThat(send(PUT, binhToken, base() + "/posts/" + group + "/reactions", Map.of("type", "LIKE")).getStatusCode())
				.isEqualTo(HttpStatus.NOT_FOUND);
		assertThat((List<Map<String, Object>>) send(GET, anToken, base() + "/posts", null).getBody().get("items"))
				.extracting(p -> p.get("id")).containsExactly(companyPost.toString(), privatePost.toString(), group.toString());
		assertThat((List<Map<String, Object>>) send(GET, anToken, base() + "/posts?groupId=" + engineering, null).getBody().get("items"))
				.extracting(p -> p.get("id")).containsExactly(group.toString());
		// Người kiểm duyệt thấy bài nhóm trên bảng tin và mở được bài riêng tư (ADR-002), nhưng bài riêng tư không trộn vào bảng tin.
		assertThat((List<Map<String, Object>>) send(GET, hrToken, base() + "/posts", null).getBody().get("items"))
				.extracting(p -> p.get("id")).containsExactly(companyPost.toString(), group.toString());
		assertThat(send(GET, hrToken, base() + "/posts/" + privatePost, null).getStatusCode()).isEqualTo(HttpStatus.OK);

		// Không đăng được vào nhóm mình không ở; groupId phải là đơn vị của công ty và đi kèm GROUP.
		assertThat(send(POST, binhToken, base() + "/posts", Map.of("content", "x", "visibility", "GROUP", "groupId", teamA.toString()))
				.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
		assertThat(send(POST, anToken, base() + "/posts", Map.of("content", "x", "visibility", "GROUP")).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
		assertThat(send(POST, anToken, base() + "/posts", Map.of("content", "x", "groupId", teamA.toString())).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
		UUID foreignUnit = newUnit(otherTenant, "Đơn vị công ty khác", null);
		assertThat(send(POST, hrToken, base() + "/posts", Map.of("content", "x", "visibility", "GROUP", "groupId", foreignUnit.toString()))
				.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
	}

	@Test
	void mediaIsStoredPrivatelyAndReadableOnlyByPeopleWhoSeeThePost() {
		UUID post = createPost(anToken, "Ảnh team building");
		var image = upload(anToken, base() + "/posts/" + post + "/media", "Ảnh team.png", PNG);
		assertThat(image.getStatusCode()).as("%s", image.getBody()).isEqualTo(HttpStatus.CREATED);
		assertThat(image.getBody()).containsEntry("fileName", "Ảnh team.png").containsEntry("contentType", "image/png")
				.containsEntry("kind", "IMAGE").containsEntry("sortOrder", 1).doesNotContainKey("fileId");
		UUID imageId = UUID.fromString((String) image.getBody().get("id"));
		assertThat(jdbc.queryForMap("SELECT f.access_type, f.owner_module, f.owner_record_id FROM post_media m "
				+ "JOIN stored_files f ON f.id = m.file_id WHERE m.id = ?", imageId))
				.containsEntry("access_type", "PRIVATE_SIGNED").containsEntry("owner_module", "POST").containsEntry("owner_record_id", post);
		var pdf = upload(anToken, base() + "/posts/" + post + "/media", "bao-cao.pdf", "%PDF-1.4".getBytes());
		assertThat(pdf.getBody()).containsEntry("kind", "FILE").containsEntry("contentType", "application/pdf").containsEntry("sortOrder", 2);

		// Đồng nghiệp cùng công ty lấy link có chữ ký và tải đúng nội dung.
		var link = send(GET, binhToken, base() + "/posts/" + post + "/media/" + imageId + "/url", null);
		assertThat(link.getStatusCode()).isEqualTo(HttpStatus.OK);
		URI signed = URI.create((String) link.getBody().get("url"));
		var bytes = rest.getForEntity(signed.getRawPath() + "?" + signed.getRawQuery(), byte[].class);
		assertThat(bytes.getStatusCode()).isEqualTo(HttpStatus.OK);
		assertThat(bytes.getBody()).isEqualTo(PNG);
		assertThat((List<?>) send(GET, binhToken, base() + "/posts/" + post, null).getBody().get("media")).hasSize(2);

		// Người công ty khác, người không phải tác giả, tệp giả/loại không cho phép.
		assertThat(send(GET, outsiderToken, base() + "/posts/" + post + "/media/" + imageId + "/url", null).getStatusCode())
				.isEqualTo(HttpStatus.FORBIDDEN);
		assertThat(upload(binhToken, base() + "/posts/" + post + "/media", "x.png", PNG).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
		assertThat(upload(anToken, base() + "/posts/" + post + "/media", "fake.png", "not an image".getBytes()).getStatusCode())
				.isEqualTo(HttpStatus.BAD_REQUEST);
		assertThat(upload(anToken, base() + "/posts/" + post + "/media", "trang.html", "<script>".getBytes()).getStatusCode())
				.isEqualTo(HttpStatus.BAD_REQUEST);
		assertThat(upload(null, base() + "/posts/" + post + "/media", "a.png", PNG).getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);

		// Tối đa 10 tệp/bài.
		for (int i = 3; i <= 10; i++) {
			assertThat(upload(anToken, base() + "/posts/" + post + "/media", "anh-" + i + ".png", PNG).getStatusCode()).isEqualTo(HttpStatus.CREATED);
		}
		assertThat(upload(anToken, base() + "/posts/" + post + "/media", "anh-11.png", PNG).getStatusCode()).isEqualTo(HttpStatus.CONFLICT);

		// Gỡ tệp: không còn cấp link.
		assertThat(send(DELETE, binhToken, base() + "/posts/" + post + "/media/" + imageId, null).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
		assertThat(send(DELETE, anToken, base() + "/posts/" + post + "/media/" + imageId, null).getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT);
		assertThat(send(GET, binhToken, base() + "/posts/" + post + "/media/" + imageId + "/url", null).getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
	}

	@Test
	void rejectsMissingTokenBadInputForeignCompanyAndMissingPermission() {
		UUID post = createPost(anToken, "Bài gốc");
		// 401
		assertThat(rest.postForEntity(base() + "/posts", Map.of("content", "x"), Map.class).getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
		assertThat(rest.getForEntity(base() + "/posts", Map.class).getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
		// 400
		assertThat(send(POST, anToken, base() + "/posts", Map.of("content", "   ")).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
		assertThat(send(POST, anToken, base() + "/posts", Map.of("content", "x".repeat(5001))).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
		assertThat(send(POST, anToken, base() + "/posts", Map.of("content", "x", "visibility", "SECRET")).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
		assertThat(send(POST, anToken, base() + "/posts", Map.of("content", "x", "tags", List.of("!!!"))).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
		var manyTags = new HashMap<String, Object>(Map.of("content", "x"));
		manyTags.put("tags", java.util.stream.IntStream.range(0, 11).mapToObj(i -> "tag" + i).toList());
		assertThat(send(POST, anToken, base() + "/posts", manyTags).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
		// Nhắc người công ty khác hoặc người không tồn tại.
		UUID outsiderUser = jdbc.queryForObject("SELECT u.id FROM users u JOIN employees e ON e.id = u.employee_id WHERE e.tenant_id = ?",
				UUID.class, otherTenant);
		assertThat(send(POST, anToken, base() + "/posts", Map.of("content", "Chào @[" + outsiderUser + "]")).getStatusCode())
				.isEqualTo(HttpStatus.BAD_REQUEST);
		assertThat(send(POST, anToken, base() + "/posts/" + post + "/comments", Map.of("content", "x".repeat(2001))).getStatusCode())
				.isEqualTo(HttpStatus.BAD_REQUEST);
		assertThat(send(PUT, anToken, base() + "/posts/" + post + "/reactions", Map.of("type", "BORED")).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
		assertThat(send(GET, anToken, base() + "/posts?before=" + UUID.randomUUID(), null).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
		assertThat(send(GET, anToken, base() + "/posts/" + post + "/comments?after=" + UUID.randomUUID(), null).getStatusCode())
				.isEqualTo(HttpStatus.BAD_REQUEST);
		// 403: thiếu permission, hoặc là thành viên công ty khác.
		assertThat(send(GET, noPermissionToken, base() + "/posts", null).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
		assertThat(send(GET, outsiderToken, base() + "/posts", null).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
		assertThat(send(POST, outsiderToken, base() + "/posts", Map.of("content", "x")).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
		assertThat(send(PUT, outsiderToken, base() + "/posts/" + post + "/reactions", Map.of("type", "LIKE")).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
		assertThat(send(PUT, noPermissionToken, base() + "/posts/" + post + "/reactions", Map.of("type", "LIKE")).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
		// 404: bài không tồn tại, hoặc bài của công ty khác truy cập qua tenant của mình.
		assertThat(send(GET, anToken, base() + "/posts/" + UUID.randomUUID(), null).getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
		assertThat(send(GET, outsiderToken, "/api/posts/tenants/" + otherTenant + "/posts/" + post, null).getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
		assertThat(send(PUT, binhToken, base() + "/posts/" + UUID.randomUUID() + "/reactions", Map.of("type", "LIKE")).getStatusCode())
				.isEqualTo(HttpStatus.NOT_FOUND);
		assertThat(send(DELETE, anToken, base() + "/posts/" + post + "/comments/" + UUID.randomUUID(), null).getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
		assertThat(jdbc.queryForObject("SELECT count(*) FROM posts WHERE tenant_id = ?", Integer.class, tenant)).isEqualTo(1);
	}

	private UUID createPost(String token, String content) {
		var response = send(POST, token, base() + "/posts", Map.of("content", content));
		assertThat(response.getStatusCode()).as("%s", response.getBody()).isEqualTo(HttpStatus.CREATED);
		return UUID.fromString((String) response.getBody().get("id"));
	}

	private String base() {
		return "/api/posts/tenants/" + tenant;
	}
}
