package vn.crewlink.document.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import vn.crewlink.audit.AuditTrail;
import vn.crewlink.iam.DataScopeService;
import vn.crewlink.iam.UserDirectory;
import vn.crewlink.platform.BusinessConflictException;
import vn.crewlink.platform.NotificationService;
import vn.crewlink.platform.SettingService;
import vn.crewlink.storage.StorageService;

class DocumentServiceTest {
	private final UUID tenant = UUID.randomUUID(), group = UUID.randomUUID();
	private final DocumentGroupRepository groups = mock(DocumentGroupRepository.class);
	private final CompanyDocumentRepository documents = mock(CompanyDocumentRepository.class);
	private final CompanyDocumentFileRepository files = mock(CompanyDocumentFileRepository.class);
	private final StorageService storage = mock(StorageService.class);
	private final DocumentService service = new DocumentService(groups, documents, files, mock(DataScopeService.class), storage,
			mock(DocumentRecordPolicy.class), mock(AuditTrail.class), mock(JdbcTemplate.class), mock(SettingService.class),
			mock(NotificationService.class), mock(UserDirectory.class));

	@Test
	void seedingDefaultsCreatesOnlyMissingGroups() {
		when(groups.existsByTenantIdAndCode(any(), any())).thenReturn(true);
		when(groups.existsByTenantIdAndCode(tenant, "HR")).thenReturn(false);
		when(groups.save(any())).thenAnswer(i -> i.getArgument(0));
		when(groups.findByTenantIdOrderBySortOrderAscCodeAsc(tenant)).thenReturn(List.of());
		service.seedDefaultGroups(tenant);
		verify(groups, org.mockito.Mockito.times(1)).save(any());
		assertThat(DocumentService.DEFAULT_GROUPS).hasSize(12);
	}

	@Test
	void activatingNewVersionSupersedesOldActiveDocument() {
		var old = new CompanyDocument(tenant, group, "Điều lệ 2025", null, null, LocalDate.now().minusYears(1), null, null, false);
		old.activate(true, LocalDate.now());
		var next = new CompanyDocument(tenant, group, "Điều lệ 2026", null, null, LocalDate.now(), null, UUID.randomUUID(), false);
		when(documents.findByIdAndTenantId(any(), any())).thenReturn(Optional.of(next)).thenReturn(Optional.of(old));
		when(files.findByDocumentIdOrderByVersionNoDesc(any())).thenReturn(List.of(new CompanyDocumentFile(UUID.randomUUID(), UUID.randomUUID(), 1, "a.pdf", null)));
		when(files.findByDocumentIdInOrderByVersionNoDesc(any())).thenReturn(List.of());
		service.activate(tenant, UUID.randomUUID());
		assertThat(next.getStatus()).isEqualTo(CompanyDocument.ACTIVE);
		assertThat(old.getStatus()).isEqualTo(CompanyDocument.SUPERSEDED);
	}

	@Test
	void duplicateGroupCodeIsRejected() {
		when(groups.existsByTenantIdAndCode(tenant, "HR")).thenReturn(true);
		assertThatThrownBy(() -> service.createGroup(tenant, new GroupRequest("HR", "Nhân sự", null, null))).isInstanceOf(BusinessConflictException.class);
	}
}
