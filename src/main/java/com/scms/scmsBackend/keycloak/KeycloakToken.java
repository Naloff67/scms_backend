package com.scms.scmsBackend.keycloak;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

/** Token endpoint response. */
@JsonIgnoreProperties(ignoreUnknown = true)
public record KeycloakToken(
		@JsonProperty("access_token") String accessToken,
		@JsonProperty("refresh_token") String refreshToken,
		@JsonProperty("expires_in") long expiresIn,
		@JsonProperty("refresh_expires_in") long refreshExpiresIn) {
}
