package io.trino.plugin.mcap;

import com.adobe.testing.s3mock.testcontainers.S3MockContainer;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;
import org.testcontainers.containers.Network;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;

/**
 * S3-compatible server holding the test MCAP files.
 */
public class S3TestContainer extends S3MockContainer {

    public static final String BUCKET = "mcap-test";
    public static final String ACCESS_KEY = "accesskey";
    public static final String SECRET_KEY = "secretkey";

    /** Endpoint for other containers on the same network. */
    public static final String INTERNAL_ENDPOINT = "http://s3:9090";

    public S3TestContainer(Network network) {
        super("4.11.0");
        withInitialBuckets(BUCKET);
        withNetwork(network);
        withNetworkAliases("s3");
    }

    public void uploadTestFiles() throws Exception {
        List<Path> files;
        try (Stream<Path> paths = Files.list(Path.of("src/test/resources/mcap"))) {
            files = paths.toList();
        }
        try (
            S3Client client = S3Client.builder()
                .endpointOverride(URI.create(getHttpEndpoint()))
                .region(Region.US_EAST_1)
                .forcePathStyle(true)
                .credentialsProvider(
                    StaticCredentialsProvider.create(
                        AwsBasicCredentials.create(ACCESS_KEY, SECRET_KEY)
                    )
                )
                .build()
        ) {
            for (Path file : files) {
                client.putObject(
                    request ->
                        request.bucket(BUCKET).key(file.getFileName().toString()),
                    file
                );
            }
        }
    }

    public String getS3Uri(String fileName) {
        return "s3://" + BUCKET + "/" + fileName;
    }
}
