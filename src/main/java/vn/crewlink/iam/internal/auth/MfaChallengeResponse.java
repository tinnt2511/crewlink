package vn.crewlink.iam.internal.auth;

import java.time.Instant;

record MfaChallengeResponse(boolean mfaRequired, String challengeToken, Instant expiresAt) {}
