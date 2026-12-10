package com.split.config;

import jakarta.validation.Valid;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/** Settings under the "app" prefix. The app refuses to start if a value is missing or invalid. */
@Validated
@ConfigurationProperties(prefix = "app")
public record AppProperties(@Min(1) int maxClips, @Valid Legal legal, @Valid Security security, @Valid Jwt jwt,
        @Valid Refresh refresh, @Valid Cors cors, @Valid Lockout lockout, @Valid RateLimit rateLimit,
        @Valid Mail mail, @Valid Google google, @Valid Storage storage, @Valid Limits limits) {

    /**
     * Business limits (clips per user, bytes per user, ...) live in the app_settings table so the admin can change
     * them without a release. They are cached in memory for cacheSeconds, so a change shows up within that time. 0
     * turns the cache off (tests).
     */
    public record Limits(@Min(0) @Max(3600) int cacheSeconds) {
    }

    public enum StorageType {
        /** Files in a folder on this machine. Tests and local runs. On Render the folder is wiped on restart. */
        LOCAL,
        /** Any S3-compatible store: MinIO in development, Cloudflare R2 in production. */
        S3
    }

    /**
     * Where audio files live. Keys are made by the server, never by a user. The S3 secret is masked in toString.
     * localRoot is used by LOCAL; the s3 fields by S3 (endpoint may be empty for AWS itself).
     */
    public record Storage(
            @NotNull StorageType type,
            @NotBlank String localRoot,
            String endpoint,
            String region,
            String bucket,
            String accessKey,
            String secretKey,
            boolean pathStyle) {

        @AssertTrue(message = "app.storage: bucket, region, access-key and secret-key are required when type is S3")
        public boolean isS3Complete() {
            return type != StorageType.S3
                    || (notBlank(bucket) && notBlank(region) && notBlank(accessKey) && notBlank(secretKey));
        }

        private static boolean notBlank(String value) {
            return value != null && !value.isBlank();
        }

        @Override
        public String toString() {
            return "Storage[type=" + type + ", localRoot=" + localRoot + ", endpoint=" + endpoint + ", region="
                    + region + ", bucket=" + bucket + ", accessKey=***, secretKey=***, pathStyle=" + pathStyle + "]";
        }
    }

    /**
     * Sign in with Google. With no clientId the whole feature is off (no OAuth chain, no endpoints), so the app starts
     * and runs without Google configured. frontendBaseUrl is where the browser is sent after the login and the base of
     * the redirect URI registered at Google (built from configuration, never from a request header). The secret is
     * masked in toString.
     */
    public record Google(String clientId, String clientSecret, @NotBlank String frontendBaseUrl) {

        public boolean enabled() {
            return clientId != null && !clientId.isBlank();
        }

        @AssertTrue(message = "app.google.client-secret is required when app.google.client-id is set")
        public boolean isSecretPresent() {
            return !enabled() || (clientSecret != null && !clientSecret.isBlank());
        }

        @Override
        public String toString() {
            return "Google[clientId=" + clientId + ", clientSecret=***, frontendBaseUrl=" + frontendBaseUrl + "]";
        }
    }

    public enum MailProvider {
        /** Nothing is sent. Mails wait in the outbox until a provider is configured. */
        NONE,
        /** SMTP through JavaMailSender. Local development with Mailpit (many hosts block SMTP). */
        SMTP,
        /** Resend over HTTPS. Production. Needs an API key and a verified sender domain. */
        RESEND
    }

    /**
     * Outgoing mail. frontendBaseUrl is the ONLY source of the links inside e-mails (never a request header).
     * cooldownSeconds is the minimum gap between two mails of the same type to the same account (against mail
     * bombing). autoDispatch=false turns off the background sending (tests call the dispatcher themselves).
     * The API key is masked in toString.
     */
    public record Mail(
            @NotNull MailProvider provider,
            @NotBlank String from,
            @NotBlank String frontendBaseUrl,
            String resendApiKey,
            @NotBlank String resendBaseUrl,
            @Min(0) int cooldownSeconds,
            boolean autoDispatch) {

        /** Starting with RESEND and no key must stop the startup, like a missing JWT secret does. */
        @AssertTrue(message = "app.mail.resend-api-key is required when app.mail.provider is resend")
        public boolean isProviderConfigured() {
            return provider != MailProvider.RESEND || (resendApiKey != null && !resendApiKey.isBlank());
        }

        @Override
        public String toString() {
            return "Mail[provider=" + provider + ", from=" + from + ", frontendBaseUrl=" + frontendBaseUrl
                    + ", resendApiKey=***, resendBaseUrl=" + resendBaseUrl + ", cooldownSeconds=" + cooldownSeconds
                    + ", autoDispatch=" + autoDispatch + "]";
        }
    }

    /** Account lock after repeated wrong passwords: maxFailures in a row lock the account for lockMinutes. */
    public record Lockout(@Min(1) @Max(100) int maxFailures, @Min(1) @Max(1440) int lockMinutes) {
    }

    /**
     * Limits on login and register requests, separately for each of the two endpoints. A bucket holds this many
     * requests and refills over a minute. authPerMinute is per client address. globalAuthPerMinute is the total
     * for all addresses together: a backstop that no header can influence (see RateLimitFilter).
     */
    public record RateLimit(@Min(1) int authPerMinute, @Min(1) int globalAuthPerMinute) {
    }

    /**
     * Refresh token settings. graceSeconds is how long a just-used token may be presented again without
     * counting as theft (two browser tabs refreshing at the same moment). cookieSecure must be true in
     * production (HTTPS only); only local development over http://localhost sets it to false.
     */
    public record Refresh(@Min(1) @Max(90) int ttlDays, @Min(0) @Max(120) int graceSeconds, boolean cookieSecure) {
    }

    /** Browser origins allowed to call the API from another site (CORS), e.g. the Vercel frontend. */
    public record Cors(@NotEmpty List<String> allowedOrigins) {
    }

    /** Versions of the documents a user accepts at registration. Change a value when a document changes. */
    public record Legal(@NotBlank String termsVersion, @NotBlank String privacyVersion) {
    }

    /** bcryptStrength is the BCrypt cost: each +1 doubles the time of one password check. */
    public record Security(@Min(4) @Max(15) int bcryptStrength) {
    }

    /**
     * Access token settings. HS256 needs a secret of at least 32 bytes, so a shorter one stops the startup.
     * The record prints its fields in toString, so the secret is masked.
     */
    public record Jwt(
            @NotBlank @Size(min = 32) String secret,
            @NotBlank String issuer,
            @NotBlank String audience,
            @Min(1) @Max(1440) int accessTtlMinutes) {

        @Override
        public String toString() {
            return "Jwt[secret=***, issuer=" + issuer + ", audience=" + audience
                    + ", accessTtlMinutes=" + accessTtlMinutes + "]";
        }
    }
}
