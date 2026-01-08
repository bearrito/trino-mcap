package io.trino.plugin.mcap;

import static com.google.inject.multibindings.Multibinder.newSetBinder;
import static io.airlift.configuration.ConfigBinder.configBinder;

import com.google.inject.Binder;
import com.google.inject.Module;
import com.google.inject.Scopes;
import com.google.inject.multibindings.Multibinder;
import io.airlift.configuration.ConfigBinder;
import io.trino.spi.function.table.ConnectorTableFunction;

/**
 * Guice module for the MCAP connector.
 *
 * This module binds all dependencies needed by the connector, including:
 * - Configuration classes (McapConfig)
 * - Table functions (McapMetadataFunction)
 *
 * FileSystem support (including S3) is provided by Trino's FileSystemModule,
 * which is added in McapConnectorFactory and uses standard Trino filesystem
 * configuration properties (fs.native-s3.enabled, s3.endpoint, etc.).
 *
 * This follows the standard Trino connector pattern as seen in official
 * connectors like Hive, Iceberg, and Delta Lake.
 *
 * @see <a href="https://trino.io/docs/current/develop/connectors.html">Trino Connector Development</a>
 * @see <a href="https://github.com/trinodb/trino/pull/12325">Example: JDBC Table Function Registration</a>
 */
public class McapModule implements Module {

    @Override
    public void configure(Binder binder) {
        // Note: McapConfig binding skipped for now as it has no @Config properties yet
        // Airlift's ConfigBinder requires at least one @Config annotation
        // When we add MCAP-specific configuration (e.g., mcap.reader.buffer-size),
        // we'll uncomment this line:
        // configBinder(binder).bindConfig(McapConfig.class);

        // Bind table functions using Multibinder
        // This allows multiple table functions to be registered for the connector
        // Each binding is added to a set that will be injected into the connector
        Multibinder<ConnectorTableFunction> tableFunctionBinder = newSetBinder(
            binder,
            ConnectorTableFunction.class
        );

        // Register McapMetadataFunction as a singleton
        // The function will be instantiated once and reused across queries
        tableFunctionBinder
            .addBinding()
            .to(McapMetadataFunction.class)
            .in(Scopes.SINGLETON);

        // Future table functions can be added here:
        // tableFunctionBinder.addBinding().to(AnotherTableFunction.class).in(Scopes.SINGLETON);
    }
}
