package codes.fsk.ask.storage;

import java.io.InputStream;
import java.net.URI;
import java.time.Duration;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.core.ResponseInputStream;
import software.amazon.awssdk.core.checksums.RequestChecksumCalculation;
import software.amazon.awssdk.core.checksums.ResponseChecksumValidation;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.http.apache.ApacheHttpClient;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.S3Configuration;
import software.amazon.awssdk.services.s3.model.CopyObjectRequest;
import software.amazon.awssdk.services.s3.model.DeleteObjectRequest;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import software.amazon.awssdk.services.s3.model.GetObjectResponse;
import software.amazon.awssdk.services.s3.model.HeadObjectRequest;
import software.amazon.awssdk.services.s3.model.HeadObjectResponse;
import software.amazon.awssdk.services.s3.model.NoSuchKeyException;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;
import software.amazon.awssdk.services.s3.model.S3Exception;

public class R2StorageService implements StorageService, AutoCloseable {

    private final S3Client client;
    private final String bucket;

    public R2StorageService(StorageProperties properties) {
        this.bucket = properties.bucket();
        String endpoint = properties.endpoint();
        if (endpoint == null || endpoint.isBlank()) {
            endpoint = "https://" + properties.accountId() + ".r2.cloudflarestorage.com";
        }
        String region = properties.region();
        if (region == null || region.isBlank()) {
            region = "auto";
        }
        AwsBasicCredentials credentials = AwsBasicCredentials.create(
                properties.accessKeyId(), properties.secretAccessKey());
        ApacheHttpClient.Builder httpClient = ApacheHttpClient.builder()
                .connectionTimeout(Duration.ofSeconds(5))
                .socketTimeout(Duration.ofSeconds(20))
                .connectionAcquisitionTimeout(Duration.ofSeconds(5))
                .maxConnections(50);
        S3Configuration serviceConfiguration = S3Configuration.builder()
                .pathStyleAccessEnabled(true)
                .chunkedEncodingEnabled(false)
                .build();
        this.client = S3Client.builder()
                .endpointOverride(URI.create(endpoint))
                .credentialsProvider(StaticCredentialsProvider.create(credentials))
                .region(Region.of(region))
                .httpClientBuilder(httpClient)
                .serviceConfiguration(serviceConfiguration)
                .requestChecksumCalculation(RequestChecksumCalculation.WHEN_REQUIRED)
                .responseChecksumValidation(ResponseChecksumValidation.WHEN_REQUIRED)
                .overrideConfiguration(config -> config
                        .apiCallTimeout(Duration.ofSeconds(30))
                        .apiCallAttemptTimeout(Duration.ofSeconds(15)))
                .build();
    }

    @Override
    public String type() {
        return "r2";
    }

    @Override
    public void upload(String key, byte[] content, String contentType) {
        requireKey(key);
        try {
            PutObjectRequest request = PutObjectRequest.builder()
                    .bucket(bucket)
                    .key(key)
                    .contentType(contentType)
                    .contentLength((long) content.length)
                    .build();
            client.putObject(request, RequestBody.fromBytes(content));
        } catch (RuntimeException ex) {
            throw failure("Nesne yüklenemedi.", ex);
        }
    }

    @Override
    public StoredObject download(String key) {
        requireKey(key);
        try {
            GetObjectRequest request = GetObjectRequest.builder().bucket(bucket).key(key).build();
            ResponseInputStream<GetObjectResponse> response = client.getObject(request);
            GetObjectResponse details = response.response();
            String contentType = details.contentType() == null ? "image/webp" : details.contentType();
            long length = details.contentLength() == null ? -1 : details.contentLength();
            InputStream content = response;
            return new StoredObject(content, length, contentType, details.eTag());
        } catch (RuntimeException ex) {
            throw failure("Nesne okunamadı.", ex);
        }
    }

    @Override
    public void delete(String key) {
        requireKey(key);
        try {
            DeleteObjectRequest request = DeleteObjectRequest.builder().bucket(bucket).key(key).build();
            client.deleteObject(request);
        } catch (RuntimeException ex) {
            throw failure("Nesne silinemedi.", ex);
        }
    }

    @Override
    public void copy(String sourceKey, String targetKey) {
        requireKey(sourceKey);
        requireKey(targetKey);
        try {
            CopyObjectRequest request = CopyObjectRequest.builder()
                    .sourceBucket(bucket)
                    .sourceKey(sourceKey)
                    .destinationBucket(bucket)
                    .destinationKey(targetKey)
                    .build();
            client.copyObject(request);
        } catch (RuntimeException ex) {
            throw failure("Nesne kopyalanamadı.", ex);
        }
    }

    @Override
    public ObjectMetadata metadata(String key) {
        requireKey(key);
        try {
            HeadObjectRequest request = HeadObjectRequest.builder().bucket(bucket).key(key).build();
            HeadObjectResponse response = client.headObject(request);
            long length = response.contentLength() == null ? -1 : response.contentLength();
            return new ObjectMetadata(length, response.contentType(), response.eTag(), response.lastModified());
        } catch (RuntimeException ex) {
            throw failure("Nesne bilgisi okunamadı.", ex);
        }
    }

    @Override
    public void close() {
        client.close();
    }

    private static void requireKey(String key) {
        if (!StorageKeys.validAvatarKey(key)) {
            throw new StorageException("Geçersiz nesne anahtarı.", false, null);
        }
    }

    private static StorageException failure(String message, RuntimeException ex) {
        boolean missing = ex instanceof NoSuchKeyException
                || (ex instanceof S3Exception s3 && s3.statusCode() == 404);
        return new StorageException(message, missing, ex);
    }
}
