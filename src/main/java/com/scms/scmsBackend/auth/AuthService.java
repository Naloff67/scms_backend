package com.scms.scmsBackend.auth;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.stereotype.Service;

import com.scms.scmsBackend.common.web.ApiException;
import com.scms.scmsBackend.keycloak.KeycloakClient;
import com.scms.scmsBackend.keycloak.KeycloakRejectedException;
import com.scms.scmsBackend.keycloak.KeycloakToken;
import com.scms.scmsBackend.keycloak.KeycloakUnavailableException;
import com.scms.scmsBackend.user.User;
import com.scms.scmsBackend.user.UserProfileService;
import com.scms.scmsBackend.user.UserRepository;
import com.scms.scmsBackend.user.UserStatus;

/**
 * Login for the SCMS apps. Keycloak verifies the password and issues the tokens; this service finds the
 * tenant's user, enforces lockout and account status, and returns the profile alongside the tokens.
 */
@Service
public class AuthService {

	private static final Logger log = LoggerFactory.getLogger(AuthService.class);

	private final UserRepository users;
	private final UserProfileService profiles;
	private final KeycloakClient keycloak;
	private final JwtDecoder jwtDecoder;
	private final int maxFailedLogins;
	private final Duration lockDuration;

	AuthService(UserRepository users, UserProfileService profiles, KeycloakClient keycloak, JwtDecoder jwtDecoder,
			@Value("${scms.auth.max-failed-logins}") int maxFailedLogins,
			@Value("${scms.auth.lock-minutes}") long lockMinutes) {
		this.users = users;
		this.profiles = profiles;
		this.keycloak = keycloak;
		this.jwtDecoder = jwtDecoder;
		this.maxFailedLogins = maxFailedLogins;
		this.lockDuration = Duration.ofMinutes(lockMinutes);
	}

	public LoginResponse login(UUID tenantId, LoginRequest request, String clientIp) {
		User user = findUser(tenantId, request).orElseThrow(AuthService::invalidCredentials);
		Instant now = Instant.now();

		if (user.isLockedAt(now)) {
			throw new ApiException(HttpStatus.LOCKED, "ACCOUNT_LOCKED",
					"Too many failed attempts. Please try again later.");
		}
		if (user.getLockedUntil() != null) {
			users.clearLock(user.getId()); // an earlier lock has run out; start counting from zero again
		}

		KeycloakToken token;
		try {
			// The Keycloak username is the user's email, also when they typed their phone number.
			token = keycloak.login(user.getEmail(), request.password(), request.longLived());
		}
		catch (KeycloakRejectedException ex) {
			users.recordFailedLogin(user.getId(), maxFailedLogins, now.plus(lockDuration));
			throw invalidCredentials();
		}
		catch (KeycloakUnavailableException ex) {
			throw unavailable(ex);
		}

		Jwt jwt = jwtDecoder.decode(token.accessToken());
		UUID keycloakId = UUID.fromString(jwt.getSubject());
		boolean sameTenant = tenantId.toString().equalsIgnoreCase(jwt.getClaimAsString("tenant_id"));
		boolean sameAccount = user.getKeycloakId() == null || user.getKeycloakId().equals(keycloakId);
		if (!sameTenant || !sameAccount) {
			log.warn("Login rejected: Keycloak account {} does not match user {} of tenant {}", keycloakId,
					user.getId(), tenantId);
			endSessionQuietly(jwt);
			throw invalidCredentials();
		}
		if (user.getStatus() != UserStatus.ACTIVE) {
			endSessionQuietly(jwt);
			throw user.getStatus() == UserStatus.PENDING
					? new ApiException(HttpStatus.FORBIDDEN, "ACCOUNT_PENDING", "Your account is awaiting verification.")
					: new ApiException(HttpStatus.FORBIDDEN, "ACCOUNT_DISABLED", "Your account is not active. Please contact management.");
		}

		String device = request.platform() == null ? null
				: request.platform().name().toLowerCase() + (request.deviceId() == null ? "" : ":" + request.deviceId());
		users.recordSuccessfulLogin(user.getId(), keycloakId, now, clientIp, device);

		return new LoginResponse(token.accessToken(), token.refreshToken(), "Bearer", token.expiresIn(),
				profiles.profileOf(user.getId()));
	}

	public LoginResponse refresh(String refreshToken) {
		try {
			KeycloakToken token = keycloak.refresh(refreshToken);
			return new LoginResponse(token.accessToken(), token.refreshToken(), null, token.expiresIn(), null);
		}
		catch (KeycloakRejectedException ex) {
			throw new ApiException(HttpStatus.UNAUTHORIZED, "INVALID_REFRESH_TOKEN",
					"Session has expired. Please log in again.");
		}
		catch (KeycloakUnavailableException ex) {
			throw unavailable(ex);
		}
	}

	public void logout(Jwt jwt) {
		String sessionId = jwt.getClaimAsString("sid");
		if (sessionId == null) {
			return;
		}
		try {
			keycloak.endSession(sessionId);
		}
		catch (KeycloakUnavailableException ex) {
			throw unavailable(ex);
		}
	}

	private Optional<User> findUser(UUID tenantId, LoginRequest request) {
		if (request.email() != null && !request.email().isBlank()) {
			return users.findByTenantIdAndEmailIgnoreCaseAndDeletedAtIsNull(tenantId, request.email().trim());
		}
		if (request.phone() != null && !request.phone().isBlank()) {
			String phone = PhoneNumbers.normalize(request.phone());
			if (phone == null) {
				throw ApiException.validation("phone", "Please enter a valid phone number");
			}
			return users.findByTenantIdAndPhoneAndDeletedAtIsNull(tenantId, phone);
		}
		throw ApiException.validation("email", "Please enter your email address or phone number");
	}

	private void endSessionQuietly(Jwt jwt) {
		try {
			String sessionId = jwt.getClaimAsString("sid");
			if (sessionId != null) {
				keycloak.endSession(sessionId);
			}
		}
		catch (RuntimeException ex) {
			log.warn("Could not end Keycloak session after a rejected login", ex);
		}
	}

	private static ApiException invalidCredentials() {
		return new ApiException(HttpStatus.UNAUTHORIZED, "INVALID_CREDENTIALS", "Incorrect email, phone or password.");
	}

	private static ApiException unavailable(KeycloakUnavailableException ex) {
		log.error("Keycloak unavailable", ex);
		return new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "AUTH_UNAVAILABLE",
				"Login is temporarily unavailable. Please try again.");
	}
}
