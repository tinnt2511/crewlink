package vn.crewlink.iam.internal.auth;

record TokenPairResponse(String accessToken, String refreshToken, String tokenType, long expiresIn) {

	static TokenPairResponse bearer(String accessToken, String refreshToken, long expiresIn) {
		return new TokenPairResponse(accessToken, refreshToken, "Bearer", expiresIn);
	}
}
