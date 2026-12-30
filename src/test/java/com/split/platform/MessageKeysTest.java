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
        all.addAll(List.of(com.split.separation.SeparationErrorCode.values()));
        all.addAll(List.of(com.split.voiceover.VoiceoverErrorCode.values()));
        all.addAll(List.of(com.split.melody.MelodyErrorCode.values()));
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

    @Test
    void bothLanguagesUseTheSamePlaceholders() throws IOException {
        Properties en = load("/messages.properties");
        Properties ar = load("/messages_ar.properties");
        java.util.regex.Pattern placeholder = java.util.regex.Pattern.compile("\\{\\d+}");

        for (String key : en.stringPropertyNames()) {
            List<String> inEnglish = placeholder.matcher(en.getProperty(key)).results().map(r -> r.group()).sorted().toList();
            List<String> inArabic = placeholder.matcher(ar.getProperty(key)).results().map(r -> r.group()).sorted().toList();
            assertThat(inArabic).as("placeholders of " + key).isEqualTo(inEnglish);
        }
    }

    @Test
    void everyArabicMessageIsReallyArabic() throws IOException {
        Properties ar = load("/messages_ar.properties");

        ar.forEach((key, value) -> assertThat(value.toString()).as("ar " + key + " has Arabic letters")
                .containsPattern("[\\u0600-\\u06FF]"));
    }

    @Test
    void theEnglishMessagesAreNotArabic() throws IOException {
        Properties en = load("/messages.properties");

        en.forEach((key, value) -> assertThat(value.toString()).as("en " + key).doesNotContainPattern("[\\u0600-\\u06FF]"));
    }

    @Test
    void noFileHasAKeyTwice() throws IOException {
        for (String file : new String[] {"/messages.properties", "/messages_ar.properties"}) {
            try (InputStream in = MessageKeysTest.class.getResourceAsStream(file)) {
                List<String> keys = new String(in.readAllBytes(), StandardCharsets.UTF_8).lines()
                        .filter(l -> !l.isBlank() && !l.startsWith("#") && l.contains("="))
                        .map(l -> l.substring(0, l.indexOf('=')).trim()).toList();
                assertThat(keys).as("duplicate keys in " + file).doesNotHaveDuplicates();
            }
        }
    }
}
