package com.scms.scmsBackend.auth;

import java.util.UUID;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** OpenAPI {@code POST /auth/login} body. Either email or phone is required. */
public record LoginRequest(
		@Email(message = "Please enter a valid email address") @Size(max = 255, message = "Please enter a valid email address") String email,
		@Size(max = 20, message = "Please enter a valid phone number") String phone,
		@NotBlank(message = "Please enter your password") @Size(max = 128, message = "Password is too long") String password,
		UUID deviceId,
		Platform platform,
		Boolean rememberMe) {

	public enum Platform {
		MOBILE_IOS, MOBILE_ANDROID, TABLET_ANDROID, WEB
	}

	boolean longLived() {
		return Boolean.TRUE.equals(rememberMe);
	}

	@Override
	public String toString() {
		return "LoginRequest[email=" + email + ", phone=" + phone + ", password=***]";
	}
}
