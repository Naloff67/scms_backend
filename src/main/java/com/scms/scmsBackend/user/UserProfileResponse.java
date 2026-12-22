package com.scms.scmsBackend.user;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import com.scms.scmsBackend.unit.UnitSummary;

/** OpenAPI {@code UserProfile}. */
public record UserProfileResponse(
		UUID id,
		String email,
		String phone,
		String fullName,
		String role,
		String status,
		String profilePhotoUrl,
		boolean emailVerified,
		boolean phoneVerified,
		Instant lastLoginAt,
		Instant createdAt,
		List<UnitSummary> units,
		String emergencyContactName,
		String emergencyContactPhone,
		String language) {

	static UserProfileResponse of(User user, List<UnitSummary> units) {
		return new UserProfileResponse(user.getId(), user.getEmail(), user.getPhone(), user.getFullName(),
				user.getRole(), user.getStatus().name().toLowerCase(), user.getProfilePhotoUrl(),
				user.getEmailVerifiedAt() != null, user.getPhoneVerifiedAt() != null, user.getLastLoginAt(),
				user.getCreatedAt(), units, user.getEmergencyContactName(), user.getEmergencyContactPhone(),
				user.getLanguage());
	}
}
