package io.trino.plugin.mcap;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.Network;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

/**
 * Integration tests for the MCAP connector reading from S3-compatible storage.
 * Runs Trino and S3Mock on a shared Docker network.
 */
@Testcontainers
class TestTrinoWithS3IT {

    static Network network = Network.newNetwork();

    @Container
    static S3TestContainer s3 = new S3TestContainer(network);

    @Container
    static TrinoTestContainer trino = new TrinoTestContainer()
        .withSharedNetwork(network)
        // Use internal hostname for container-to-container communication
        .withS3Config(
            S3TestContainer.INTERNAL_ENDPOINT,
            S3TestContainer.ACCESS_KEY,
            S3TestContainer.SECRET_KEY
        )
        .dependsOn(s3);

    @BeforeAll
    static void setup() throws Exception {
        s3.uploadTestFiles();
    }

    @Test
    void testQueryS3McapFile() throws Exception {
        String s3Uri = s3.getS3Uri("minimal.mcap");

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
        String s3Uri = s3.getS3Uri("metadata-only.mcap");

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
        String s3Uri = s3.getS3Uri("single-channel.mcap");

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
        String s3Uri = s3.getS3Uri("multi-channel.mcap");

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
            String s3Uri = s3.getS3Uri("minimal.mcap");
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

    @Test
    void testS3FileNotFound() throws Exception {
        String s3Uri = s3.getS3Uri("nonexistent.mcap");

        try (
            Connection conn = trino.createConnection();
            Statement stmt = conn.createStatement()
        ) {
            assertThatThrownBy(() ->
                stmt
                    .executeQuery(
                        "SELECT * FROM TABLE(system.mcap_metadata(PATH => '" +
                            s3Uri +
                            "'))"
                    )
                    .next()
            )
                .isInstanceOf(SQLException.class)
                .hasMessageContaining("File not found: " + s3Uri);
        }
    }
}
