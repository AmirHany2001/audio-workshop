package com.split.storage;

import static org.assertj.core.api.Assertions.assertThat;

import com.split.config.AppProperties;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.CreateBucketRequest;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;

/** The S3 adapter against a real MinIO in Docker (the same image as docker-compose.yml). Also proves the checksum setting. */
class S3StorageServiceMinioTest extends StorageServiceContract {

    private static final String BUCKET = "audio-test";
    private static final String USER = "test-user";
    private static final String PASSWORD = "test-password-123";

    private static final GenericContainer<?> MINIO = new GenericContainer<>("cgr.dev/chainguard/minio:latest")
            .withCommand("server", "/data")
            .withEnv("MINIO_ROOT_USER", USER)
            .withEnv("MINIO_ROOT_PASSWORD", PASSWORD)
            .withExposedPorts(9000)
            .waitingFor(Wait.forHttp("/minio/health/live").forPort(9000));

    private static S3Client client;
    private static S3StorageService service;

    @BeforeAll
    static void start() {
        MINIO.start();
        client = StorageConfig.buildClient(new AppProperties.Storage(AppProperties.StorageType.S3, "unused",
                "http://" + MINIO.getHost() + ":" + MINIO.getMappedPort(9000), "us-east-1", BUCKET, USER, PASSWORD,
                true));
        client.createBucket(CreateBucketRequest.builder().bucket(BUCKET).build());
        service = new S3StorageService(client, BUCKET);
    }

    @AfterAll
    static void stop() {
        if (client != null) {
            client.close();
        }
        MINIO.stop();
    }

    /** What the separation worker does: it has no keys, only the two URLs. */
    @Test
    void presignedUrlsLetAStrangerUploadAndDownloadOneObject() throws Exception {
        AppProperties.Storage settings = new AppProperties.Storage(AppProperties.StorageType.S3, "unused",
                "http://" + MINIO.getHost() + ":" + MINIO.getMappedPort(9000), "us-east-1", BUCKET, USER, PASSWORD, true);
        try (S3Presigner presigner = StorageConfig.buildPresigner(settings);
                HttpClient http = HttpClient.newHttpClient()) {
            S3StorageService presigning = new S3StorageService(client, BUCKET, presigner);
            URI upload = presigning.presignUpload("sep/one/vocals", "audio/mpeg", Duration.ofMinutes(5));
            URI download = presigning.presignDownload("sep/one/vocals", Duration.ofMinutes(5));

            var put = http.send(HttpRequest.newBuilder(upload).header("Content-Type", "audio/mpeg")
                    .PUT(HttpRequest.BodyPublishers.ofString("hello")).build(), HttpResponse.BodyHandlers.discarding());
            var got = http.send(HttpRequest.newBuilder(download).build(), HttpResponse.BodyHandlers.ofString());

            assertThat(put.statusCode()).isEqualTo(200);
            assertThat(got.body()).isEqualTo("hello");
        }
    }

    @Override
    StorageService service() {
        return service;
    }
}
