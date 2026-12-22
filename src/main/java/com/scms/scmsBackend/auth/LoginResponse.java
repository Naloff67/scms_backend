package com.scms.scmsBackend.auth;

import com.scms.scmsBackend.user.UserProfileResponse;

/** Response of login (with {@code user}) and refresh (without). */
public record LoginResponse(String accessToken, String refreshToken, String tokenType, Long expiresIn,
		UserProfileResponse user) {
}
