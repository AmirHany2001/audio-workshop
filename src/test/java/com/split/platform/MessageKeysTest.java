package com.split.platform;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;

import com.split.identity.AuthErrorCode;

import org.junit.jupiter.api.Test;

/** Both language files must have the same keys, and every error code must have a message in both. */
class MessageKeysTest {

    private static Properties load(String file) throws IOException {
        try (InputStream in = MessageKeysTest.class.getResourceAsStream(file)) {
            assertThat(in).as(file).isNotNull();
            Properties properties = new Properties();
            properties.load(new InputStreamReader(in, StandardCharsets.UTF_8));
            return properties;
        }
    }

    @Test
    void englishAndArabicHaveTheSameKeys() throws IOException {
        Properties en = load("/messages.properties");
        Properties ar = load("/messages_ar.properties");

        assertThat(ar.stringPropertyNames()).containsExactlyInAnyOrderElementsOf(en.stringPropertyNames());
    }

    @Test
    void everyErrorCodeHasAMessageInBothLanguages() throws IOException {
        Properties en = load("/messages.properties");
        Properties ar = load("/messages_ar.properties");

        List<ErrorCode> all = new ArrayList<>(List.of(CommonErrorCode.values()));
        all.addAll(List.of(AuthErrorCode.values()));
        all.addAll(List.of(com.split.clip.ClipErrorCode.values()));
        all.addAll(List.of(com.split.editing.EditingErrorCode.values()));
        for (ErrorCode code : all) {
            assertThat(en.getProperty(code.messageKey())).as("en " + code).isNotBlank();
            assertThat(ar.getProperty(code.messageKey())).as("ar " + code).isNotBlank();
        }
    }

    @Test
    void noMessageIsEmpty() throws IOException {
        for (String file : new String[] {"/messages.properties", "/messages_ar.properties"}) {
            load(file).forEach((key, value) -> assertThat(value.toString()).as(file + " " + key).isNotBlank());
        }
    }
}
