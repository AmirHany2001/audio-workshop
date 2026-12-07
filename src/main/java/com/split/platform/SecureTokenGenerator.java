package com.split.platform;

import java.security.SecureRandom;
import java.util.Base64;
import org.springframework.stereotype.Component;

/** Random secrets for refresh tokens (and later e-mail links): 32 random bytes, written URL-safe. */
@Component
public class SecureTokenGenerator {

    private static final int BYTES = 32;   // 256 bits: cannot be guessed

    private final SecureRandom random = new SecureRandom();   // thread-safe, cryptographically strong

    public String next() {
        byte[] bytes = new byte[BYTES];
        random.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }
}
