package com.medora.app.domain;

import java.util.regex.Pattern;

/** Pure Java input validation for MEDORA authentication forms. */
public final class AuthInputValidator {
    private static final int MIN_PASSWORD_LENGTH = 6;
    private static final Pattern EMAIL_PATTERN = Pattern.compile(
            "^[A-Za-z0-9+_.-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}$");

    public enum Field { NONE, EMAIL, PASSWORD, CONFIRM_PASSWORD }

    public static final class ValidationResult {
        public final boolean valid;
        public final Field invalidField;
        public final String message;
        public final String normalizedEmail;

        private ValidationResult(boolean valid, Field invalidField, String message, String normalizedEmail) {
            this.valid = valid;
            this.invalidField = invalidField;
            this.message = message;
            this.normalizedEmail = normalizedEmail;
        }

        static ValidationResult ok(String normalizedEmail) {
            return new ValidationResult(true, Field.NONE, "", normalizedEmail);
        }

        static ValidationResult error(Field field, String message, String normalizedEmail) {
            return new ValidationResult(false, field, message, normalizedEmail);
        }
    }

    private AuthInputValidator() {}

    public static String normalizeEmail(String rawEmail) {
        return rawEmail == null ? "" : rawEmail.trim();
    }

    public static String normalizeDisplayName(String rawName) {
        return rawName == null ? "" : rawName.trim();
    }

    public static boolean isValidEmail(String email) {
        return !email.isEmpty() && EMAIL_PATTERN.matcher(email).matches();
    }

    public static ValidationResult validateEmailOnly(String rawEmail) {
        String email = normalizeEmail(rawEmail);
        if (email.isEmpty()) {
            return ValidationResult.error(Field.EMAIL, "Enter your email address.", email);
        }
        if (!isValidEmail(email)) {
            return ValidationResult.error(Field.EMAIL, "Enter a valid email address.", email);
        }
        return ValidationResult.ok(email);
    }

    public static ValidationResult validateSignIn(String rawEmail, String password) {
        ValidationResult emailResult = validateEmailOnly(rawEmail);
        if (!emailResult.valid) return emailResult;
        if (password == null || password.isEmpty()) {
            return ValidationResult.error(Field.PASSWORD, "Enter your password.", emailResult.normalizedEmail);
        }
        return emailResult;
    }

    public static ValidationResult validateCreateAccount(String rawEmail, String password, String confirmPassword) {
        ValidationResult emailResult = validateEmailOnly(rawEmail);
        if (!emailResult.valid) return emailResult;
        if (password == null || password.isEmpty()) {
            return ValidationResult.error(Field.PASSWORD, "Enter a password.", emailResult.normalizedEmail);
        }
        if (password.length() < MIN_PASSWORD_LENGTH) {
            return ValidationResult.error(Field.PASSWORD,
                    "Choose a password with at least 6 characters.", emailResult.normalizedEmail);
        }
        if (confirmPassword == null || confirmPassword.isEmpty()) {
            return ValidationResult.error(Field.CONFIRM_PASSWORD,
                    "Confirm your password.", emailResult.normalizedEmail);
        }
        if (!password.equals(confirmPassword)) {
            return ValidationResult.error(Field.CONFIRM_PASSWORD,
                    "Passwords do not match.", emailResult.normalizedEmail);
        }
        return emailResult;
    }
}
