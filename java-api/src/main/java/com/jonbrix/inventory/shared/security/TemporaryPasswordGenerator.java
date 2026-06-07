package com.jonbrix.inventory.shared.security;

import org.springframework.stereotype.Component;

import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Generates cryptographically strong temporary passwords that satisfy the
 * platform's password complexity policy.
 */
@Component
public class TemporaryPasswordGenerator {

    private static final SecureRandom SECURE_RANDOM = new SecureRandom();
    private static final String UPPER = "ABCDEFGHJKLMNPQRSTUVWXYZ";
    private static final String LOWER = "abcdefghijkmnopqrstuvwxyz";
    private static final String DIGITS = "23456789";
    private static final String SPECIAL = "!@#$%^&*";
    private static final String ALL_CHARS = UPPER + LOWER + DIGITS + SPECIAL;
    private static final int DEFAULT_LENGTH = 12;

    /** Generates a random 12-character temporary password with mixed character types. */
    public String generate() {
        List<Character> chars = new ArrayList<>(DEFAULT_LENGTH);
        chars.add(UPPER.charAt(SECURE_RANDOM.nextInt(UPPER.length())));
        chars.add(LOWER.charAt(SECURE_RANDOM.nextInt(LOWER.length())));
        chars.add(DIGITS.charAt(SECURE_RANDOM.nextInt(DIGITS.length())));
        chars.add(SPECIAL.charAt(SECURE_RANDOM.nextInt(SPECIAL.length())));

        for (int i = 4; i < DEFAULT_LENGTH; i++) {
            chars.add(ALL_CHARS.charAt(SECURE_RANDOM.nextInt(ALL_CHARS.length())));
        }

        Collections.shuffle(chars, SECURE_RANDOM);
        StringBuilder password = new StringBuilder(DEFAULT_LENGTH);
        for (char ch : chars) {
            password.append(ch);
        }
        return password.toString();
    }
}
