package com.split.storage;

import java.net.URI;
import java.time.Duration;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;
import java.io.InputStream;
import java.nio.file.Path;
import software.amazon.awssdk.core.exception.SdkException;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.DeleteObjectRequest;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import software.amazon.awssdk.services.s3.model.HeadObjectRequest;
import software.amazon.awssdk.services.s3.model.NoSuchKeyException;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;
import software.amazon.awssdk.services.s3.model.S3Exception;

/** Any S3-compatible store (MinIO, Cloudflare R2, AWS). Uploads read from a file, so no object sits in memory. */
class S3StorageService implements StorageService {

    private static final int NOT_FOUND = 404;
    private static final int RANGE_NOT_SATISFIABLE = 416;

    private final S3Client client;
    private final String bucket;

    private final S3Presigner presigner;

    S3StorageService(S3Client client, String bucket) {
        this(client, bucket, null);
    }

    S3StorageService(S3Client client, String bucket, S3Presigner presigner) {
        this.client = client;
        this.bucket = bucket;
        this.presigner = presigner;
    }

    @Override
    public boolean canPresign() {
        return presigner != null;
    }

    @Override
    public URI presignDownload(String key, Duration validFor) {
        StorageKeys.require(key);
        requirePresigner();
        return URI.create(presigner.presignGetObject(request -> request.signatureDuration(validFor)
                .getObjectRequest(object -> object.bucket(bucket).key(key))).url().toString());
    }

    @Override
    public URI presignUpload(String key, String contentType, Duration validFor) {
        StorageKeys.require(key);
        requirePresigner();
        return URI.create(presigner.presignPutObject(request -> request.signatureDuration(validFor)
                .putObjectRequest(object -> object.bucket(bucket).key(key).contentType(contentType))).url().toString());
    }

    private void requirePresigner() {
        if (presigner == null) {
            throw new UnsupportedOperationException("This storage cannot presign");
        }
    }

    @Override
    public void put(String key, Path file, String contentType) {
        StorageKeys.require(key);
        try {
            client.putObject(PutObjectRequest.builder().bucket(bucket).key(key).contentType(contentType).build(),
                    RequestBody.fromFile(file));
        } catch (SdkException e) {
            throw new StorageException("Could not store the object", e);
        }
    }

    @Override
    public InputStream open(String key) {
        return get(key, null);
    }

    @Override
    public InputStream openRange(String key, long offset, long length) {
        LocalDiskStorageService.requireRange(offset, length);
        return get(key, "bytes=" + offset + "-" + (offset + length - 1));
    }

    private InputStream get(String key, String range) {
        StorageKeys.require(key);
        try {
            GetObjectRequest.Builder request = GetObjectRequest.builder().bucket(bucket).key(key);
            if (range != null) {
                request.range(range);
            }
            return client.getObject(request.build());
        } catch (NoSuchKeyException e) {
            throw new StorageNotFoundException(key);
        } catch (S3Exception e) {
            if (e.statusCode() == NOT_FOUND) {
                throw new StorageNotFoundException(key);
            }
            if (e.statusCode() == RANGE_NOT_SATISFIABLE) {
                throw new StorageException("Range not satisfiable", e);
            }
            throw new StorageException("Could not read the object", e);
        } catch (SdkException e) {
            throw new StorageException("Could not read the object", e);
        }
    }

    @Override
    public void delete(String key) {
        StorageKeys.require(key);
        try {
            // S3 answers success for a key that is not there, which is the behaviour we promise.
            client.deleteObject(DeleteObjectRequest.builder().bucket(bucket).key(key).build());
        } catch (SdkException e) {
            throw new StorageException("Could not delete the object", e);
        }
    }

    @Override
    public boolean exists(String key) {
        StorageKeys.require(key);
        try {
            client.headObject(HeadObjectRequest.builder().bucket(bucket).key(key).build());
            return true;
        } catch (NoSuchKeyException e) {
            return false;
        } catch (S3Exception e) {
            if (e.statusCode() == NOT_FOUND) {
                return false;
            }
            throw new StorageException("Could not check the object", e);
        } catch (SdkException e) {
            throw new StorageException("Could not check the object", e);
        }
    }
}
