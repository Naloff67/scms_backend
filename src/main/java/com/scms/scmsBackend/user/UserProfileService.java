package com.scms.scmsBackend.user;

import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.scms.scmsBackend.common.web.ApiException;
import com.scms.scmsBackend.unit.UnitResidentRepository;

@Service
public class UserProfileService {

	private final UserRepository users;
	private final UnitResidentRepository unitResidents;

	UserProfileService(UserRepository users, UnitResidentRepository unitResidents) {
		this.users = users;
		this.unitResidents = unitResidents;
	}

	@Transactional(readOnly = true)
	public UserProfileResponse profileOf(UUID userId) {
		User user = users.findById(userId)
				.orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "User not found"));
		return UserProfileResponse.of(user, unitResidents.findActiveUnitsOf(user.getTenantId(), user.getId()));
	}

	/** Profile of the user a Keycloak token belongs to. */
	@Transactional(readOnly = true)
	public UserProfileResponse profileOfKeycloakUser(UUID keycloakId, UUID tenantId) {
		User user = users.findByKeycloakIdAndTenantIdAndDeletedAtIsNull(keycloakId, tenantId)
				.orElseThrow(() -> new ApiException(HttpStatus.UNAUTHORIZED, "UNAUTHORIZED", "Authentication required"));
		return UserProfileResponse.of(user, unitResidents.findActiveUnitsOf(user.getTenantId(), user.getId()));
	}
}
