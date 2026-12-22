package com.lendbridge.auth;

import java.util.ArrayList;
import java.util.List;

/**
 * Password policy shared by invitation acceptance, password reset and bootstrap admin creation.
 */
public final class PasswordPolicy {

    public static final int MIN_LENGTH = 10;
    public static final int MAX_LENGTH = 100;

    private PasswordPolicy() {
    }

    public static List<String> violations(String password) {
        List<String> errors = new ArrayList<>();
        if (password == null || password.length() < MIN_LENGTH) {
            errors.add("must be at least " + MIN_LENGTH + " characters long");
        }
        if (password != null && password.length() > MAX_LENGTH) {
            errors.add("must be at most " + MAX_LENGTH + " characters long");
        }
        if (password == null || password.chars().noneMatch(Character::isUpperCase)) {
            errors.add("must contain an uppercase letter");
        }
        if (password == null || password.chars().noneMatch(Character::isLowerCase)) {
            errors.add("must contain a lowercase letter");
        }
        if (password == null || password.chars().noneMatch(Character::isDigit)) {
            errors.add("must contain a digit");
        }
        if (password == null || password.chars().noneMatch(c -> !Character.isLetterOrDigit(c))) {
            errors.add("must contain a special character");
        }
        if (password != null && password.chars().anyMatch(Character::isWhitespace)) {
            errors.add("must not contain whitespace");
        }
        return errors;
    }

    public static boolean isValid(String password) {
        return violations(password).isEmpty();
    }
}
