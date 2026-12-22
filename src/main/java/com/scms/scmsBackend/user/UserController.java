package com.scms.scmsBackend.user;

import java.util.UUID;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/users")
class UserController {

	private final UserProfileService profiles;

	UserController(UserProfileService profiles) {
		this.profiles = profiles;
	}

	@GetMapping("/me")
	UserProfileResponse me(@AuthenticationPrincipal Jwt jwt) {
		return profiles.profileOfKeycloakUser(UUID.fromString(jwt.getSubject()),
				UUID.fromString(jwt.getClaimAsString("tenant_id")));
	}
}
