package com.scms.scmsBackend.keycloak;

/** Keycloak refused the grant: wrong credentials, disabled account, or an expired/revoked refresh token. */
public class KeycloakRejectedException extends RuntimeException {

	public KeycloakRejectedException(String message) {
		super(message);
	}
}
