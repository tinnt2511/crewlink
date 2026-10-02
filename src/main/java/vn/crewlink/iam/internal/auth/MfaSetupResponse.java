package vn.crewlink.iam.internal.auth;

import java.time.Instant;

record MfaSetupResponse(String secret, String otpauthUri, Instant expiresAt) {}
