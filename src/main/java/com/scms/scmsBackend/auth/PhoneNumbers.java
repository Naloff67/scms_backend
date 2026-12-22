package com.scms.scmsBackend.auth;

/** Malaysian mobile numbers, stored as {@code 01XXXXXXXX} (10 or 11 digits). */
final class PhoneNumbers {

	private PhoneNumbers() {
	}

	/** Accepts {@code 012-3456789}, {@code +60123456789}, {@code 60123456789}; returns null if not a valid number. */
	static String normalize(String input) {
		String digits = input.replaceAll("[\\s()-]", "");
		if (digits.startsWith("+60")) {
			digits = "0" + digits.substring(3);
		}
		else if (digits.startsWith("60")) {
			digits = "0" + digits.substring(2);
		}
		return digits.matches("01\\d{8,9}") ? digits : null;
	}
}
