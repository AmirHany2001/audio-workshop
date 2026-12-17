package com.split.deploy;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

/**
 * Static checks on the Dockerfile and .dockerignore: the things that go wrong silently (a root container, a floating
 * image tag, a secret baked into an image layer, the secrets file copied into the build context). Whether the image
 * really builds is checked by the "docker" job in CI, which also runs ffmpeg inside it.
 */
class DockerfileTest {

    private static final List<String> DOCKERFILE = lines("Dockerfile");

    private static List<String> lines(String file) {
        try {
            return Files.readAllLines(Path.of(file));
        } catch (IOException e) {
            throw new IllegalStateException(file, e);
        }
    }

    private static List<String> instructions(String name) {
        return DOCKERFILE.stream().map(String::trim).filter(l -> l.toUpperCase().startsWith(name + " ")).toList();
    }

    @Test
    void everyBaseImageHasAnExplicitTagThatIsNotLatest() {
        List<String> from = instructions("FROM");

        assertThat(from).hasSize(2);
        for (String line : from) {
            String image = line.split("\\s+")[1];
            assertThat(image).as(line).contains(":").doesNotEndWith(":latest");
        }
    }

    @Test
    void theRuntimeStageUsesTheJreNotTheJdk() {
        assertThat(instructions("FROM").get(1)).contains("-jre").doesNotContain("-jdk");
    }

    @Test
    void theApplicationDoesNotRunAsRoot() {
        List<String> users = instructions("USER");

        assertThat(users).isNotEmpty();
        String last = users.get(users.size() - 1);
        assertThat(last).doesNotContain("root").doesNotMatch("(?i)USER\\s+0(:.*)?");
        assertThat(DOCKERFILE.indexOf(DOCKERFILE.stream().filter(l -> l.trim().equals(last)).findFirst().orElseThrow()))
                .as("USER comes before ENTRYPOINT").isLessThan(DOCKERFILE.indexOf(
                        DOCKERFILE.stream().filter(l -> l.trim().startsWith("ENTRYPOINT")).findFirst().orElseThrow()));
    }

    @Test
    void ffmpegIsInstalledInTheRuntimeImageAndTheAptCacheIsRemoved() {
        String text = String.join("\n", DOCKERFILE);

        assertThat(text).contains("apt-get install").contains("ffmpeg").contains("--no-install-recommends")
                .contains("rm -rf /var/lib/apt/lists/*");
    }

    @Test
    void noSecretIsWrittenIntoTheImage() {
        Pattern secretName = Pattern.compile("(?i)(PASSWORD|SECRET|TOKEN|API_?KEY|ACCESS_?KEY|PRIVATE)");

        for (String line : DOCKERFILE) {
            String t = line.trim();
            if (t.toUpperCase().startsWith("ENV ") || t.toUpperCase().startsWith("ARG ")) {
                assertThat(secretName.matcher(t).find()).as("a secret name in: " + t).isFalse();
            }
        }
    }

    @Test
    void theStartCommandIsInExecFormSoSignalsReachJava() {
        List<String> entry = instructions("ENTRYPOINT");

        assertThat(entry).hasSize(1);
        assertThat(entry.get(0)).startsWith("ENTRYPOINT [").doesNotContain("sh -c");
    }

    @Test
    void thePortMatchesTheServerPortAndTheHeapIsBoundedForASmallHost() {
        assertThat(instructions("EXPOSE")).containsExactly("EXPOSE 8080");
        assertThat(String.join("\n", DOCKERFILE)).contains("MaxRAMPercentage").contains("ExitOnOutOfMemoryError");
    }

    @Test
    void theJarIsBuiltInsideTheImageFromTheCopiedSources() {
        // The jar is built from the copied sources with the project's own wrapper, not from a developer's machine.
        assertThat(String.join("\n", DOCKERFILE)).contains("./mvnw").contains("COPY src src")
                .contains("COPY --from=build");
    }

    @Test
    void theSecretsFileAndTheGitFolderNeverEnterTheBuildContext() {
        List<String> ignore = lines(".dockerignore").stream().map(String::trim).toList();

        assertThat(ignore).contains(".env", ".git", "target");
    }
}
