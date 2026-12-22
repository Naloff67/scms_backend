package com.scms.scmsBackend.user;

import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Convert;
import jakarta.persistence.Converter;
import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import lombok.Getter;

/** A person in one tenant. Credentials are held by Keycloak; {@code keycloakId} is the link. */
@Entity
@Table(name = "users")
@Getter
public class User {

	@Id
	private UUID id;

	@Column(name = "tenant_id", nullable = false, updatable = false)
	private UUID tenantId;

	@Column(name = "keycloak_id")
	private UUID keycloakId;

	private String email;

	private String phone;

	@Column(name = "full_name")
	private String fullName;

	/** One of the OpenAPI {@code UserRole} values, e.g. {@code resident}. */
	private String role;

	@Convert(converter = StatusConverter.class)
	private UserStatus status;

	@Column(name = "profile_photo_url")
	private String profilePhotoUrl;

	@Column(name = "email_verified_at")
	private Instant emailVerifiedAt;

	@Column(name = "phone_verified_at")
	private Instant phoneVerifiedAt;

	@Column(name = "last_login_at")
	private Instant lastLoginAt;

	@Column(name = "failed_login_count")
	private int failedLoginCount;

	@Column(name = "locked_until")
	private Instant lockedUntil;

	private String language;

	@Column(name = "emergency_contact_name")
	private String emergencyContactName;

	@Column(name = "emergency_contact_phone")
	private String emergencyContactPhone;

	@Column(name = "created_at", insertable = false, updatable = false)
	private Instant createdAt;

	@Column(name = "deleted_at")
	private Instant deletedAt;

	protected User() {
	}

	public boolean isLockedAt(Instant now) {
		return lockedUntil != null && lockedUntil.isAfter(now);
	}

	@Converter
	static class StatusConverter implements AttributeConverter<UserStatus, String> {

		@Override
		public String convertToDatabaseColumn(UserStatus status) {
			return status == null ? null : status.name().toLowerCase();
		}

		@Override
		public UserStatus convertToEntityAttribute(String value) {
			return value == null ? null : UserStatus.valueOf(value.toUpperCase());
		}
	}
}
