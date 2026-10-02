package vn.crewlink.storage;

import static org.assertj.core.api.Assertions.assertThat;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.time.LocalDate;
import java.util.Map;
import java.util.UUID;

import javax.imageio.ImageIO;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.TestRestTemplate;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;

import vn.crewlink.support.AbstractIntegrationTest;

class StorageIntegrationTest extends AbstractIntegrationTest {

	@Autowired
	private TestRestTemplate rest;

	@Autowired
	private JdbcTemplate jdbc;

	@Autowired
	private PasswordEncoder passwordEncoder;

	private UUID tenantId;
	private String hrAccessToken;
	private String employeeAccessToken;

	private static final UUID HR_ROLE_ID = UUID.fromString("00000000-0000-0000-0001-000000000002");
	private static final UUID EMPLOYEE_ROLE_ID = UUID.fromString("00000000-0000-0000-0001-000000000004");

	@BeforeEach
	void setUp() {
		tenantId = UUID.randomUUID();
		jdbc.update("INSERT INTO tenants (id, code, name) VALUES (?, ?, ?)", tenantId, "TENANT-" + tenantId, "Công ty Test Storage");
		hrAccessToken = seedUserAndLogin(HR_ROLE_ID);
		employeeAccessToken = seedUserAndLogin(EMPLOYEE_ROLE_ID);
	}

	private String seedUserAndLogin(UUID roleId) {
		return seedUserAndLogin(roleId, null);
	}

	private String seedUserAndLogin(UUID roleId, UUID scopeId) {
		UUID userId = UUID.randomUUID();
		String phone = "09" + (10000000L + Math.abs(userId.getLeastSignificantBits() % 90000000L));
		String rawPassword = "StoragePass@" + userId;

		jdbc.update("INSERT INTO users (id, phone, password_hash, status) VALUES (?, ?, ?, 'ACTIVE')",
				userId, phone, passwordEncoder.encode(rawPassword));
		jdbc.update("""
				INSERT INTO role_assignments (id, user_id, role_id, scope_type, scope_id, valid_from)
				VALUES (?, ?, ?, 'COMPANY', ?, ?)
				""", UUID.randomUUID(), userId, roleId, scopeId, LocalDate.now().minusDays(1));

		Map<String, Object> loginReq = Map.of("phone", phone, "password", rawPassword);
		ResponseEntity<Map> resp = rest.postForEntity("/api/auth/login", loginReq, Map.class);
		assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.OK);
		return (String) resp.getBody().get("accessToken");
	}

	@Test
	void tenantScopedStorageWriterCannotUploadIntoAnotherTenant() {
		UUID other = UUID.randomUUID();
		jdbc.update("INSERT INTO tenants (id, code, name) VALUES (?, ?, ?)", other, "OTHER-" + other, "Công ty khác");
		String restricted = seedUserAndLogin(HR_ROLE_ID, other);
		ByteArrayResource file = new ByteArrayResource("%PDF-1.4 Test".getBytes()) {
			@Override public String getFilename() { return "test.pdf"; }
		};
		MultiValueMap<String, Object> body = new LinkedMultiValueMap<>();
		body.add("file", file); body.add("tenantId", tenantId.toString());
		body.add("category", "DOCUMENT"); body.add("accessType", "PRIVATE_SIGNED");
		HttpHeaders headers = new HttpHeaders(); headers.setContentType(MediaType.MULTIPART_FORM_DATA);
		headers.setBearerAuth(restricted);
		var response = rest.postForEntity("/api/storage/files/upload", new HttpEntity<>(body, headers), Map.class);
		assertThat(response.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
	}

	@Test
	void testUploadPublicImageGeneratesThumbnailAndAllowsPublicViewing() throws Exception {
		// Tạo 1 ảnh JPEG giả lập bằng BufferedImage
		BufferedImage img = new BufferedImage(300, 300, BufferedImage.TYPE_INT_RGB);
		Graphics2D g = img.createGraphics();
		g.setColor(Color.BLUE);
		g.fillRect(0, 0, 300, 300);
		g.dispose();

		ByteArrayOutputStream baos = new ByteArrayOutputStream();
		ImageIO.write(img, "jpg", baos);
		byte[] imgBytes = baos.toByteArray();

		ByteArrayResource fileResource = new ByteArrayResource(imgBytes) {
			@Override
			public String getFilename() {
				return "avatar_test.jpg";
			}
		};

		MultiValueMap<String, Object> body = new LinkedMultiValueMap<>();
		body.add("file", fileResource);
		body.add("tenantId", tenantId.toString());
		body.add("category", "AVATAR");
		body.add("accessType", "PUBLIC_READ");

		HttpHeaders headers = new HttpHeaders();
		headers.setContentType(MediaType.MULTIPART_FORM_DATA);
		headers.setBearerAuth(hrAccessToken);
		HttpEntity<MultiValueMap<String, Object>> requestEntity = new HttpEntity<>(body, headers);

		ResponseEntity<Map> uploadResp = rest.postForEntity("/api/storage/files/upload", requestEntity, Map.class);
		assertThat(uploadResp.getStatusCode()).isEqualTo(HttpStatus.CREATED);
		assertThat(uploadResp.getBody()).isNotNull();

		String fileIdStr = (String) uploadResp.getBody().get("id");
		assertThat(fileIdStr).isNotNull();
		String publicUrl = (String) uploadResp.getBody().get("url");
		String thumbnailUrl = (String) uploadResp.getBody().get("thumbnailUrl");
		assertThat(publicUrl).contains("/api/storage/files/public/" + fileIdStr);
		assertThat(thumbnailUrl).contains("/api/storage/files/public/" + fileIdStr + "/thumbnail");

		// Xem ảnh công khai mà không cần token
		ResponseEntity<byte[]> viewResp = rest.getForEntity("/api/storage/files/public/" + fileIdStr, byte[].class);
		assertThat(viewResp.getStatusCode()).isEqualTo(HttpStatus.OK);
		assertThat(viewResp.getBody()).isNotEmpty();

		// Xem thumbnail công khai mà không cần token
		ResponseEntity<byte[]> thumbResp = rest.getForEntity("/api/storage/files/public/" + fileIdStr + "/thumbnail", byte[].class);
		assertThat(thumbResp.getStatusCode()).isEqualTo(HttpStatus.OK);
		assertThat(thumbResp.getBody()).isNotEmpty();
	}

	@Test
	void testUploadPrivateFileRequiresSignedUrl() {
		// Tạo 1 file PDF giả lập
		byte[] pdfBytes = "%PDF-1.4 Mock Contract Content".getBytes();
		ByteArrayResource fileResource = new ByteArrayResource(pdfBytes) {
			@Override
			public String getFilename() {
				return "hop_dong_lao_dong.pdf";
			}
		};

		MultiValueMap<String, Object> body = new LinkedMultiValueMap<>();
		body.add("file", fileResource);
		body.add("tenantId", tenantId.toString());
		body.add("category", "CONTRACT");
		body.add("accessType", "PRIVATE_SIGNED");

		HttpHeaders headers = new HttpHeaders();
		headers.setContentType(MediaType.MULTIPART_FORM_DATA);
		headers.setBearerAuth(hrAccessToken);
		HttpEntity<MultiValueMap<String, Object>> requestEntity = new HttpEntity<>(body, headers);

		ResponseEntity<Map> uploadResp = rest.postForEntity("/api/storage/files/upload", requestEntity, Map.class);
		assertThat(uploadResp.getStatusCode()).isEqualTo(HttpStatus.CREATED);
		String fileIdStr = (String) uploadResp.getBody().get("id");
		assertThat(uploadResp.getBody().get("url")).isNull();
		HttpHeaders readHeaders = new HttpHeaders(); readHeaders.setBearerAuth(hrAccessToken);
		ResponseEntity<Map> signedLink = rest.exchange("/api/storage/files/" + fileIdStr + "/signed-url?ttlMinutes=15",
				HttpMethod.GET, new HttpEntity<>(readHeaders), Map.class);
		assertThat(signedLink.getStatusCode()).isEqualTo(HttpStatus.OK);
		String signedUrl = (String) signedLink.getBody().get("signedUrl");
		assertThat(signedUrl).contains("signature=");

		// 1. Thử xem qua public endpoint -> Bị chặn 403 Forbidden
		ResponseEntity<Map> publicResp = rest.getForEntity("/api/storage/files/public/" + fileIdStr, Map.class);
		assertThat(publicResp.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);

		// 2. Tải qua signed URL có chữ ký hợp lệ -> Thành công 200 OK
		String signedPath = signedUrl.substring(signedUrl.indexOf("/api/storage/files/signed"));
		ResponseEntity<byte[]> signedResp = rest.getForEntity(signedPath, byte[].class);
		assertThat(signedResp.getStatusCode()).isEqualTo(HttpStatus.OK);
		assertThat(signedResp.getBody()).isEqualTo(pdfBytes);

		// 3. Tải với chữ ký sai -> Bị chặn 403 Forbidden
		ResponseEntity<Map> invalidSigResp = rest.getForEntity("/api/storage/files/signed/" + fileIdStr + "?expires=9999999999&signature=fake_sig", Map.class);
		assertThat(invalidSigResp.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
	}

	@Test
	void testProtectedFileBlockedFromPublicEndpointAndAllowedForAuthenticatedUser() {
		byte[] content = "Internal Protected Document".getBytes();
		ByteArrayResource fileResource = new ByteArrayResource(content) {
			@Override
			public String getFilename() {
				return "internal_policy.pdf";
			}
		};

		MultiValueMap<String, Object> body = new LinkedMultiValueMap<>();
		body.add("file", fileResource);
		body.add("tenantId", tenantId.toString());
		body.add("category", "DOCUMENT");
		body.add("accessType", "PROTECTED");

		HttpHeaders headers = new HttpHeaders();
		headers.setContentType(MediaType.MULTIPART_FORM_DATA);
		headers.setBearerAuth(hrAccessToken);
		HttpEntity<MultiValueMap<String, Object>> requestEntity = new HttpEntity<>(body, headers);

		ResponseEntity<Map> uploadResp = rest.postForEntity("/api/storage/files/upload", requestEntity, Map.class);
		assertThat(uploadResp.getStatusCode()).isEqualTo(HttpStatus.CREATED);
		String fileIdStr = (String) uploadResp.getBody().get("id");

		// 1. Xem qua public endpoint không có auth -> Bị chặn 403 Forbidden
		ResponseEntity<Map> publicResp = rest.getForEntity("/api/storage/files/public/" + fileIdStr, Map.class);
		assertThat(publicResp.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);

		// 2. Xem qua protected endpoint với user có quyền STORAGE_READ -> 200 OK
		HttpHeaders authHeaders = new HttpHeaders();
		authHeaders.setBearerAuth(employeeAccessToken); // Employee has STORAGE_READ
		ResponseEntity<byte[]> protectedResp = rest.exchange(
				"/api/storage/files/" + fileIdStr,
				HttpMethod.GET,
				new HttpEntity<>(authHeaders),
				byte[].class
		);
		assertThat(protectedResp.getStatusCode()).isEqualTo(HttpStatus.OK);
		assertThat(protectedResp.getBody()).isEqualTo(content);
	}

	@Test
	void testPrivateImageThumbnailBlockedFromPublicEndpoint() throws Exception {
		BufferedImage img = new BufferedImage(100, 100, BufferedImage.TYPE_INT_RGB);
		ByteArrayOutputStream baos = new ByteArrayOutputStream();
		ImageIO.write(img, "jpg", baos);
		byte[] imgBytes = baos.toByteArray();

		ByteArrayResource fileResource = new ByteArrayResource(imgBytes) {
			@Override
			public String getFilename() {
				return "cccd_front.jpg";
			}
		};

		MultiValueMap<String, Object> body = new LinkedMultiValueMap<>();
		body.add("file", fileResource);
		body.add("tenantId", tenantId.toString());
		body.add("category", "MEDIA_IMAGE");
		body.add("accessType", "PRIVATE_SIGNED");

		HttpHeaders headers = new HttpHeaders();
		headers.setContentType(MediaType.MULTIPART_FORM_DATA);
		headers.setBearerAuth(hrAccessToken);
		HttpEntity<MultiValueMap<String, Object>> requestEntity = new HttpEntity<>(body, headers);

		ResponseEntity<Map> uploadResp = rest.postForEntity("/api/storage/files/upload", requestEntity, Map.class);
		assertThat(uploadResp.getStatusCode()).isEqualTo(HttpStatus.CREATED);
		String fileIdStr = (String) uploadResp.getBody().get("id");

		// Thử xem thumbnail qua public endpoint không kèm auth/signature -> Phải trả 403
		ResponseEntity<Map> thumbResp = rest.getForEntity("/api/storage/files/public/" + fileIdStr + "/thumbnail", Map.class);
		assertThat(thumbResp.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
	}

	@Test
	void testUserWithoutStorageWriteCannotUploadOrDelete() {
		byte[] content = "Unauthorized Upload Test".getBytes();
		ByteArrayResource fileResource = new ByteArrayResource(content) {
			@Override
			public String getFilename() {
				return "unauthorized.txt";
			}
		};

		MultiValueMap<String, Object> body = new LinkedMultiValueMap<>();
		body.add("file", fileResource);
		body.add("tenantId", tenantId.toString());

		HttpHeaders headers = new HttpHeaders();
		headers.setContentType(MediaType.MULTIPART_FORM_DATA);
		headers.setBearerAuth(employeeAccessToken); // Employee only has STORAGE_READ, NOT STORAGE_WRITE
		HttpEntity<MultiValueMap<String, Object>> requestEntity = new HttpEntity<>(body, headers);

		// 1. Thử Upload khi không có STORAGE_WRITE -> Bị chặn 403
		ResponseEntity<Map> uploadResp = rest.postForEntity("/api/storage/files/upload", requestEntity, Map.class);
		assertThat(uploadResp.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);

		// 2. Upload hợp lệ với HR account có STORAGE_WRITE
		headers.setBearerAuth(hrAccessToken);
		ResponseEntity<Map> hrUploadResp = rest.postForEntity("/api/storage/files/upload", new HttpEntity<>(body, headers), Map.class);
		assertThat(hrUploadResp.getStatusCode()).isEqualTo(HttpStatus.CREATED);
		String fileIdStr = (String) hrUploadResp.getBody().get("id");

		// 3. Thử Delete với Employee account (không có STORAGE_WRITE) -> Bị chặn 403
		HttpHeaders empHeaders = new HttpHeaders();
		empHeaders.setBearerAuth(employeeAccessToken);
		ResponseEntity<Map> deleteResp = rest.exchange(
				"/api/storage/files/" + fileIdStr,
				HttpMethod.DELETE,
				new HttpEntity<>(empHeaders),
				Map.class
		);
		assertThat(deleteResp.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);

		// 4. Delete với HR account (có STORAGE_WRITE) -> Thành công 204
		HttpHeaders hrHeaders = new HttpHeaders();
		hrHeaders.setBearerAuth(hrAccessToken);
		ResponseEntity<Void> hrDeleteResp = rest.exchange(
				"/api/storage/files/" + fileIdStr,
				HttpMethod.DELETE,
				new HttpEntity<>(hrHeaders),
				Void.class
		);
		assertThat(hrDeleteResp.getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT);
	}

	@Test
	void testDeleteStoredFile() {
		byte[] content = "File to be deleted".getBytes();
		ByteArrayResource fileResource = new ByteArrayResource(content) {
			@Override
			public String getFilename() {
				return "temp_doc.txt";
			}
		};

		MultiValueMap<String, Object> body = new LinkedMultiValueMap<>();
		body.add("file", fileResource);
		body.add("tenantId", tenantId.toString());

		HttpHeaders headers = new HttpHeaders();
		headers.setContentType(MediaType.MULTIPART_FORM_DATA);
		headers.setBearerAuth(hrAccessToken);
		HttpEntity<MultiValueMap<String, Object>> requestEntity = new HttpEntity<>(body, headers);

		ResponseEntity<Map> uploadResp = rest.postForEntity("/api/storage/files/upload", requestEntity, Map.class);
		String fileIdStr = (String) uploadResp.getBody().get("id");

		// Xóa file
		HttpHeaders authHeader = new HttpHeaders();
		authHeader.setBearerAuth(hrAccessToken);
		ResponseEntity<Void> deleteResp = rest.exchange("/api/storage/files/" + fileIdStr, HttpMethod.DELETE, new HttpEntity<>(authHeader), Void.class);
		assertThat(deleteResp.getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT);

		// Xác nhận không còn tồn tại
		ResponseEntity<Map> getResp = rest.getForEntity("/api/storage/files/public/" + fileIdStr, Map.class);
		assertThat(getResp.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
	}
}
