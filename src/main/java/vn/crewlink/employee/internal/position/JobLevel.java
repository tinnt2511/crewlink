package vn.crewlink.employee.internal.position;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

import vn.crewlink.platform.BaseEntity;

/** Cấp bậc (dùng để phân hạng {@link Position}). */
@Entity
@Table(name = "job_levels")
public class JobLevel extends BaseEntity {

	@Column(nullable = false, unique = true, length = 50)
	private String code;

	@Column(nullable = false)
	private String name;

	@Column(nullable = false)
	private Integer rank;

	protected JobLevel() {
	}

	public JobLevel(String code, String name, Integer rank) {
		this.code = code;
		this.name = name;
		this.rank = rank;
	}

	public String getCode() {
		return code;
	}

	public String getName() {
		return name;
	}

	public Integer getRank() {
		return rank;
	}

	void update(String name, Integer rank) { this.name = name; this.rank = rank; }
}
