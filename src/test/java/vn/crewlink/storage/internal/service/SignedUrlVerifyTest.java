package vn.crewlink.storage.internal.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import vn.crewlink.iam.DataScopeService;
import vn.crewlink.storage.internal.entity.StoredFile;
import vn.crewlink.storage.internal.entity.StoredFileRepository;
import vn.crewlink.storage.internal.processor.ImageCompressor;
import vn.crewlink.storage.internal.processor.MagicByteValidator;
import vn.crewlink.storage.internal.provider.StorageProvider;

class SignedUrlVerifyTest {

	private static DefaultStorageService service(String baseUrl) {
		DataScopeService scopes = mock(DataScopeService.class);
		StoredFileRepository repository = mock(StoredFileRepository.class);
		Mockito.when(repository.findById(Mockito.any())).thenReturn(java.util.Optional.of(mock(StoredFile.class)));
		return new DefaultStorageService(mock(StorageProvider.class), repository,
				mock(MagicByteValidator.class), mock(ImageCompressor.class), scopes, List.of(), "test-secret-0123456789abcdef", baseUrl);
	}

	@Test
	void signatureIsIndependentOfHostAndRejectsTampering() {
		UUID id = UUID.randomUUID();
		String relative = service("").generateSignedUrl(id, Duration.ofMinutes(5));
		String absolute = service("https://crewlink.tisorr.online").generateSignedUrl(id, Duration.ofMinutes(5));
		assertThat(relative).startsWith("/api/storage/files/signed/");
		assertThat(absolute).startsWith("https://crewlink.tisorr.online/api/storage/files/signed/");

		long expires = Long.parseLong(relative.replaceAll(".*expires=(\\d+).*", "$1"));
		String sig = relative.replaceAll(".*signature=", "");
		DefaultStorageService svc = service("");
		assertThat(svc.verifySignedUrl(id, expires, sig)).isTrue();
		assertThat(svc.verifySignedUrl(id, expires, "bad")).isFalse();
		assertThat(svc.verifySignedUrl(UUID.randomUUID(), expires, sig)).isFalse();
		long past = Instant.now().getEpochSecond() - 10;
		assertThat(svc.verifySignedUrl(id, past, sig)).isFalse();
	}
}
