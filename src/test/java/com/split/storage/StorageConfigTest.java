package com.split.storage;

import static org.assertj.core.api.Assertions.assertThat;

import com.split.config.AppProperties;
import com.split.config.AppProperties.Storage;
import com.split.config.AppProperties.StorageType;
import com.split.support.PostgresTestConfig;
import jakarta.validation.Validation;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;

@SpringBootTest
@Import(PostgresTestConfig.class)
class StorageConfigTest {

    @Autowired
    StorageService storage;

    @Test
    void theDefaultAdapterIsTheLocalFolder() {
        assertThat(storage).isInstanceOf(LocalDiskStorageService.class);
    }

    @Test
    void s3NeedsItsSettingsAndSecretsAreMasked() {
        var validator = Validation.buildDefaultValidatorFactory().getValidator();
        Storage incomplete = new Storage(StorageType.S3, "data", "http://x", "auto", "", "", "", true);
        Storage complete = new Storage(StorageType.S3, "data", "http://x", "auto", "b", "AKIA-SECRET", "S3CR3T", true);
        Storage local = new Storage(StorageType.LOCAL, "data", "", "", "", "", "", true);

        assertThat(validator.validate(incomplete)).hasSize(1);
        assertThat(validator.validate(complete)).isEmpty();
        assertThat(validator.validate(local)).isEmpty();
        assertThat(complete.toString()).doesNotContain("AKIA-SECRET").doesNotContain("S3CR3T");
    }
}
