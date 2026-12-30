package com.split.storage;

import software.amazon.awssdk.services.s3.S3Configuration;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;
import com.split.config.AppProperties;
import java.net.URI;
import java.nio.file.Path;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.core.checksums.RequestChecksumCalculation;
import software.amazon.awssdk.core.checksums.ResponseChecksumValidation;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.S3ClientBuilder;

/** Picks the storage adapter from app.storage.type. Only the chosen one exists as a bean. */
@Configuration(proxyBeanMethods = false)
class StorageConfig {

    @Bean
    @ConditionalOnProperty(prefix = "app.storage", name = "type", havingValue = "local")
    StorageService localStorage(AppProperties properties) {
        return new LocalDiskStorageService(Path.of(properties.storage().localRoot()));
    }

    @Bean(destroyMethod = "close")
    @ConditionalOnProperty(prefix = "app.storage", name = "type", havingValue = "s3")
    S3Client s3Client(AppProperties properties) {
        return buildClient(properties.storage());
    }

    @Bean
    @ConditionalOnProperty(prefix = "app.storage", name = "type", havingValue = "s3")
    StorageService s3Storage(S3Client client, S3Presigner presigner, AppProperties properties) {
        return new S3StorageService(client, properties.storage().bucket(), presigner);
    }

    @Bean(destroyMethod = "close")
    @ConditionalOnProperty(prefix = "app.storage", name = "type", havingValue = "s3")
    S3Presigner s3Presigner(AppProperties properties) {
        return buildPresigner(properties.storage());
    }

    static S3Presigner buildPresigner(AppProperties.Storage storage) {
        S3Presigner.Builder builder = S3Presigner.builder()
                .region(Region.of(storage.region()))
                .credentialsProvider(StaticCredentialsProvider.create(
                        AwsBasicCredentials.create(storage.accessKey(), storage.secretKey())))
                .serviceConfiguration(S3Configuration.builder().pathStyleAccessEnabled(storage.pathStyle()).build());
        if (storage.endpoint() != null && !storage.endpoint().isBlank()) {
            builder.endpointOverride(URI.create(storage.endpoint()));
        }
        return builder.build();
    }

    static S3Client buildClient(AppProperties.Storage storage) {
        S3ClientBuilder builder = S3Client.builder()
                .region(Region.of(storage.region()))
                .credentialsProvider(StaticCredentialsProvider.create(
                        AwsBasicCredentials.create(storage.accessKey(), storage.secretKey())))
                .forcePathStyle(storage.pathStyle())
                // Newer SDK versions add checksum headers to every request; MinIO and some R2 setups reject or
                // mishandle them. "When required" sends them only where the S3 API demands one.
                .requestChecksumCalculation(RequestChecksumCalculation.WHEN_REQUIRED)
                .responseChecksumValidation(ResponseChecksumValidation.WHEN_REQUIRED);
        if (storage.endpoint() != null && !storage.endpoint().isBlank()) {
            builder.endpointOverride(URI.create(storage.endpoint()));
        }
        return builder.build();
    }
}
