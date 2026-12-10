package com.split.storage;

import com.split.config.AppProperties;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import software.amazon.awssdk.services.s3.S3Client;

/**
 * The same contract against the REAL Cloudflare R2. It is skipped unless these environment variables are set (by the
 * author, on the author's machine; they are never committed and CI does not have them):
 * R2_TEST_ENDPOINT (https://&lt;account-id&gt;.r2.cloudflarestorage.com), R2_TEST_BUCKET, R2_TEST_ACCESS_KEY,
 * R2_TEST_SECRET_KEY. It only writes under "contract-test/" and deletes what it creates.
 */
@EnabledIfEnvironmentVariable(named = "R2_TEST_BUCKET", matches = ".+")
class S3StorageServiceR2Test extends StorageServiceContract {

    private static S3Client client;
    private static S3StorageService service;

    @BeforeAll
    static void connect() {
        String bucket = System.getenv("R2_TEST_BUCKET");
        client = StorageConfig.buildClient(new AppProperties.Storage(AppProperties.StorageType.S3, "unused",
                System.getenv("R2_TEST_ENDPOINT"), "auto", bucket, System.getenv("R2_TEST_ACCESS_KEY"),
                System.getenv("R2_TEST_SECRET_KEY"), true));
        service = new S3StorageService(client, bucket);
    }

    @AfterAll
    static void close() {
        if (client != null) {
            client.close();
        }
    }

    @Override
    StorageService service() {
        return service;
    }
}
