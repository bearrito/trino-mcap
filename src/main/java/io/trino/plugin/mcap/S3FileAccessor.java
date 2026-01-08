package io.trino.plugin.mcap;

import static java.util.Objects.requireNonNull;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.DefaultCredentialsProvider;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.S3ClientBuilder;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import software.amazon.awssdk.services.s3.model.HeadObjectRequest;
import software.amazon.awssdk.services.s3.model.HeadObjectResponse;
import software.amazon.awssdk.services.s3.model.NoSuchKeyException;
import software.amazon.awssdk.services.s3.model.S3Exception;

/**
 * FileAccessor implementation for S3-compatible object storage.
 * Supports AWS S3, MinIO, and other S3-compatible services.
 *
 * Uses lazy initialization to defer S3Client creation until first use,
 * allowing connector initialization to complete even if S3 endpoint is temporarily unavailable.
 */
public class S3FileAccessor implements FileAccessor {

    private final S3FileAccessorConfig config;
    private volatile S3Client s3Client;

    public S3FileAccessor(S3FileAccessorConfig config) {
        this.config = requireNonNull(config, "config is null");
        // Don't create S3Client yet - defer until first use
    }

    // Package-private constructor for testing with mock client
    S3FileAccessor(S3Client s3Client) {
        this.config = null;
        this.s3Client = requireNonNull(s3Client, "s3Client is null");
    }

    /**
     * Gets the S3Client, creating it lazily on first access.
     * Uses double-checked locking for thread-safe lazy initialization.
     */
    private S3Client getClient() {
        if (s3Client == null) {
            synchronized (this) {
                if (s3Client == null) {
                    s3Client = createS3Client(config);
                }
            }
        }
        return s3Client;
    }

    private static S3Client createS3Client(S3FileAccessorConfig config) {
        S3ClientBuilder builder = S3Client.builder().region(
            Region.of(config.getRegion())
        );

        // Set custom endpoint (for MinIO or other S3-compatible services)
        if (config.getEndpoint() != null) {
            builder.endpointOverride(URI.create(config.getEndpoint()));
        }

        // Use path-style access (required for MinIO)
        if (config.isPathStyleAccess()) {
            builder.forcePathStyle(true);
        }

        // Configure credentials
        if (config.hasCredentials()) {
            builder.credentialsProvider(
                StaticCredentialsProvider.create(
                    AwsBasicCredentials.create(
                        config.getAccessKey().orElseThrow(),
                        config.getSecretKey().orElseThrow()
                    )
                )
            );
        } else {
            // Use default credential chain (IAM roles, env vars, credential files)
            builder.credentialsProvider(DefaultCredentialsProvider.create());
        }

        return builder.build();
    }

    @Override
    public InputStream openFile(String path) throws IOException {
        S3Location location = parseS3Uri(path);

        try {
            GetObjectRequest request = GetObjectRequest.builder()
                .bucket(location.bucket())
                .key(location.key())
                .build();

            return getClient().getObject(request);
        } catch (NoSuchKeyException e) {
            throw new McapException("S3 file not found: " + path, e);
        } catch (S3Exception e) {
            throw new McapException(
                "Failed to open S3 file: " + path + " - " + e.getMessage(),
                e
            );
        }
    }

    @Override
    public long getFileSize(String path) throws IOException {
        S3Location location = parseS3Uri(path);

        try {
            HeadObjectRequest request = HeadObjectRequest.builder()
                .bucket(location.bucket())
                .key(location.key())
                .build();

            HeadObjectResponse response = getClient().headObject(request);
            return response.contentLength();
        } catch (NoSuchKeyException e) {
            throw new McapException("S3 file not found: " + path, e);
        } catch (S3Exception e) {
            throw new McapException(
                "Failed to get S3 file size: " + path + " - " + e.getMessage(),
                e
            );
        }
    }

    @Override
    public boolean exists(String path) {
        try {
            S3Location location = parseS3Uri(path);

            HeadObjectRequest request = HeadObjectRequest.builder()
                .bucket(location.bucket())
                .key(location.key())
                .build();

            getClient().headObject(request);
            return true;
        } catch (NoSuchKeyException e) {
            return false;
        } catch (Exception e) {
            return false;
        }
    }

    /**
     * Parses an S3 URI into bucket and key components.
     *
     * @param uri The S3 URI (e.g., "s3://bucket/path/to/file.mcap")
     * @return S3Location containing bucket and key
     * @throws McapException if the URI is invalid
     */
    static S3Location parseS3Uri(String uri) {
        if (uri == null || uri.isBlank()) {
            throw new McapException("S3 URI is null or empty");
        }

        if (!uri.startsWith("s3://")) {
            throw new McapException(
                "Invalid S3 URI (must start with s3://): " + uri
            );
        }

        String pathPart = uri.substring(5); // Remove "s3://"

        if (pathPart.isEmpty() || pathPart.equals("/")) {
            throw new McapException("Invalid S3 URI (missing bucket): " + uri);
        }

        int slashIndex = pathPart.indexOf('/');
        if (slashIndex == -1) {
            throw new McapException("Invalid S3 URI (missing key): " + uri);
        }

        String bucket = pathPart.substring(0, slashIndex);
        String key = pathPart.substring(slashIndex + 1);

        if (bucket.isEmpty()) {
            throw new McapException("Invalid S3 URI (empty bucket): " + uri);
        }

        if (key.isEmpty()) {
            throw new McapException("Invalid S3 URI (empty key): " + uri);
        }

        return new S3Location(bucket, key);
    }

    /**
     * Represents an S3 location with bucket and key.
     */
    record S3Location(String bucket, String key) {}
}
