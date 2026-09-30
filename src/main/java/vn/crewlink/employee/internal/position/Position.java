package vn.crewlink.employee.internal.position;

import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

import vn.crewlink.platform.BaseEntity;

/** Chức danh gắn với một phòng ban (org_unit) và cấp bậc, có định biên (headcount). */
@Entity
@Table(name = "positions")
public class Position extends BaseEntity {

	@Column(name = "org_unit_id", nullable = false)
	private UUID orgUnitId;

	@Column(name = "job_level_id", nullable = false)
	private UUID jobLevelId;

	@Column(nullable = false)
	private String title;

	@Column(nullable = false)
	private Integer headcount = 1;

	protected Position() {
	}

	public Position(UUID orgUnitId, UUID jobLevelId, String title, Integer headcount) {
		this.orgUnitId = orgUnitId;
		this.jobLevelId = jobLevelId;
		this.title = title;
		this.headcount = headcount;
	}

	public UUID getOrgUnitId() {
		return orgUnitId;
	}

	public UUID getJobLevelId() {
		return jobLevelId;
	}

	public String getTitle() {
		return title;
	}

	public Integer getHeadcount() {
		return headcount;
	}

	void update(UUID jobLevelId, String title, Integer headcount) {
		this.jobLevelId = jobLevelId; this.title = title; this.headcount = headcount;
	}
}
