package vn.crewlink.employee.internal.position;

import java.util.List;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

interface PositionRepository extends JpaRepository<Position, UUID> {

	List<Position> findByOrgUnitId(UUID orgUnitId);
}
