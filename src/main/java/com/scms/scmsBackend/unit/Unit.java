package com.scms.scmsBackend.unit;

import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import lombok.Getter;

@Entity
@Table(name = "units")
@Getter
public class Unit {

	@Id
	private UUID id;

	@Column(name = "tenant_id", nullable = false, updatable = false)
	private UUID tenantId;

	@Column(name = "unit_number")
	private String unitNumber;

	private String block;

	@Column(name = "deleted_at")
	private Instant deletedAt;

	protected Unit() {
	}
}
