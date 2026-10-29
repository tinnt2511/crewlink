package vn.crewlink.storage.internal.provider;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class LocalStorageProviderTest {

	@TempDir
	Path dir;

	@Test
	void missingObjectRaisesNotFound() {
		LocalStorageProvider provider = new LocalStorageProvider(dir.toString());
		assertThatThrownBy(() -> provider.read("tenants/x/missing.pdf")).isInstanceOf(StorageObjectNotFoundException.class);
	}
}
