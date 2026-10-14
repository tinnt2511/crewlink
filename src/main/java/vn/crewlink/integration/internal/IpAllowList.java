package vn.crewlink.integration.internal;

import java.net.InetAddress;
import java.net.UnknownHostException;

/** Danh sách IP cho phép dạng "a.b.c.d, a.b.c.0/24, ipv6"; danh sách trống nghĩa là không giới hạn. */
final class IpAllowList {
	private IpAllowList() {}

	static boolean isValid(String list) {
		if (list == null || list.isBlank()) return true;
		for (String entry : list.split(",")) if (!validEntry(entry.trim())) return false;
		return true;
	}
	private static boolean validEntry(String entry) {
		try {
			String[] parts = entry.split("/");
			if (parts.length > 2 || !entry.matches("[0-9a-fA-F:.]+(/\\d{1,3})?")) return false;
			InetAddress address = InetAddress.getByName(parts[0]);
			if (parts.length == 2) return Integer.parseInt(parts[1]) <= address.getAddress().length * 8;
			return true;
		} catch (UnknownHostException | NumberFormatException ex) { return false; }
	}

	static boolean allows(String list, String remote) {
		if (list == null || list.isBlank()) return true;
		if (remote == null) return false;
		try {
			byte[] client = InetAddress.getByName(remote).getAddress();
			for (String entry : list.split(",")) {
				String[] parts = entry.trim().split("/");
				byte[] net = InetAddress.getByName(parts[0]).getAddress();
				if (net.length != client.length) continue;
				int bits = parts.length == 2 ? Integer.parseInt(parts[1]) : net.length * 8;
				if (matches(net, client, bits)) return true;
			}
		} catch (UnknownHostException | NumberFormatException ex) { return false; }
		return false;
	}
	private static boolean matches(byte[] net, byte[] client, int bits) {
		for (int i = 0; i < net.length && bits > 0; i++, bits -= 8) {
			int mask = bits >= 8 ? 0xFF : (0xFF << (8 - bits)) & 0xFF;
			if ((net[i] & mask) != (client[i] & mask)) return false;
		}
		return true;
	}
}
