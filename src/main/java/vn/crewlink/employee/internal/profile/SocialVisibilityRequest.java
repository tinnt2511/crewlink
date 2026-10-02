package vn.crewlink.employee.internal.profile;

import jakarta.validation.constraints.NotNull;

record SocialVisibilityRequest(@NotNull Boolean phone, @NotNull Boolean email, @NotNull Boolean birthDate) {}
