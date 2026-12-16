package io.trino.plugin.mcap;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import org.junit.jupiter.api.Test;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

/**
 * Checks which ways of naming the table function resolve in a real Trino server.
 */
@Testcontainers
public class TestTrinoDiagnostic {

    @Container
    private static final TrinoTestContainer trino = new TrinoTestContainer();

    @Test
    public void testTableFunctionSyntax() throws Exception {
        String[] functionNames = {
            "system.mcap_metadata",
            "mcap.system.mcap_metadata",
        };

        try (
            Connection conn = trino.createConnection("mcap", "default");
            Statement stmt = conn.createStatement()
        ) {
            for (String name : functionNames) {
                String sql =
                    "SELECT file_path FROM TABLE(" +
                    name +
                    "(PATH => '/test/mcap/minimal.mcap'))";
                try (ResultSet rs = stmt.executeQuery(sql)) {
                    assertThat(rs.next()).as(sql).isTrue();
                    assertThat(rs.getString("file_path")).isEqualTo(
                        "/test/mcap/minimal.mcap"
                    );
                }
            }
        }
    }

    @Test
    public void testFunctionNotInDefaultSchema() throws Exception {
        String sql =
            "SELECT * FROM TABLE(default.mcap_metadata(PATH => '/test/mcap/minimal.mcap'))";

        try (
            Connection conn = trino.createConnection("mcap", "default");
            Statement stmt = conn.createStatement()
        ) {
            assertThatThrownBy(() -> stmt.executeQuery(sql))
                .isInstanceOf(SQLException.class)
                .hasMessageContaining("not registered");
        }
    }
}
