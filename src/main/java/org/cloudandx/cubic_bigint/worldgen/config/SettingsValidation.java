package org.cloudandx.cubic_bigint.worldgen.config;

import java.math.BigInteger;
import java.util.Locale;

import com.google.gson.JsonParseException;
import org.jspecify.annotations.Nullable;

/**
 * Non-destructive input parsing and validation utilities for Cubic WorldGen Studio forms.
 */
public final class SettingsValidation {
	public static final String LANG_PREFIX = "gui.cubic_bigint.worldgen.";

	private static final Object[] EMPTY_ARGS = new Object[0];

	private SettingsValidation() {
	}

	/**
	 * Structured outcome of parsing or validating user input without mutating target settings.
	 */
	public record ValidationResult<T>(
		boolean valid,
		@Nullable T value,
		@Nullable String errorKey,
		Object[] errorArgs,
		@Nullable String fallbackDetail
	) {
		public ValidationResult {
			errorArgs = errorArgs == null ? EMPTY_ARGS : errorArgs.clone();
		}

		public static <T> ValidationResult<T> ok(T value) {
			return new ValidationResult<>(true, value, null, EMPTY_ARGS, null);
		}

		public static <T> ValidationResult<T> error(String errorKey, String fallbackDetail, Object... errorArgs) {
			return new ValidationResult<>(false, null, errorKey, errorArgs, fallbackDetail);
		}

		/** Returns the full localization key prefixed with {@link #LANG_PREFIX}, or {@code null} if valid. */
		public @Nullable String fullTranslationKey() {
			if (this.errorKey == null) {
				return null;
			}
			return this.errorKey.startsWith(LANG_PREFIX) ? this.errorKey : LANG_PREFIX + this.errorKey;
		}
	}

	/**
	 * Parses a finite double within {@code [min, max]}, optionally requiring {@code value > 0}.
	 */
	public static ValidationResult<Double> parseDouble(
		@Nullable String text,
		double min,
		double max,
		boolean strictlyPositive
	) {
		if (text == null || text.isBlank()) {
			return ValidationResult.error("validation.empty", "Value cannot be empty");
		}
		String trimmed = text.trim();
		if (hasJavaFloatSuffix(trimmed)) {
			return ValidationResult.error("validation.not_number", "Not a valid number: " + trimmed);
		}
		double value;
		try {
			value = Double.parseDouble(trimmed);
		} catch (NumberFormatException ex) {
			return ValidationResult.error("validation.not_number", "Not a valid number: " + trimmed);
		}
		if (!Double.isFinite(value)) {
			return ValidationResult.error("validation.not_finite", "Value must be finite");
		}
		if (strictlyPositive && value <= 0.0) {
			return ValidationResult.error("validation.must_be_positive", "Value must be greater than 0");
		}
		if (value < min || value > max) {
			String minStr = formatBound(min);
			String maxStr = formatBound(max);
			return ValidationResult.error(
				"validation.out_of_range",
				"Value must be between " + minStr + " and " + maxStr,
				minStr,
				maxStr
			);
		}
		return ValidationResult.ok(value);
	}

	/**
	 * Parses a signed 32-bit integer within {@code [min, max]}.
	 */
	public static ValidationResult<Integer> parseInt(@Nullable String text, int min, int max) {
		if (text == null || text.isBlank()) {
			return ValidationResult.error("validation.empty", "Value cannot be empty");
		}
		String trimmed = text.trim();
		int value;
		try {
			value = Integer.parseInt(trimmed);
		} catch (NumberFormatException ex) {
			if (isIntegerLiteral(trimmed)) {
				String minStr = Integer.toString(min);
				String maxStr = Integer.toString(max);
				return ValidationResult.error(
					"validation.out_of_range",
					"Value must be between " + minStr + " and " + maxStr,
					minStr,
					maxStr
				);
			}
			return ValidationResult.error("validation.not_number", "Not a valid integer: " + trimmed);
		}
		if (value < min || value > max) {
			String minStr = Integer.toString(min);
			String maxStr = Integer.toString(max);
			return ValidationResult.error(
				"validation.out_of_range",
				"Value must be between " + minStr + " and " + maxStr,
				minStr,
				maxStr
			);
		}
		return ValidationResult.ok(value);
	}

	/**
	 * Parses a signed 64-bit integer within {@code [min, max]}.
	 */
	public static ValidationResult<Long> parseLong(@Nullable String text, long min, long max) {
		if (text == null || text.isBlank()) {
			return ValidationResult.error("validation.empty", "Value cannot be empty");
		}
		String trimmed = text.trim();
		long value;
		try {
			value = Long.parseLong(trimmed);
		} catch (NumberFormatException ex) {
			if (isIntegerLiteral(trimmed)) {
				String minStr = Long.toString(min);
				String maxStr = Long.toString(max);
				return ValidationResult.error(
					"validation.out_of_range",
					"Value must be between " + minStr + " and " + maxStr,
					minStr,
					maxStr
				);
			}
			return ValidationResult.error("validation.not_number", "Not a valid integer: " + trimmed);
		}
		if (value < min || value > max) {
			String minStr = Long.toString(min);
			String maxStr = Long.toString(max);
			return ValidationResult.error(
				"validation.out_of_range",
				"Value must be between " + minStr + " and " + maxStr,
				minStr,
				maxStr
			);
		}
		return ValidationResult.ok(value);
	}

	/**
	 * Validates strict JSON syntax and all field types for {@link CustomCubicSettings}.
	 * Never partially mutates existing settings on failure.
	 */
	public static ValidationResult<CustomCubicSettings> validateCustomCubicJson(@Nullable String json) {
		if (json == null || json.isBlank()) {
			return ValidationResult.error("validation.empty", "JSON cannot be empty");
		}
		try {
			CustomCubicSettings parsed = CustomCubicSettings.fromJsonStrict(json);
			return ValidationResult.ok(parsed);
		} catch (CustomCubicSettings.JsonFieldException ex) {
			return ValidationResult.error("validation.json_type", ex.getMessage(), ex.fieldName(), ex.reason());
		} catch (JsonParseException | IllegalArgumentException ex) {
			String detail = cleanJsonErrorMessage(ex);
			return ValidationResult.error("validation.json_syntax", detail, detail);
		}
	}

	/**
	 * Validates that a flat layer's Y interval is not inverted ({@code fromY <= toY}).
	 * When valid, the result value holds the layer thickness (saturated at {@link Long#MAX_VALUE}).
	 */
	public static ValidationResult<Long> validateFlatLayer(long fromY, long toY) {
		if (fromY > toY) {
			String fromStr = Long.toString(fromY);
			String toStr = Long.toString(toY);
			return ValidationResult.error(
				"validation.inverted_range",
				"Start Y (" + fromStr + ") cannot exceed End Y (" + toStr + ")",
				fromStr,
				toStr
			);
		}
		BigInteger thickness = BigInteger.valueOf(toY).subtract(BigInteger.valueOf(fromY)).add(BigInteger.ONE);
		long clampedThickness = thickness.compareTo(BigInteger.valueOf(Long.MAX_VALUE)) > 0
			? Long.MAX_VALUE
			: thickness.longValue();
		return ValidationResult.ok(clampedThickness);
	}

	private static boolean hasJavaFloatSuffix(String trimmed) {
		if (trimmed.isEmpty()) {
			return false;
		}
		char last = trimmed.charAt(trimmed.length() - 1);
		return last == 'f' || last == 'F' || last == 'd' || last == 'D';
	}

	private static boolean isIntegerLiteral(String text) {
		try {
			new BigInteger(text);
			return true;
		} catch (NumberFormatException ignored) {
			return false;
		}
	}

	private static String formatBound(double value) {
		if (value == Math.rint(value) && Math.abs(value) < 1.0e15) {
			return Long.toString((long) value);
		}
		return String.format(Locale.ROOT, "%.4g", value);
	}

	private static String cleanJsonErrorMessage(Throwable ex) {
		Throwable root = ex;
		while (root.getCause() != null && root.getCause() != root) {
			root = root.getCause();
		}
		String msg = root.getMessage();
		if (msg == null || msg.isBlank()) {
			msg = ex.getMessage();
		}
		if (msg == null || msg.isBlank()) {
			return "Malformed JSON";
		}
		int seeIdx = msg.indexOf("\nSee https://");
		if (seeIdx >= 0) {
			msg = msg.substring(0, seeIdx);
		}
		int gsonPrefix = msg.indexOf("MalformedJsonException: ");
		if (gsonPrefix >= 0) {
			msg = msg.substring(gsonPrefix + "MalformedJsonException: ".length());
		}
		return msg.trim();
	}
}
