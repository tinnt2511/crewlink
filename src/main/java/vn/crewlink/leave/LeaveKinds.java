package vn.crewlink.leave;

import java.util.Set;

/** Loại đơn nghỉ/đơn từ; khai báo một lần để module khác không viết chuỗi trực tiếp. */
public final class LeaveKinds {
	public static final String ANNUAL = "ANNUAL";
	public static final String UNPAID = "UNPAID";
	public static final String STATUTORY = "STATUTORY";
	public static final String BUSINESS_TRIP = "BUSINESS_TRIP";
	/** Các loại làm nhân viên vắng mặt cả ngày (OVERTIME/LATE/EARLY chỉ là điều chỉnh giờ, không phải nghỉ). */
	public static final Set<String> ABSENCE = Set.of(ANNUAL, UNPAID, STATUTORY, BUSINESS_TRIP);
	private LeaveKinds() {}
}
