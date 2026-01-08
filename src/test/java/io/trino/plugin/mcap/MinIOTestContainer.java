package io.trino.plugin.mcap;

import io.minio.BucketExistsArgs;
import io.minio.MakeBucketArgs;
import io.minio.MinioClient;
import io.minio.UploadObjectArgs;
import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import org.testcontainers.containers.MinIOContainer;
import org.testcontainers.containers.Network;

/**
 * MinIO TestContainer wrapper with helper methods for MCAP testing.
 */
public class MinIOTestContainer extends MinIOContainer {

    public static final String DEFAULT_BUCKET = "mcap-test";
    public static final String DEFAULT_USER = "minioadmin";
    public static final String DEFAULT_PASSWORD = "minioadmin123";

    private static final String MINIO_IMAGE =
        "minio/minio:RELEASE.2023-09-04T19-57-37Z";

    public MinIOTestContainer() {
        super(MINIO_IMAGE);
        withUserName(DEFAULT_USER);
        withPassword(DEFAULT_PASSWORD);
    }

    /**
     * Override to return correct type for fluent API.
     */
    @Override
    public MinIOTestContainer withNetwork(Network network) {
        super.withNetwork(network);
        return this;
    }

    /**
     * Override to return correct type for fluent API.
     */
    @Override
    public MinIOTestContainer withNetworkAliases(String... aliases) {
        super.withNetworkAliases(aliases);
        return this;
    }

    /**
     * Creates a MinIO client configured for this container.
     */
    public MinioClient createClient() {
        return MinioClient.builder()
            .endpoint(getS3URL())
            .credentials(getUserName(), getPassword())
            .build();
    }

    /**
     * Creates the default test bucket if it doesn't exist.
     */
    public void createTestBucket() {
        try {
            MinioClient client = createClient();
            if (
                !client.bucketExists(
                    BucketExistsArgs.builder().bucket(DEFAULT_BUCKET).build()
                )
            ) {
                client.makeBucket(
                    MakeBucketArgs.builder().bucket(DEFAULT_BUCKET).build()
                );
            }
        } catch (Exception e) {
            throw new RuntimeException("Failed to create test bucket", e);
        }
    }

    /**
     * Uploads all MCAP files from src/test/resources/mcap/ to the test bucket.
     */
    public void uploadTestFiles() {
        createTestBucket();

        Path testDir = Paths.get("src/test/resources/mcap");
        if (!Files.exists(testDir)) {
            throw new RuntimeException(
                "Test MCAP directory not found: " + testDir
            );
        }

        try (
            DirectoryStream<Path> stream = Files.newDirectoryStream(
                testDir,
                "*.mcap"
            )
        ) {
            MinioClient client = createClient();
            for (Path file : stream) {
                String objectName = file.getFileName().toString();
                client.uploadObject(
                    UploadObjectArgs.builder()
                        .bucket(DEFAULT_BUCKET)
                        .object(objectName)
                        .filename(file.toAbsolutePath().toString())
                        .build()
                );
            }
        } catch (IOException e) {
            throw new RuntimeException("Failed to list test MCAP files", e);
        } catch (Exception e) {
            throw new RuntimeException(
                "Failed to upload test files to MinIO",
                e
            );
        }
    }

    /**
     * Gets the S3 URI for a file in the test bucket.
     *
     * @param filename The filename (e.g., "minimal.mcap")
     * @return The S3 URI (e.g., "s3://mcap-test/minimal.mcap")
     */
    public String getS3Uri(String filename) {
        return "s3://" + DEFAULT_BUCKET + "/" + filename;
    }

    /**
     * Gets S3 configuration properties for catalog configuration.
     */
    public java.util.Map<String, String> getS3ConfigProperties() {
        return java.util.Map.of(
            "mcap.s3.endpoint",
            getS3URL(),
            "mcap.s3.access-key",
            getUserName(),
            "mcap.s3.secret-key",
            getPassword(),
            "mcap.s3.path-style-access",
            "true",
            "mcap.s3.region",
            "us-east-1"
        );
    }
}
