package com.lendbridge.auth;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class PasswordPolicyTest {

    @Test
    void acceptsStrongPasswords() {
        assertThat(PasswordPolicy.isValid("TestAdmin@2026!")).isTrue();
        assertThat(PasswordPolicy.isValid("Abcdef1!xy")).isTrue(); // exactly 10 chars
        assertThat(PasswordPolicy.violations("Str0ng#Passw0rd")).isEmpty();
    }

    @Test
    void rejectsNullAndShortPasswords() {
        assertThat(PasswordPolicy.isValid(null)).isFalse();
        assertThat(PasswordPolicy.violations(null))
                .contains("must be at least 10 characters long", "must contain an uppercase letter",
                        "must contain a lowercase letter", "must contain a digit", "must contain a special character");
        assertThat(PasswordPolicy.isValid("Ab1!short")).isFalse(); // 9 chars
        assertThat(PasswordPolicy.violations("Ab1!short")).containsExactly("must be at least 10 characters long");
    }

    @Test
    void rejectsOverlongPasswords() {
        String tooLong = "Aa1!" + "x".repeat(97); // 101 chars
        assertThat(PasswordPolicy.isValid(tooLong)).isFalse();
        assertThat(PasswordPolicy.violations(tooLong)).containsExactly("must be at most 100 characters long");
    }

    @Test
    void reportsEachMissingCharacterClass() {
        assertThat(PasswordPolicy.violations("abcdefg1!x")).containsExactly("must contain an uppercase letter");
        assertThat(PasswordPolicy.violations("ABCDEFG1!X")).containsExactly("must contain a lowercase letter");
        assertThat(PasswordPolicy.violations("Abcdefgh!x")).containsExactly("must contain a digit");
        assertThat(PasswordPolicy.violations("Abcdefgh1x")).containsExactly("must contain a special character");
    }

    @Test
    void rejectsWhitespace() {
        List<String> violations = PasswordPolicy.violations("Abcdef1! x");
        assertThat(violations).containsExactly("must not contain whitespace");
        assertThat(PasswordPolicy.violations(" Abcdef1!xy")).containsExactly("must not contain whitespace");
    }

    @Test
    void collectsAllViolationsAtOnce() {
        assertThat(PasswordPolicy.violations("short"))
                .containsExactly("must be at least 10 characters long", "must contain an uppercase letter",
                        "must contain a digit", "must contain a special character");
    }
}
