package io.trino.plugin.mcap;

import java.nio.file.Path;
import java.nio.file.Paths;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.time.Duration;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.utility.DockerImageName;
import org.testcontainers.utility.MountableFile;

/**
 * TestContainer for running Trino with the MCAP connector.
 * Uses the official Trino Docker image and mounts the connector plugin.
 */
public class TrinoTestContainer extends GenericContainer<TrinoTestContainer> {

    private static final int TRINO_PORT = 8080;
    private static final String TRINO_IMAGE = "trinodb/trino:479";
    private static final String CATALOG_DIR = "/etc/trino/catalog";
    private static final String PLUGIN_DIR = "/usr/lib/trino/plugin/mcap";

    public TrinoTestContainer() {
        super(DockerImageName.parse(TRINO_IMAGE));
        // Expose Trino port
        withExposedPorts(TRINO_PORT);

        // Wait for Trino to be fully ready
        // Wait for "SERVER STARTED" log message which indicates full initialization
        waitingFor(
            Wait.forLogMessage(".*SERVER STARTED.*", 1).withStartupTimeout(
                Duration.ofMinutes(5)
            )
        );

        // Mount catalog configuration
        Path catalogConfig = Paths.get(
            "src/test/resources/catalog/mcap.properties"
        );
        withCopyFileToContainer(
            MountableFile.forHostPath(catalogConfig),
            CATALOG_DIR + "/mcap.properties"
        );

        // Mount entire plugin directory with all dependencies
        Path pluginDir = Paths.get("target/trino-mcap-plugin");
        withFileSystemBind(pluginDir.toAbsolutePath().toString(), PLUGIN_DIR);

        // Mount test MCAP files
        Path mcapTestDir = Paths.get("src/test/resources/mcap");
        withFileSystemBind(
            mcapTestDir.toAbsolutePath().toString(),
            "/test/mcap"
        );

        // Enable logging
        withLogConsumer(frame -> {
            String log = frame.getUtf8String().trim();
            if (!log.isEmpty()) {
                System.out.println("[TRINO] " + log);
            }
        });
    }

    /**
     * Gets the JDBC URL for connecting to this Trino instance.
     */
    public String getJdbcUrl() {
        return String.format(
            "jdbc:trino://%s:%d",
            getHost(),
            getMappedPort(TRINO_PORT)
        );
    }

    /**
     * Creates a JDBC connection to this Trino instance.
     * Uses the "mcap" catalog and "default" schema by default.
     */
    public Connection createConnection() throws SQLException {
        return createConnection("mcap", "default");
    }

    /**
     * Creates a JDBC connection to this Trino instance.
     *
     * @param catalog The catalog to use
     * @param schema The schema to use
     */
    public Connection createConnection(String catalog, String schema)
        throws SQLException {
        String jdbcUrl = getJdbcUrl() + "/" + catalog + "/" + schema;
        return DriverManager.getConnection(jdbcUrl, "test", null);
    }
}
