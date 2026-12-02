package com.split;

import com.split.support.PostgresTestConfig;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;

/** The whole application starts against a real PostgreSQL: migrations run and the schema validates. */
@SpringBootTest
@Import(PostgresTestConfig.class)
class AudioWorkshopApplicationTests {

    @Test
    void contextLoads() {
    }
}
