package vn.crewlink.employee.internal.profile;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface EmployeeRepository extends JpaRepository<Employee, UUID> {

	List<Employee> findByTenantId(UUID tenantId);

	Optional<Employee> findByTenantIdAndCode(UUID tenantId, String code);

	boolean existsByTenantIdAndCode(UUID tenantId, String code);

	// CAST(:keyword AS string) bắt buộc phải có: khi keyword=null, driver Postgres
	// không suy được kiểu tham số bên trong LOWER(...) và mặc định về bytea, khiến
	// Postgres báo lỗi "function lower(bytea) does not exist" dù cột là text/varchar.
	@Query("""
			SELECT e FROM Employee e
			WHERE (:tenantId IS NULL OR e.tenantId = :tenantId)
			  AND (:keyword IS NULL OR LOWER(e.fullName) LIKE LOWER(CONCAT('%', CAST(:keyword AS string), '%'))
			       OR LOWER(e.code) LIKE LOWER(CONCAT('%', CAST(:keyword AS string), '%'))
			       OR LOWER(e.phone) LIKE LOWER(CONCAT('%', CAST(:keyword AS string), '%')))
			  AND (:status IS NULL OR e.status = :status)
			ORDER BY e.createdAt DESC
			""")
	List<Employee> searchEmployees(UUID tenantId, String keyword, String status);
}
