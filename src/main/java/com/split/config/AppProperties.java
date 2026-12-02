package com.split.config;

import jakarta.validation.constraints.Min;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/** Settings under the "app" prefix. The app refuses to start if a value is missing or invalid. */
@Validated
@ConfigurationProperties(prefix = "app")
public record AppProperties(@Min(1) int maxClips) {
}
