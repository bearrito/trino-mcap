package io.trino.plugin.mcap;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.Network;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

/**
 * Integration tests for Trino MCAP connector with MinIO S3 storage.
 * Uses two containers (Trino + MinIO) on a shared Docker network.
 *
 * Phase 1 (Guice Integration) completed: Table function registration issue resolved.
 * Root cause was lack of Guice Bootstrap/Injector pattern in connector factory.
 *
 * Implementation status:
 * - S3FileAccessor implementation: COMPLETE (lazy initialization)
 * - CompositeFileAccessor routing: COMPLETE (s3:// vs local paths)
 * - Configuration injection: COMPLETE (withS3Config)
 * - MinIO TestContainers setup: COMPLETE
 * - Guice integration: COMPLETE (Bootstrap/Injector with Multibinder)
 * - Table function registration: SHOULD WORK NOW (awaiting validation)
 *
 * See S3_IMPLEMENTATION_STATUS.md for full details.
 */
@Testcontainers
class TestTrinoWithMinIOIT {

    static Network network = Network.newNetwork();

    @Container
    static MinIOTestContainer minio = new MinIOTestContainer()
        .withNetwork(network)
        .withNetworkAliases("minio");

    @Container
    static TrinoTestContainer trino = new TrinoTestContainer()
        .withSharedNetwork(network)
        // Use internal hostname for container-to-container communication
        .withS3Config(
            "http://minio:9000",
            MinIOTestContainer.DEFAULT_USER,
            MinIOTestContainer.DEFAULT_PASSWORD
        )
        .dependsOn(minio);

    @BeforeAll
    static void setup() {
        minio.uploadTestFiles();
    }

    @Test
    void testQueryS3McapFile() throws Exception {
        String s3Uri = minio.getS3Uri("minimal.mcap");

        try (
            Connection conn = trino.createConnection();
            Statement stmt = conn.createStatement()
        ) {
            String sql = String.format(
                "SELECT file_path, file_size_bytes FROM TABLE(mcap.system.mcap_metadata(PATH => '%s'))",
                s3Uri
            );

            ResultSet rs = stmt.executeQuery(sql);

            assertThat(rs.next()).isTrue();
            assertThat(rs.getString("file_path")).isEqualTo(s3Uri);
            assertThat(rs.getLong("file_size_bytes")).isGreaterThan(0);
        }
    }

    @Test
    void testQueryLocalFile() throws Exception {
        // Local files should still work when S3 is configured
        try (
            Connection conn = trino.createConnection();
            Statement stmt = conn.createStatement()
        ) {
            String sql =
                "SELECT file_path, file_size_bytes FROM TABLE(mcap.system.mcap_metadata(PATH => '/test/mcap/minimal.mcap'))";

            ResultSet rs = stmt.executeQuery(sql);

            assertThat(rs.next()).isTrue();
            assertThat(rs.getString("file_path")).isEqualTo(
                "/test/mcap/minimal.mcap"
            );
            assertThat(rs.getLong("file_size_bytes")).isGreaterThan(0);
        }
    }

    @Test
    void testQueryS3McapMetadata() throws Exception {
        // Use metadata-only.mcap which has metadata records
        String s3Uri = minio.getS3Uri("metadata-only.mcap");

        try (
            Connection conn = trino.createConnection();
            Statement stmt = conn.createStatement()
        ) {
            String sql = String.format(
                "SELECT file_path, message_count, metadata FROM TABLE(mcap.system.mcap_metadata(PATH => '%s'))",
                s3Uri
            );

            ResultSet rs = stmt.executeQuery(sql);

            assertThat(rs.next()).isTrue();
            assertThat(rs.getString("file_path")).isEqualTo(s3Uri);
        }
    }

    @Test
    void testQueryS3WithChannels() throws Exception {
        // Use single-channel.mcap which has channel data
        String s3Uri = minio.getS3Uri("single-channel.mcap");

        try (
            Connection conn = trino.createConnection();
            Statement stmt = conn.createStatement()
        ) {
            String sql = String.format(
                "SELECT file_path, channels FROM TABLE(mcap.system.mcap_metadata(PATH => '%s'))",
                s3Uri
            );

            ResultSet rs = stmt.executeQuery(sql);

            assertThat(rs.next()).isTrue();
            assertThat(rs.getString("file_path")).isEqualTo(s3Uri);
            // channels is an array, verify it's not null
            assertThat(rs.getArray("channels")).isNotNull();
        }
    }

    @Test
    void testQueryMultiChannelS3() throws Exception {
        // Use multi-channel.mcap
        String s3Uri = minio.getS3Uri("multi-channel.mcap");

        try (
            Connection conn = trino.createConnection();
            Statement stmt = conn.createStatement()
        ) {
            // Query with UNNEST to access individual channels
            String sql = String.format(
                """
                SELECT channel_id, topic, message_encoding, schema_id, schema_name
                FROM TABLE(mcap.system.mcap_metadata(PATH => '%s'))
                CROSS JOIN UNNEST(channels) AS t(channel_id, topic, message_encoding, schema_id, schema_name)
                """,
                s3Uri
            );

            ResultSet rs = stmt.executeQuery(sql);

            // Should have multiple channels
            int channelCount = 0;
            while (rs.next()) {
                channelCount++;
                assertThat(rs.getString("topic")).isNotNull();
            }
            assertThat(channelCount).isGreaterThan(1);
        }
    }

    @Test
    void testBothLocalAndS3InSameSession() throws Exception {
        try (
            Connection conn = trino.createConnection();
            Statement stmt = conn.createStatement()
        ) {
            // First query local file
            ResultSet localRs = stmt.executeQuery(
                "SELECT file_path FROM TABLE(mcap.system.mcap_metadata(PATH => '/test/mcap/minimal.mcap'))"
            );
            assertThat(localRs.next()).isTrue();
            String localPath = localRs.getString("file_path");
            assertThat(localPath).startsWith("/test/mcap/");

            // Then query S3 file in same session
            String s3Uri = minio.getS3Uri("minimal.mcap");
            ResultSet s3Rs = stmt.executeQuery(
                String.format(
                    "SELECT file_path FROM TABLE(mcap.system.mcap_metadata(PATH => '%s'))",
                    s3Uri
                )
            );
            assertThat(s3Rs.next()).isTrue();
            String s3Path = s3Rs.getString("file_path");
            assertThat(s3Path).startsWith("s3://");
        }
    }
}
