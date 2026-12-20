package com.split.storage;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.core.env.PropertySource;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.io.ClassPathResource;

/**
 * The production container runs as a user that cannot write to the working directory, so the DEFAULT storage folder
 * must be the system temp folder. (A folder under the working directory made the first S1-11 deploy fail at startup.)
 */
class StorageDefaultRootTest {

    @Test
    void theDefaultLocalRootIsUnderTheTempFolderAndWritable() throws Exception {
        StandardEnvironment env = new StandardEnvironment();
        for (PropertySource<?> source : new YamlPropertySourceLoader().load("application",
                new ClassPathResource("application.yml"))) {
            env.getPropertySources().addLast(source);
        }

        String root = env.getProperty("app.storage.local-root");

        assertThat(root).isNotNull().startsWith(System.getProperty("java.io.tmpdir"))
                .endsWith("audio-workshop-storage");
        Path folder = Path.of(root);
        boolean existed = Files.exists(folder);   // a developer's own backend may have stored clips here
        new LocalDiskStorageService(folder);   // creating it must work for an ordinary user
        assertThat(Files.isDirectory(folder)).isTrue();
        if (!existed) {
            Files.deleteIfExists(folder);   // only remove what this test created
        }
    }
}
