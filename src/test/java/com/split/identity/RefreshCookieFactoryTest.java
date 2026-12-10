package com.split.identity;

import static org.assertj.core.api.Assertions.assertThat;

import com.split.config.AppProperties;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.Test;

/** The production cookie must be Secure; the dev profile turns that off, so it is checked here directly. */
class RefreshCookieFactoryTest {

    private RefreshCookieFactory factory(boolean secure) {
        var properties = new AppProperties(10, null, null, null,
                new AppProperties.Refresh(14, 10, secure), new AppProperties.Cors(List.of("http://localhost")),
                null, null, null, null, null, null);
        return new RefreshCookieFactory(properties);
    }

    @Test
    void productionCookieIsSecureHttpOnlyAndLax() {
        String cookie = factory(true).issue(new IssuedRefresh("abc", Duration.ofDays(14)));

        assertThat(cookie).startsWith("aw_refresh=abc;").contains("Secure").contains("HttpOnly")
                .contains("SameSite=Lax").contains("Path=/api/v1/auth").contains("Max-Age=1209600");
    }

    @Test
    void devCookieIsNotSecure() {
        assertThat(factory(false).issue(new IssuedRefresh("abc", Duration.ofDays(14)))).doesNotContain("Secure");
    }

    @Test
    void clearingUsesTheSameNameAndPathWithZeroAge() {
        String cookie = factory(true).clear();

        assertThat(cookie).startsWith("aw_refresh=;").contains("Max-Age=0").contains("Path=/api/v1/auth")
                .contains("Secure");
    }

    @Test
    void issuedRefreshDoesNotPrintTheToken() {
        assertThat(new IssuedRefresh("secret-token", Duration.ofDays(1)).toString()).doesNotContain("secret-token");
    }
}
