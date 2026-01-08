package io.trino.plugin.mcap;

import java.nio.file.Path;
import java.nio.file.Paths;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.time.Duration;
import java.util.Map;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.Network;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.images.builder.Transferable;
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

    private boolean useCustomCatalogConfig = false;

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

    @Override
    public void start() {
        // Mount default catalog config if custom config was not set
        if (!useCustomCatalogConfig) {
            Path catalogConfig = Paths.get(
                "src/test/resources/catalog/mcap.properties"
            );
            withCopyFileToContainer(
                MountableFile.forHostPath(catalogConfig),
                CATALOG_DIR + "/mcap.properties"
            );
        }
        super.start();
    }

    /**
     * Configures a shared Docker network for inter-container communication.
     *
     * @param network The shared network
     * @return this container for chaining
     */
    public TrinoTestContainer withSharedNetwork(Network network) {
        withNetwork(network);
        withNetworkAliases("trino");
        return this;
    }

    /**
     * Configures S3 access for the MCAP catalog.
     * Uses the provided S3 endpoint and credentials.
     *
     * @param endpoint The S3 endpoint URL (e.g., "http://minio:9000")
     * @param accessKey The S3 access key
     * @param secretKey The S3 secret key
     * @return this container for chaining
     */
    public TrinoTestContainer withS3Config(
        String endpoint,
        String accessKey,
        String secretKey
    ) {
        String catalogConfig = String.format(
            """
            connector.name=mcap
            mcap.s3.endpoint=%s
            mcap.s3.access-key=%s
            mcap.s3.secret-key=%s
            mcap.s3.path-style-access=true
            mcap.s3.region=us-east-1
            """,
            endpoint,
            accessKey,
            secretKey
        );

        withCopyToContainer(
            Transferable.of(catalogConfig.getBytes()),
            CATALOG_DIR + "/mcap.properties"
        );
        useCustomCatalogConfig = true;
        return this;
    }

    /**
     * Configures S3 access using a map of configuration properties.
     *
     * @param s3Config Map of S3 configuration properties
     * @return this container for chaining
     */
    public TrinoTestContainer withS3Config(Map<String, String> s3Config) {
        StringBuilder catalogConfig = new StringBuilder(
            "connector.name=mcap\n"
        );
        s3Config.forEach((key, value) ->
            catalogConfig.append(key).append("=").append(value).append("\n")
        );

        withCopyToContainer(
            Transferable.of(catalogConfig.toString().getBytes()),
            CATALOG_DIR + "/mcap.properties"
        );
        useCustomCatalogConfig = true;
        return this;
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
