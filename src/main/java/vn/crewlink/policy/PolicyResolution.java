package vn.crewlink.policy;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Chính sách cụ thể nhất cho một nhân viên tại một ngày và nguồn gốc của nó. {@code candidates} là mọi lượt gán hiệu lực,
 * cụ thể nhất trước; phần tử đầu chính là lượt gán thắng. {@code depth} là số cấp đi lên từ đơn vị của nhân viên (0 = đơn vị của chính họ),
 * chỉ có nghĩa với cấp ORG_UNIT.
 */
public record PolicyResolution(UUID policyId, String type, String name, Map<String, Object> value, List<Candidate> candidates) {
	public record Candidate(UUID policyId, String policyName, String level, UUID targetId, int depth, UUID assignmentId,
			LocalDate effectiveFrom, LocalDate effectiveTo) {
		/** Hạng ưu tiên, nhỏ hơn = cụ thể hơn: EMPLOYEE 0, POSITION 1, ORG_UNIT 2 + độ sâu, TENANT sau cùng. */
		public int rank() {
			return switch (level) {
				case PolicyTargetTypes.EMPLOYEE -> 0;
				case PolicyTargetTypes.POSITION -> 1;
				case PolicyTargetTypes.ORG_UNIT -> 2 + depth;
				default -> 1000;
			};
		}
	}
	public Candidate winner() { return candidates.getFirst(); }
}
