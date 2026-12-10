package com.split.storage;

import com.split.config.AppProperties;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.CreateBucketRequest;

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

    @Override
    StorageService service() {
        return service;
    }
}
