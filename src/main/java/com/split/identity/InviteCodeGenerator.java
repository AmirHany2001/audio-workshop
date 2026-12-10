package com.split.identity;

import java.security.SecureRandom;
import org.springframework.stereotype.Component;

/**
 * Makes readable invite codes such as K7QM-4XD9-TR2W: 12 characters from a 32-character alphabet (Crockford base32,
 * no I, L, O or U, so nothing can be misread when a code is sent by chat and typed by hand), which is 60 bits.
 * 60 bits cannot be guessed online: a code has few uses, and the register endpoint is rate limited.
 */
@Component
class InviteCodeGenerator {

    private static final String ALPHABET = "0123456789ABCDEFGHJKMNPQRSTVWXYZ";
    private static final int LENGTH = 12;
    private static final int GROUP = 4;

    private final SecureRandom random = new SecureRandom();

    String next() {
        StringBuilder code = new StringBuilder(LENGTH + LENGTH / GROUP);
        for (int i = 0; i < LENGTH; i++) {
            if (i > 0 && i % GROUP == 0) {
                code.append('-');
            }
            code.append(ALPHABET.charAt(random.nextInt(ALPHABET.length())));
        }
        return code.toString();
    }
}
