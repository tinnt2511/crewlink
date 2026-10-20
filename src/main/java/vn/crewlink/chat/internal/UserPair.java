package vn.crewlink.chat.internal;

import java.util.UUID;

/**
 * Cặp hai người dùng đã sắp theo đúng thứ tự PostgreSQL so sánh uuid.
 *
 * <p>{@link UUID#compareTo(UUID)} của Java so sánh có dấu nên KHÔNG khớp PostgreSQL (so từng byte không dấu);
 * dùng compareTo thì một số cặp id sẽ vi phạm CHECK (user_a_id &lt; user_b_id).
 */
record UserPair(UUID userA, UUID userB) {

	UserPair {
		if (compareLikePostgres(userA, userB) >= 0) {
			throw new IllegalArgumentException("userA phải nhỏ hơn userB");
		}
	}

	static UserPair of(UUID x, UUID y) {
		int cmp = compareLikePostgres(x, y);
		if (cmp == 0) {
			throw new IllegalArgumentException("Hai người dùng phải khác nhau");
		}
		return cmp < 0 ? new UserPair(x, y) : new UserPair(y, x);
	}

	static int compareLikePostgres(UUID x, UUID y) {
		int hi = Long.compareUnsigned(x.getMostSignificantBits(), y.getMostSignificantBits());
		return hi != 0 ? hi : Long.compareUnsigned(x.getLeastSignificantBits(), y.getLeastSignificantBits());
	}
}
