package vn.crewlink.iam.internal.auth;

import java.util.UUID;

record SsoLinkResponse(UUID id, UUID userId, String issuer, String subject) {}
