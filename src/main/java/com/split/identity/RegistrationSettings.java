package com.split.identity;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/** Reads the registration mode from app_settings. A missing or unknown value means CLOSED (fail closed). */
@Component
class RegistrationSettings {

    private static final Logger log = LoggerFactory.getLogger(RegistrationSettings.class);

    private final JdbcClient jdbc;

    RegistrationSettings(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    RegistrationMode current() {
        String value = jdbc.sql("SELECT value FROM app_settings WHERE key = 'registration_mode'")
                .query(String.class)
                .optional()
                .orElse(null);
        try {
            return RegistrationMode.valueOf(value);
        } catch (IllegalArgumentException | NullPointerException e) {
            log.warn("registration_mode has an unknown value, treating registration as CLOSED");
            return RegistrationMode.CLOSED;
        }
    }
}
