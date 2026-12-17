package io.trino.plugin.mcap;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.adobe.testing.s3mock.testcontainers.S3MockContainer;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Duration;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.BindMode;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.Network;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.images.builder.Transferable;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;
import org.testcontainers.utility.MountableFile;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;

/**
 * Runs SQL against a real Trino server with the packaged plugin
 * (target/trino-mcap-plugin) installed. S3Mock and fake-gcs-server each hold
 * copies of the test MCAP files. Run {@code mvn package} first.
 *
 * <p>The server has two catalogs: {@code mcap} reads local files under
 * /test/mcap, S3 and GCS, and {@code mcap_local} reads only local files. Trino's log
 * is not echoed; {@code trino.getLogs()} returns it when diagnosing a failure.
 */
@Testcontainers
class TestMcapQueriesIT
{
    private static final Path FIXTURES = Path.of("src/test/resources/mcap");
    private static final String LOCAL_DIR = "/test/mcap/";
    private static final String BUCKET = "mcap-test";
    private static final String ACCESS_KEY = "accesskey";
    private static final String SECRET_KEY = "secretkey";
    private static final int TRINO_PORT = 8080;

    private static final Network network = Network.newNetwork();

    @Container
    private static final S3MockContainer s3 = new S3MockContainer("4.11.0")
            .withInitialBuckets(BUCKET)
            .withNetwork(network)
            .withNetworkAliases("s3");

    // fake-gcs-server creates a bucket for each directory under /data at startup.
    // Trino's APPLICATION_DEFAULT auth falls back to no credentials, which it accepts.
    @Container
    private static final GenericContainer<?> gcs = new GenericContainer<>(DockerImageName.parse("fsouza/fake-gcs-server:1.56.1"))
            .withNetwork(network)
            .withNetworkAliases("gcs")
            .withExposedPorts(4443)
            .withCommand("-scheme", "http", "-port", "4443", "-public-host", "gcs:4443", "-external-url", "http://gcs:4443")
            .withCopyFileToContainer(MountableFile.forHostPath(FIXTURES.toAbsolutePath()), "/data/" + BUCKET)
            .waitingFor(Wait.forHttp("/storage/v1/b").forPort(4443));

    @Container
    private static final GenericContainer<?> trino = new GenericContainer<>(DockerImageName.parse("trinodb/trino:479"))
            .withNetwork(network)
            .withExposedPorts(TRINO_PORT)
            .withFileSystemBind(Path.of("target/trino-mcap-plugin").toAbsolutePath().toString(), "/usr/lib/trino/plugin/mcap", BindMode.READ_ONLY)
            .withFileSystemBind(FIXTURES.toAbsolutePath().toString(), LOCAL_DIR, BindMode.READ_ONLY)
            .withCopyToContainer(Transferable.of("""
                    connector.name=mcap
                    fs.native-local.enabled=true
                    local.location=/test/mcap
                    fs.native-s3.enabled=true
                    s3.endpoint=http://s3:9090
                    s3.aws-access-key=%s
                    s3.aws-secret-key=%s
                    s3.path-style-access=true
                    s3.region=us-east-1
                    fs.native-gcs.enabled=true
                    gcs.endpoint=http://gcs:4443
                    gcs.auth-type=APPLICATION_DEFAULT
                    """.formatted(ACCESS_KEY, SECRET_KEY)), "/etc/trino/catalog/mcap.properties")
            .withCopyToContainer(Transferable.of("""
                    connector.name=mcap
                    fs.native-local.enabled=true
                    local.location=/test/mcap
                    """), "/etc/trino/catalog/mcap_local.properties")
            .waitingFor(Wait.forLogMessage(".*SERVER STARTED.*", 1).withStartupTimeout(Duration.ofMinutes(5)))
            .dependsOn(s3, gcs);

    @BeforeAll
    static void uploadFixtures()
            throws Exception
    {
        try (S3Client client = S3Client.builder()
                .endpointOverride(URI.create(s3.getHttpEndpoint()))
                .region(Region.US_EAST_1)
                .forcePathStyle(true)
                .credentialsProvider(StaticCredentialsProvider.create(AwsBasicCredentials.create(ACCESS_KEY, SECRET_KEY)))
                .build();
                Stream<Path> files = Files.list(FIXTURES)) {
            for (Path file : files.toList()) {
                client.putObject(request -> request.bucket(BUCKET).key(file.getFileName().toString()), file);
            }
        }
    }

    @Test
    void testLocalFiles()
            throws Exception
    {
        assertFixtures(LOCAL_DIR);
    }

    @Test
    void testS3Files()
            throws Exception
    {
        assertFixtures("s3://" + BUCKET + "/");
    }

    @Test
    void testGcsFiles()
            throws Exception
    {
        assertFixtures("gs://" + BUCKET + "/");
    }

    @Test
    void testFileUri()
            throws Exception
    {
        assertThat(queryRow("mcap", "file:///test/mcap/minimal.mcap").filePath()).isEqualTo("file:///test/mcap/minimal.mcap");
    }

    @Test
    void testFunctionResolvesInSystemSchema()
            throws Exception
    {
        for (String name : List.of("system.mcap_metadata", "mcap.system.mcap_metadata")) {
            try (Connection connection = connect("mcap");
                    Statement statement = connection.createStatement();
                    ResultSet rs = statement.executeQuery("SELECT file_path FROM TABLE(%s(PATH => '/test/mcap/minimal.mcap'))".formatted(name))) {
                assertThat(rs.next()).as(name).isTrue();
                assertThat(rs.getString("file_path")).isEqualTo("/test/mcap/minimal.mcap");
            }
        }
    }

    @Test
    void testFileNotFound()
    {
        assertQueryFails("mcap", "/test/mcap/nonexistent.mcap", "File not found: /test/mcap/nonexistent.mcap");
        assertQueryFails("mcap", "s3://" + BUCKET + "/nonexistent.mcap", "File not found: s3://" + BUCKET + "/nonexistent.mcap");
        assertQueryFails("mcap", "gs://" + BUCKET + "/nonexistent.mcap", "File not found: gs://" + BUCKET + "/nonexistent.mcap");
        assertQueryFails("mcap", "gs://no-such-bucket/minimal.mcap", "File not found: gs://no-such-bucket/minimal.mcap");
    }

    @Test
    void testInvalidMcapFile()
    {
        assertQueryFails("mcap", "/test/mcap/invalid-magic.mcap", "Invalid MCAP");
    }

    @Test
    void testUnreadableLocations()
    {
        assertQueryFails("mcap_local", "/etc/passwd", "outside local.location");
        assertQueryFails("mcap_local", "s3://" + BUCKET + "/minimal.mcap", "fs.native-s3.enabled=true");
        assertQueryFails("mcap_local", "gs://" + BUCKET + "/minimal.mcap", "fs.native-gcs.enabled=true");
    }

    private static void assertFixtures(String prefix)
            throws Exception
    {
        Row minimal = queryRow("mcap", prefix + "minimal.mcap");
        assertThat(minimal.filePath()).isEqualTo(prefix + "minimal.mcap");
        assertThat(minimal.fileSizeBytes()).isEqualTo(Files.size(FIXTURES.resolve("minimal.mcap")));
        assertThat(minimal.channels()).isEmpty();
        assertThat(minimal.metadata()).isEmpty();

        assertThat(queryRow("mcap", prefix + "metadata-only.mcap").metadata())
                .isEqualTo(Map.of("robot_info", Map.of("robot_id", "R2D2", "version", "1.0.0", "location", "warehouse_floor_2")));

        Map<String, Map<String, String>> multiple = queryRow("mcap", prefix + "metadata-multiple.mcap").metadata();
        assertThat(multiple).containsOnlyKeys("robot_info", "session_info", "hardware_config");
        assertThat(multiple.get("robot_info")).containsEntry("robot_id", "C3PO");
        assertThat(multiple.get("session_info")).containsEntry("session_id", "session_12345");
        assertThat(multiple.get("hardware_config")).containsEntry("sensor_count", "5");

        Row single = queryRow("mcap", prefix + "single-channel.mcap");
        assertThat(single.channels()).containsExactly("/sensors/temperature json sensor_msgs/Temperature");
        assertThat(single.messageCount()).isEqualTo(5);
        assertThat(single.startTimeNs()).isPositive();
        assertThat(single.endTimeNs()).isGreaterThan(single.startTimeNs());

        Row multi = queryRow("mcap", prefix + "multi-channel.mcap");
        assertThat(multi.channels())
                .extracting(channel -> channel.split(" ")[0])
                .containsExactlyInAnyOrder("/sensors/temperature", "/robot/position", "/robot/status");
        assertThat(multi.messageCount()).isPositive();
        assertThat(multi.metadata().get("recording_info")).containsEntry("robot_id", "BB8");
    }

    private record Row(
            String filePath,
            long fileSizeBytes,
            Long messageCount,
            Long startTimeNs,
            Long endTimeNs,
            List<String> channels,
            Map<String, Map<String, String>> metadata) {}

    @SuppressWarnings("unchecked")
    private static Row queryRow(String catalog, String path)
            throws SQLException
    {
        // Each channel is rendered as "topic encoding schema_name"
        String sql = """
                SELECT file_path, file_size_bytes, message_count, start_time_ns, end_time_ns,
                    transform(channels, c -> concat_ws(' ', c.topic, c.message_encoding, c.schema_name)) AS channels,
                    metadata
                FROM TABLE(system.mcap_metadata(PATH => '%s'))
                """.formatted(path);
        try (Connection connection = connect(catalog);
                Statement statement = connection.createStatement();
                ResultSet rs = statement.executeQuery(sql)) {
            assertThat(rs.next()).isTrue();
            Row row = new Row(
                    rs.getString("file_path"),
                    rs.getLong("file_size_bytes"),
                    rs.getObject("message_count", Long.class),
                    rs.getObject("start_time_ns", Long.class),
                    rs.getObject("end_time_ns", Long.class),
                    Arrays.stream((Object[]) rs.getArray("channels").getArray()).map(String.class::cast).toList(),
                    (Map<String, Map<String, String>>) rs.getObject("metadata"));
            assertThat(rs.next()).isFalse();
            return row;
        }
    }

    private static void assertQueryFails(String catalog, String path, String message)
    {
        assertThatThrownBy(() -> queryRow(catalog, path))
                .isInstanceOf(SQLException.class)
                .hasMessageContaining(message);
    }

    private static Connection connect(String catalog)
            throws SQLException
    {
        String url = "jdbc:trino://%s:%d/%s/default".formatted(trino.getHost(), trino.getMappedPort(TRINO_PORT), catalog);
        return DriverManager.getConnection(url, "test", null);
    }
}
