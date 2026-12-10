package com.split.support;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.DynamicPropertyRegistrar;

/**
 * Starts a real PostgreSQL container for tests (@ServiceConnection points the DataSource at it). Tests run with the
 * default "dev" profile, which would also load the dev seed; this config keeps the seed OUT, so ordinary tests start
 * from the same empty schema as production. Dynamic properties have the highest priority, above the profile file.
 */
@TestConfiguration(proxyBeanMethods = false)
@Import(PostgresContainerConfig.class)
public class PostgresTestConfig {

    @Bean
    DynamicPropertyRegistrar withoutDevSeed() {
        return registry -> registry.add("spring.flyway.locations", () -> "classpath:db/migration");
    }
}
