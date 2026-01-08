package io.trino.plugin.mcap;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;
import org.junit.jupiter.api.Test;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

/**
 * Diagnostic test to check Trino container state.
 */
@Testcontainers
public class TestTrinoDiagnostic {

    @Container
    private static final TrinoTestContainer trino = new TrinoTestContainer();

    @Test
    public void testTableFunctionSyntax() throws Exception {
        try (
            Connection conn = trino.createConnection("mcap", "default");
            Statement stmt = conn.createStatement()
        ) {
            // Try different syntax variations
            String[] queries = {
                "SELECT * FROM TABLE(mcap_metadata(PATH => '/test/mcap/minimal.mcap'))",
                "SELECT * FROM TABLE(default.mcap_metadata(PATH => '/test/mcap/minimal.mcap'))",
                "SELECT * FROM TABLE(mcap.default.mcap_metadata(PATH => '/test/mcap/minimal.mcap'))",
            };

            for (String sql : queries) {
                System.out.println("\n=== Trying: " + sql);
                try (ResultSet rs = stmt.executeQuery(sql)) {
                    if (rs.next()) {
                        System.out.println(
                            "SUCCESS! file_path=" + rs.getString("file_path")
                        );
                    }
                } catch (Exception e) {
                    System.out.println("FAILED: " + e.getMessage());
                }
            }
        }
    }

    @Test
    public void testErrorHandling() throws Exception {
        try (
            Connection conn = trino.createConnection("mcap", "default");
            Statement stmt = conn.createStatement()
        ) {
            String[] errorQueries = {
                "SELECT * FROM TABLE(default.mcap_metadata(PATH => '/nonexistent.mcap'))",
                "SELECT * FROM TABLE(default.mcap_metadata(PATH => '/test/mcap/nonexistent.mcap'))",
            };

            for (String sql : errorQueries) {
                System.out.println("\n=== Testing: " + sql);
                try (ResultSet rs = stmt.executeQuery(sql)) {
                    if (rs.next()) {
                        System.out.println(
                            "Got result (unexpected): " +
                                rs.getString("file_path")
                        );
                    } else {
                        System.out.println("No results returned (unexpected)");
                    }
                } catch (Exception e) {
                    System.out.println(
                        "Exception thrown (expected): " + e.getMessage()
                    );
                }
            }
        }
    }
}
