package com.scms.scmsBackend.auth;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.validation.BindingResult;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.scms.scmsBackend.common.web.ApiError;
import com.scms.scmsBackend.common.web.ApiException;

@RestController
@RequestMapping("/auth")
class AuthController {

	private final AuthService auth;

	AuthController(AuthService auth) {
		this.auth = auth;
	}

	/**
	 * Reports every problem with the form in one response (missing identifier, missing password, bad format),
	 * so the app can show all field messages at once.
	 */
	@PostMapping("/login")
	LoginResponse login(@RequestHeader(value = "X-Tenant-ID", required = false) String tenantHeader,
			@Valid @RequestBody LoginRequest request, BindingResult binding, HttpServletRequest http) {
		List<ApiError.FieldError> errors = new ArrayList<>();
		if (isBlank(request.email()) && isBlank(request.phone())) {
			errors.add(new ApiError.FieldError("email", "Please enter your email address or phone number"));
		}
		binding.getFieldErrors().forEach(e -> errors.add(new ApiError.FieldError(e.getField(), e.getDefaultMessage())));
		if (!errors.isEmpty()) {
			throw ApiException.validation(errors);
		}
		return auth.login(parseTenant(tenantHeader), request, http.getRemoteAddr());
	}

	@PostMapping("/refresh-token")
	LoginResponse refresh(@Valid @RequestBody RefreshTokenRequest request) {
		return auth.refresh(request.refreshToken());
	}

	@PostMapping("/logout")
	MessageResponse logout(@AuthenticationPrincipal Jwt jwt) {
		auth.logout(jwt);
		return new MessageResponse("Logged out");
	}

	private static boolean isBlank(String value) {
		return value == null || value.isBlank();
	}

	private static UUID parseTenant(String header) {
		try {
			return UUID.fromString(header);
		}
		catch (RuntimeException ex) {
			throw ApiException.validation("X-Tenant-ID", "X-Tenant-ID header must be a valid tenant id");
		}
	}
}
