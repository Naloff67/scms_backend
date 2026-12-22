package com.scms.scmsBackend.common.web;

import java.util.List;

/** Error body, matching the OpenAPI {@code Error} and {@code ValidationError} schemas. */
public record ApiError(String code, String message, Object details, List<FieldError> errors) {

	public record FieldError(String field, String message) {
	}

	public static ApiError of(String code, String message) {
		return new ApiError(code, message, null, null);
	}

	public static ApiError validation(String message, List<FieldError> errors) {
		return new ApiError("VALIDATION_ERROR", message, null, errors);
	}
}
