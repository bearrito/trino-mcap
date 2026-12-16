package io.trino.plugin.mcap;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

/**
 * Integration tests for the MCAP connector using TestContainers.
 * Tests execute real SQL queries against a Trino container.
 */
@Testcontainers
public class TestMcapIntegration {

    @Container
    private static final TrinoTestContainer trino = new TrinoTestContainer();

    @BeforeAll
    public static void setup() {
        System.out.println("Trino container started at: " + trino.getJdbcUrl());
    }

    @AfterAll
    public static void teardown() {
        System.out.println("Trino container stopped");
    }

    @Test
    public void testBasicMetadataQuery() throws SQLException {
        String sql =
            "SELECT * FROM TABLE(system.mcap_metadata(PATH => '/test/mcap/minimal.mcap'))";

        try (
            Connection conn = trino.createConnection();
            Statement stmt = conn.createStatement();
            ResultSet rs = stmt.executeQuery(sql)
        ) {
            // Should return exactly one row
            assertThat(rs.next()).isTrue();

            // Validate columns exist
            String filePath = rs.getString("file_path");
            long fileSize = rs.getLong("file_size_bytes");
            long messageCount = rs.getLong("message_count");

            assertThat(filePath).contains("minimal.mcap");
            assertThat(fileSize).isGreaterThan(0);
            assertThat(messageCount).isGreaterThanOrEqualTo(0);

            // Should be only one row
            assertThat(rs.next()).isFalse();
        }
    }

    @Test
    public void testMetadataOnlyFile() throws SQLException {
        String sql =
            "SELECT file_path, message_count, metadata FROM TABLE(system.mcap_metadata(PATH => '/test/mcap/metadata-only.mcap'))";

        try (
            Connection conn = trino.createConnection();
            Statement stmt = conn.createStatement();
            ResultSet rs = stmt.executeQuery(sql)
        ) {
            assertThat(rs.next()).isTrue();

            String filePath = rs.getString("file_path");
            long messageCount = rs.getLong("message_count");

            assertThat(filePath).contains("metadata-only.mcap");
            assertThat(messageCount).isEqualTo(0); // No messages, only metadata

            // Metadata should be a non-null object (MAP type)
            Object metadata = rs.getObject("metadata");
            assertThat(metadata).isNotNull();
        }
    }

    @Test
    public void testSingleChannelFile() throws SQLException {
        String sql =
            "SELECT file_path, channels FROM TABLE(system.mcap_metadata(PATH => '/test/mcap/single-channel.mcap'))";

        try (
            Connection conn = trino.createConnection();
            Statement stmt = conn.createStatement();
            ResultSet rs = stmt.executeQuery(sql)
        ) {
            assertThat(rs.next()).isTrue();

            String filePath = rs.getString("file_path");
            assertThat(filePath).contains("single-channel.mcap");

            // Channels should be present (ARRAY type)
            Object channels = rs.getObject("channels");
            assertThat(channels).isNotNull();
        }
    }

    @Test
    public void testMultiChannelFile() throws SQLException {
        String sql =
            "SELECT file_path, channels FROM TABLE(system.mcap_metadata(PATH => '/test/mcap/multi-channel.mcap'))";

        try (
            Connection conn = trino.createConnection();
            Statement stmt = conn.createStatement();
            ResultSet rs = stmt.executeQuery(sql)
        ) {
            assertThat(rs.next()).isTrue();

            String filePath = rs.getString("file_path");
            assertThat(filePath).contains("multi-channel.mcap");

            // Channels should be present
            Object channels = rs.getObject("channels");
            assertThat(channels).isNotNull();
        }
    }

    @Test
    public void testChannelUnnest() throws SQLException {
        String sql =
            "SELECT c.channel_id, c.topic, c.message_encoding, c.schema_name " +
            "FROM TABLE(system.mcap_metadata(PATH => '/test/mcap/multi-channel.mcap')) " +
            "CROSS JOIN UNNEST(channels) AS c(channel_id, topic, message_encoding, schema_id, schema_name)";

        try (
            Connection conn = trino.createConnection();
            Statement stmt = conn.createStatement();
            ResultSet rs = stmt.executeQuery(sql)
        ) {
            // Should have at least one channel row
            boolean hasRows = false;
            while (rs.next()) {
                hasRows = true;

                // Validate channel fields are accessible
                long channelId = rs.getLong("channel_id");
                String topic = rs.getString("topic");
                String messageEncoding = rs.getString("message_encoding");
                String schemaName = rs.getString("schema_name");

                assertThat(channelId).isGreaterThanOrEqualTo(0);
                assertThat(topic).isNotNull();
                assertThat(messageEncoding).isNotNull();
                // schema_name might be empty string but not null
                assertThat(schemaName).isNotNull();
            }

            assertThat(hasRows).isTrue();
        }
    }

    @Test
    public void testMetadataUnnest() throws SQLException {
        String sql =
            "SELECT m_key, m_value " +
            "FROM TABLE(system.mcap_metadata(PATH => '/test/mcap/metadata-only.mcap')) " +
            "CROSS JOIN UNNEST(metadata) AS m(m_key, m_value)";

        try (
            Connection conn = trino.createConnection();
            Statement stmt = conn.createStatement();
            ResultSet rs = stmt.executeQuery(sql)
        ) {
            // Should have at least one metadata entry
            boolean hasRows = false;
            while (rs.next()) {
                hasRows = true;

                String key = rs.getString("m_key");
                Object value = rs.getObject("m_value");

                assertThat(key).isNotNull();
                assertThat(value).isNotNull();
            }

            assertThat(hasRows).isTrue();
        }
    }

    @Test
    public void testProjection() throws SQLException {
        String sql =
            "SELECT file_path, message_count FROM TABLE(system.mcap_metadata(PATH => '/test/mcap/minimal.mcap'))";

        try (
            Connection conn = trino.createConnection();
            Statement stmt = conn.createStatement();
            ResultSet rs = stmt.executeQuery(sql)
        ) {
            assertThat(rs.next()).isTrue();

            // Should only have 2 columns
            assertThat(rs.getMetaData().getColumnCount()).isEqualTo(2);

            String filePath = rs.getString("file_path");
            long messageCount = rs.getLong("message_count");

            assertThat(filePath).contains("minimal.mcap");
            assertThat(messageCount).isGreaterThanOrEqualTo(0);
        }
    }

    @Test
    public void testUnionAllMultipleFiles() throws SQLException {
        String sql =
            "SELECT file_path, message_count FROM TABLE(system.mcap_metadata(PATH => '/test/mcap/minimal.mcap')) " +
            "UNION ALL " +
            "SELECT file_path, message_count FROM TABLE(system.mcap_metadata(PATH => '/test/mcap/metadata-only.mcap'))";

        try (
            Connection conn = trino.createConnection();
            Statement stmt = conn.createStatement();
            ResultSet rs = stmt.executeQuery(sql)
        ) {
            List<String> filePaths = new ArrayList<>();
            while (rs.next()) {
                filePaths.add(rs.getString("file_path"));
            }

            // Should have 2 rows from 2 different files
            assertThat(filePaths).hasSize(2);
            assertThat(filePaths.get(0)).isNotEqualTo(filePaths.get(1));
        }
    }

    @Test
    public void testWhereClause() throws SQLException {
        String sql =
            "SELECT file_path, message_count " +
            "FROM TABLE(system.mcap_metadata(PATH => '/test/mcap/minimal.mcap')) " +
            "WHERE message_count >= 0";

        try (
            Connection conn = trino.createConnection();
            Statement stmt = conn.createStatement();
            ResultSet rs = stmt.executeQuery(sql)
        ) {
            // Filter should not exclude the row (message_count is always >= 0)
            assertThat(rs.next()).isTrue();

            long messageCount = rs.getLong("message_count");
            assertThat(messageCount).isGreaterThanOrEqualTo(0);
        }
    }

    @Test
    public void testFileNotFound() throws SQLException {
        String sql =
            "SELECT * FROM TABLE(system.mcap_metadata(PATH => '/test/mcap/nonexistent.mcap'))";

        try (
            Connection conn = trino.createConnection();
            Statement stmt = conn.createStatement()
        ) {
            assertThatThrownBy(() -> {
                try (ResultSet rs = stmt.executeQuery(sql)) {
                    rs.next(); // Force execution
                }
            })
                .isInstanceOf(SQLException.class)
                .hasMessageContaining("File not found");
        }
    }

    @Test
    public void testFileUri() throws SQLException {
        String path = "file:///test/mcap/minimal.mcap";

        try (
            Connection conn = trino.createConnection();
            Statement stmt = conn.createStatement();
            ResultSet rs = stmt.executeQuery(
                "SELECT file_path FROM TABLE(system.mcap_metadata(PATH => '" +
                    path +
                    "'))"
            )
        ) {
            assertThat(rs.next()).isTrue();
            assertThat(rs.getString("file_path")).isEqualTo(path);
        }
    }

    @Test
    public void testUnreadableLocations() throws SQLException {
        assertQueryFails("/etc/passwd", "outside local.location");
        assertQueryFails("s3://bucket/x.mcap", "fs.native-s3.enabled=true");
    }

    private static void assertQueryFails(String path, String message)
        throws SQLException {
        try (
            Connection conn = trino.createConnection();
            Statement stmt = conn.createStatement()
        ) {
            assertThatThrownBy(() ->
                stmt
                    .executeQuery(
                        "SELECT * FROM TABLE(system.mcap_metadata(PATH => '" +
                            path +
                            "'))"
                    )
                    .next()
            )
                .isInstanceOf(SQLException.class)
                .hasMessageContaining(message);
        }
    }

    @Test
    public void testInvalidMcapFile() throws SQLException {
        String sql =
            "SELECT * FROM TABLE(system.mcap_metadata(PATH => '/test/mcap/invalid-magic.mcap'))";

        try (
            Connection conn = trino.createConnection();
            Statement stmt = conn.createStatement()
        ) {
            assertThatThrownBy(() -> {
                try (ResultSet rs = stmt.executeQuery(sql)) {
                    rs.next(); // Force execution
                }
            })
                .isInstanceOf(SQLException.class)
                .hasMessageContaining("Invalid MCAP");
        }
    }

    @Test
    public void testContainerStability() throws SQLException {
        // Run multiple error queries to ensure container doesn't crash
        for (int i = 0; i < 3; i++) {
            try (
                Connection conn = trino.createConnection();
                Statement stmt = conn.createStatement()
            ) {
                assertThatThrownBy(() -> {
                    try (
                        ResultSet rs = stmt.executeQuery(
                            "SELECT * FROM TABLE(system.mcap_metadata(PATH => '/nonexistent.mcap'))"
                        )
                    ) {
                        rs.next();
                    }
                }).isInstanceOf(SQLException.class);
            }
        }

        // Verify container is still working with a valid query
        String sql =
            "SELECT * FROM TABLE(system.mcap_metadata(PATH => '/test/mcap/minimal.mcap'))";
        try (
            Connection conn = trino.createConnection();
            Statement stmt = conn.createStatement();
            ResultSet rs = stmt.executeQuery(sql)
        ) {
            assertThat(rs.next()).isTrue();
        }
    }

    // Helper method to print query results for debugging
    private void printResultSet(ResultSet rs) throws SQLException {
        int columnCount = rs.getMetaData().getColumnCount();

        // Print column names
        for (int i = 1; i <= columnCount; i++) {
            System.out.print(rs.getMetaData().getColumnName(i) + "\t");
        }
        System.out.println();

        // Print rows
        while (rs.next()) {
            for (int i = 1; i <= columnCount; i++) {
                System.out.print(rs.getObject(i) + "\t");
            }
            System.out.println();
        }
    }
}
