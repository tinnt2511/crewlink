package vn.crewlink.storage.internal.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.UUID;

import org.junit.jupiter.api.Test;

class StorageUrlsTest {

	private static final UUID ID = UUID.fromString("0a000302-a17d-19ef-81a1-7e5633c55492");

	@Test
	void blankBaseUrlGivesRelativePath() {
		for (String blank : new String[] { null, "", "  " }) {
			String url = StorageUrls.signed(StorageUrls.filesBase(blank), ID, 123L, "sig");
			assertThat(url).isEqualTo("/api/storage/files/signed/" + ID + "?expires=123&signature=sig");
			assertThat(url).doesNotContain("localhost");
		}
	}

	@Test
	void configuredBaseUrlIsPrependedWithoutTrailingSlash() {
		assertThat(StorageUrls.signed(StorageUrls.filesBase("https://crewlink.tisorr.online/"), ID, 1L, "s"))
				.startsWith("https://crewlink.tisorr.online/api/storage/files/signed/" + ID + "?");
	}
}
