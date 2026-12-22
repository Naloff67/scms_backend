package com.scms.scmsBackend.unit;

import java.util.UUID;

import com.fasterxml.jackson.annotation.JsonProperty;

/** OpenAPI {@code UnitSummary}: a unit as seen from one resident. */
public record UnitSummary(UUID id, String unitNumber, String block, String residentType,
		@JsonProperty("is_primary") boolean primary) {
}
