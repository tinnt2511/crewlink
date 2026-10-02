package vn.crewlink.attendance.internal;

import org.mapstruct.Mapper;

@Mapper(componentModel = "spring")
interface AttendanceMapper {
	ShiftView toView(ShiftPattern entity);
	ScheduleView toView(ShiftSchedule entity);
	PunchView toView(AttendancePunch entity);
	ExplanationView toView(AttendanceExplanation entity);
	MonthClosureView toView(AttendanceMonthClosure entity);
	MonthLineView toView(AttendanceMonthLine entity);
}
