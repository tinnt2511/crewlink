package vn.crewlink.notification.internal;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import vn.crewlink.support.AbstractIntegrationTest;

/** Lát 1 ECC mục 11: template producer phải có sau migrate. */
class ProducerTemplateSeedTest extends AbstractIntegrationTest {

	private static final List<String> CODES = List.of(
			"EXPLANATION_DECISION",
			"TIMESHEET_AWAITING_MANAGER",
			"TIMESHEET_RETURNED",
			"DISPUTE_SUBMITTED",
			"DISPUTE_RESOLVED",
			"SIGNATURE_REQUESTED",
			"CONTRACT_SIGNED",
			"DELEGATION_GRANTED");

	@Autowired
	private JdbcTemplate jdbc;

	@Test
	void seededProducerTemplatesExistForViAndEnWithMailChannels() {
		for (String code : CODES) {
			List<Map<String, Object>> rows = jdbc.queryForList("""
					SELECT locale, channel_default, active
					FROM notification_template
					WHERE tenant_id IS NULL AND code = ?
					ORDER BY locale
					""", code);
			assertThat(rows).as("template %s", code).hasSize(2);
			assertThat(rows).extracting(r -> r.get("locale")).containsExactlyInAnyOrder("vi", "en");
			for (Map<String, Object> row : rows) {
				assertThat(row.get("channel_default")).isEqualTo("IN_APP,PUSH,MAIL");
				assertThat(row.get("active")).isIn(true, Boolean.TRUE);
			}
		}
	}
}
