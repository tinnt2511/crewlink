package vn.crewlink.document.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.LocalDate;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import vn.crewlink.platform.BusinessConflictException;

class CompanyDocumentTest {
	private final LocalDate today = LocalDate.of(2026, 10, 23);

	private CompanyDocument doc(LocalDate from, LocalDate to) {
		return new CompanyDocument(UUID.randomUUID(), UUID.randomUUID(), "Giấy phép", "LICENSE", null, from, to, null, false);
	}

	@Test
	void activatesDraftWithFileAndStartDate() {
		var d = doc(today, today.plusDays(30));
		d.activate(true, today);
		assertThat(d.getStatus()).isEqualTo(CompanyDocument.ACTIVE);
	}

	@Test
	void refusesActivationWithoutFileStartDateOrWhenExpired() {
		assertThatThrownBy(() -> doc(today, null).activate(false, today)).isInstanceOf(BusinessConflictException.class);
		assertThatThrownBy(() -> doc(null, null).activate(true, today)).isInstanceOf(BusinessConflictException.class);
		assertThatThrownBy(() -> doc(today.minusDays(40), today.minusDays(1)).activate(true, today)).isInstanceOf(BusinessConflictException.class);
	}

	@Test
	void rejectsEndBeforeStart() {
		assertThatThrownBy(() -> doc(today, today.minusDays(1))).isInstanceOf(IllegalArgumentException.class);
	}

	@Test
	void onlyActiveDocumentCanBeSuperseded() {
		var d = doc(today, null);
		assertThatThrownBy(d::superseded).isInstanceOf(BusinessConflictException.class);
		d.activate(true, today);
		d.superseded();
		assertThat(d.getStatus()).isEqualTo(CompanyDocument.SUPERSEDED);
		assertThatThrownBy(d::addFileAllowed).isInstanceOf(BusinessConflictException.class);
	}

	@Test
	void reminderBucketPicksSmallestCoveringThreshold() {
		assertThat(DocumentService.reminderBucket(0)).isEqualTo(7);
		assertThat(DocumentService.reminderBucket(7)).isEqualTo(7);
		assertThat(DocumentService.reminderBucket(8)).isEqualTo(30);
		assertThat(DocumentService.reminderBucket(45)).isEqualTo(60);
	}
}
