package com.scms.scmsBackend.unit;

import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import lombok.Getter;

/** Links a user to a unit they live in or own. */
@Entity
@Table(name = "unit_residents")
@Getter
public class UnitResident {

	@Id
	private UUID id;

	@Column(name = "tenant_id", nullable = false, updatable = false)
	private UUID tenantId;

	@Column(name = "unit_id")
	private UUID unitId;

	@Column(name = "user_id")
	private UUID userId;

	@Column(name = "resident_type")
	private String residentType;

	@Column(name = "is_primary")
	private boolean primaryResident;

	private String status;

	protected UnitResident() {
	}
}
