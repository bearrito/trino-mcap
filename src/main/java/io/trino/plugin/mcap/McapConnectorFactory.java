package io.trino.plugin.mcap;

import static java.util.Objects.requireNonNull;

import com.google.inject.Injector;
import io.airlift.bootstrap.Bootstrap;
import io.airlift.json.JsonModule;
import io.trino.filesystem.manager.FileSystemModule;
import io.trino.plugin.base.ConnectorContextModule;
import io.trino.plugin.base.jmx.ConnectorObjectNameGeneratorModule;
import io.trino.plugin.base.jmx.MBeanServerModule;
import io.trino.spi.classloader.ThreadContextClassLoader;
import io.trino.spi.connector.Connector;
import io.trino.spi.connector.ConnectorContext;
import io.trino.spi.connector.ConnectorFactory;
import java.util.Map;
import org.weakref.jmx.guice.MBeanModule;

/**
 * Factory for creating MCAP connector instances.
 *
 * This factory uses Guice Bootstrap/Injector pattern for proper dependency
 * injection and configuration validation, following the standard approach
 * used by official Trino connectors (Hive, Iceberg, Delta Lake).
 *
 * File access goes through Trino's FileSystemModule, so catalogs use the standard
 * filesystem properties (fs.native-s3.enabled, s3.*, fs.native-local.enabled,
 * local.location, and so on).
 *
 * @see <a href="https://trino.io/docs/current/develop/connectors.html">Trino Connector Development</a>
 */
public class McapConnectorFactory implements ConnectorFactory {

    @Override
    public String getName() {
        return "mcap";
    }

    @Override
    public Connector create(
        String catalogName,
        Map<String, String> config,
        ConnectorContext context
    ) {
        requireNonNull(catalogName, "catalogName is null");
        requireNonNull(config, "config is null");
        requireNonNull(context, "context is null");

        try (
            var _ = new ThreadContextClassLoader(getClass().getClassLoader())
        ) {
            Bootstrap app = new Bootstrap(
                "io.trino.bootstrap.catalog." + catalogName,
                // FileSystemModule exports filesystem statistics through JMX
                new MBeanModule(),
                new MBeanServerModule(),
                new ConnectorObjectNameGeneratorModule(
                    "io.trino.plugin",
                    "trino.plugin"
                ),
                new JsonModule(),
                new ConnectorContextModule(catalogName, context),
                new FileSystemModule(catalogName, context, false),
                new McapModule()
            );

            // Fails with a clear message if the catalog has an unknown or invalid property
            Injector injector = app
                .doNotInitializeLogging()
                .disableSystemProperties()
                .setRequiredConfigurationProperties(config)
                .initialize();

            return injector.getInstance(McapConnector.class);
        }
    }
}
