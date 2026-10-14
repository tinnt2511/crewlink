package vn.crewlink.integration.internal;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class IpAllowListTest {
	@Test void emptyListAllowsEveryoneAndExactAndCidrEntriesMatch() {
		assertThat(IpAllowList.allows(null, "1.2.3.4")).isTrue();
		assertThat(IpAllowList.allows("  ", "1.2.3.4")).isTrue();
		assertThat(IpAllowList.allows("1.2.3.4", "1.2.3.4")).isTrue();
		assertThat(IpAllowList.allows("1.2.3.4", "1.2.3.5")).isFalse();
		assertThat(IpAllowList.allows("10.1.2.0/24, 192.168.0.0/16", "10.1.2.200")).isTrue();
		assertThat(IpAllowList.allows("10.1.2.0/24, 192.168.0.0/16", "192.168.77.1")).isTrue();
		assertThat(IpAllowList.allows("10.1.2.0/24", "10.1.3.1")).isFalse();
		assertThat(IpAllowList.allows("10.0.0.0/20", "10.0.15.255")).isTrue();
		assertThat(IpAllowList.allows("10.0.0.0/20", "10.0.16.0")).isFalse();
		assertThat(IpAllowList.allows("::1", "0:0:0:0:0:0:0:1")).isTrue();
		assertThat(IpAllowList.allows("1.2.3.4", null)).isFalse();
		assertThat(IpAllowList.allows("1.2.3.4", "::1")).isFalse(); // khác họ địa chỉ
	}

	@Test void validatesEntries() {
		assertThat(IpAllowList.isValid("10.0.0.1, 10.1.0.0/16, ::1")).isTrue();
		assertThat(IpAllowList.isValid(null)).isTrue();
		assertThat(IpAllowList.isValid("10.0.0.1/33")).isFalse();
		assertThat(IpAllowList.isValid("not-an-ip")).isFalse();
		assertThat(IpAllowList.isValid("10.0.0.1/8/8")).isFalse();
		assertThat(IpAllowList.isValid("example.com")).isFalse();
	}
}
