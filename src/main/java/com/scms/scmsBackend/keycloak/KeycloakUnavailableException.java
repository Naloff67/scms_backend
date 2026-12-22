package com.scms.scmsBackend.keycloak;

/** Keycloak could not be reached or answered with an unexpected error. */
public class KeycloakUnavailableException extends RuntimeException {

	public KeycloakUnavailableException(String message, Throwable cause) {
		super(message, cause);
	}
}
