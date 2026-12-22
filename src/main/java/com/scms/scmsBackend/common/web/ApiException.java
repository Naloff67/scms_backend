package com.scms.scmsBackend.common.web;

import java.util.List;

import org.springframework.http.HttpStatus;

/** Thrown by services to produce a specific HTTP status and error code. */
public class ApiException extends RuntimeException {

	private final HttpStatus status;
	private final String code;
	private final List<ApiError.FieldError> fieldErrors;

	public ApiException(HttpStatus status, String code, String message) {
		this(status, code, message, null);
	}

	private ApiException(HttpStatus status, String code, String message, List<ApiError.FieldError> fieldErrors) {
		super(message);
		this.status = status;
		this.code = code;
		this.fieldErrors = fieldErrors;
	}

	public static ApiException validation(String field, String message) {
		return validation(List.of(new ApiError.FieldError(field, message)));
	}

	public static ApiException validation(List<ApiError.FieldError> fieldErrors) {
		return new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "Validation failed", fieldErrors);
	}

	public HttpStatus status() {
		return status;
	}

	public ApiError body() {
		return new ApiError(code, getMessage(), null, fieldErrors);
	}
}
