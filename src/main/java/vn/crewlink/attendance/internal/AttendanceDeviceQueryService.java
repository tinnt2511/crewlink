package vn.crewlink.attendance.internal;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.crewlink.attendance.AttendanceDeviceQuery;
import vn.crewlink.attendance.PunchDeviceObserved;

@Service
class AttendanceDeviceQueryService implements AttendanceDeviceQuery {
	private final AttendancePunchRepository punches;
	AttendanceDeviceQueryService(AttendancePunchRepository punches) { this.punches = punches; }

	@Override
	@Transactional(readOnly = true)
	public List<PunchDeviceObserved> since(UUID tenantId, Instant since) {
		return punches.findWithDeviceSince(tenantId, since).stream().map(p -> new PunchDeviceObserved(p.getTenantId(), p.getId(), p.getEmployeeId(),
				p.getDeviceId(), p.getSource(), p.getWifiBssid(), p.getKioskId(), p.getOccurredAt())).toList();
	}
}
