package com.jonbrix.inventory.auth.service.mfa;

import org.springframework.stereotype.Service;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.net.URLEncoder;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Instant;

/**
 * Pure-Java RFC 6238 TOTP (Google Authenticator / Microsoft Authenticator compatible) service.
 */
@Service
public class TotpService {

    private static final String BASE32_ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567";
    private static final String HMAC_ALGORITHM = "HmacSHA1";
    private static final int SECRET_BYTES = 20;
    private static final int CODE_DIGITS = 6;
    private static final long TIME_STEP_SECONDS = 30L;
    private static final int ALLOWED_WINDOW_STEPS = 1;

    private final SecureRandom secureRandom = new SecureRandom();

    /**
     * Generates a new random TOTP secret, Base32-encoded for authenticator apps.
     *
     * @return a fresh Base32 secret
     */
    public String generateSecret() {
        byte[] buffer = new byte[SECRET_BYTES];
        secureRandom.nextBytes(buffer);
        return encodeBase32(buffer);
    }

    /**
     * Builds the {@code otpauth://} provisioning URI that authenticator apps
     * read from a QR code.
     *
     * @param issuer      the app/organisation name shown in the authenticator
     * @param accountName the account label (usually the user's email or username)
     * @param secret      the Base32 secret to embed
     * @return the otpauth URI
     */
    public String buildOtpAuthUri(String issuer, String accountName, String secret) {
        String encodedIssuer = urlEncode(issuer);
        String encodedAccount = urlEncode(accountName);
        return "otpauth://totp/" + encodedIssuer + ":" + encodedAccount
                + "?secret=" + secret
                + "&issuer=" + encodedIssuer
                + "&algorithm=SHA1&digits=" + CODE_DIGITS
                + "&period=" + TIME_STEP_SECONDS;
    }

    /**
     * Verifies a 6-digit TOTP code against the given secret, allowing one time
     * step of clock drift in either direction.
     *
     * @param base32Secret the user's stored Base32 secret
     * @param code         the code entered by the user (whitespace tolerated)
     * @return {@code true} when the code is valid for the current window
     */
    public boolean verifyCode(String base32Secret, String code) {
        if (base32Secret == null || base32Secret.isBlank() || code == null) {
            return false;
        }
        String normalizedCode = code.replaceAll("\\s+", "");
        if (!normalizedCode.matches("^\\d{6}$")) {
            return false;
        }

        byte[] key = decodeBase32(base32Secret);
        if (key.length == 0) {
            return false;
        }

        long currentCounter = Instant.now().getEpochSecond() / TIME_STEP_SECONDS;
        byte[] expectedBytes = normalizedCode.getBytes(StandardCharsets.UTF_8);

        for (long offset = -ALLOWED_WINDOW_STEPS; offset <= ALLOWED_WINDOW_STEPS; offset++) {
            String candidate = generateCode(key, currentCounter + offset);
            if (MessageDigest.isEqual(candidate.getBytes(StandardCharsets.UTF_8), expectedBytes)) {
                return true;
            }
        }
        return false;
    }

    private String generateCode(byte[] key, long counter) {
        try {
            byte[] data = ByteBuffer.allocate(8).putLong(counter).array();
            Mac mac = Mac.getInstance(HMAC_ALGORITHM);
            mac.init(new SecretKeySpec(key, HMAC_ALGORITHM));
            byte[] hash = mac.doFinal(data);

            int offset = hash[hash.length - 1] & 0x0F;
            int binary = ((hash[offset] & 0x7F) << 24)
                    | ((hash[offset + 1] & 0xFF) << 16)
                    | ((hash[offset + 2] & 0xFF) << 8)
                    | (hash[offset + 3] & 0xFF);

            int otp = binary % 1_000_000;
            return String.format("%06d", otp);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("Unable to compute TOTP code", e);
        }
    }

    private String encodeBase32(byte[] data) {
        StringBuilder out = new StringBuilder((data.length * 8 + 4) / 5);
        int buffer = 0;
        int bitsLeft = 0;
        for (byte b : data) {
            buffer = (buffer << 8) | (b & 0xFF);
            bitsLeft += 8;
            while (bitsLeft >= 5) {
                int index = (buffer >> (bitsLeft - 5)) & 0x1F;
                bitsLeft -= 5;
                out.append(BASE32_ALPHABET.charAt(index));
            }
        }
        if (bitsLeft > 0) {
            int index = (buffer << (5 - bitsLeft)) & 0x1F;
            out.append(BASE32_ALPHABET.charAt(index));
        }
        return out.toString();
    }

    private byte[] decodeBase32(String input) {
        String cleaned = input.trim().toUpperCase().replaceAll("[^A-Z2-7]", "");
        if (cleaned.isEmpty()) {
            return new byte[0];
        }
        byte[] out = new byte[(cleaned.length() * 5) / 8];
        int buffer = 0;
        int bitsLeft = 0;
        int count = 0;
        for (int i = 0; i < cleaned.length(); i++) {
            int val = BASE32_ALPHABET.indexOf(cleaned.charAt(i));
            if (val < 0) {
                continue;
            }
            buffer = (buffer << 5) | val;
            bitsLeft += 5;
            if (bitsLeft >= 8) {
                out[count++] = (byte) ((buffer >> (bitsLeft - 8)) & 0xFF);
                bitsLeft -= 8;
            }
        }
        if (count == out.length) {
            return out;
        }
        byte[] trimmed = new byte[count];
        System.arraycopy(out, 0, trimmed, 0, count);
        return trimmed;
    }

    private String urlEncode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8).replace("+", "%20");
    }
}
