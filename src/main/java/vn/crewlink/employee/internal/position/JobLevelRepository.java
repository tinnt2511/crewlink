package vn.crewlink.employee.internal.position;

import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

interface JobLevelRepository extends JpaRepository<JobLevel, UUID> {

	Optional<JobLevel> findByCode(String code);

	boolean existsByCode(String code);
}
