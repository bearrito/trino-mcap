package io.trino.plugin.mcap;

import static com.google.inject.multibindings.Multibinder.newSetBinder;
import static com.google.inject.multibindings.OptionalBinder.newOptionalBinder;

import com.google.inject.Binder;
import com.google.inject.Module;
import com.google.inject.Scopes;
import com.google.inject.multibindings.Multibinder;
import io.trino.filesystem.local.LocalFileSystemConfig;
import io.trino.spi.function.table.ConnectorTableFunction;

/**
 * Guice module for the MCAP connector.
 *
 * This module binds all dependencies needed by the connector, including:
 * - The connector and its path handling (McapConnector, McapLocationResolver)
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
        binder.bind(McapConnector.class).in(Scopes.SINGLETON);

        // FileSystemModule only binds this when fs.native-local.enabled=true
        newOptionalBinder(binder, LocalFileSystemConfig.class);
        binder.bind(McapLocationResolver.class).in(Scopes.SINGLETON);

        // Bind table functions using Multibinder
        // This allows multiple table functions to be registered for the connector
        // Each binding is added to a set that will be injected into the connector
        Multibinder<ConnectorTableFunction> tableFunctionBinder = newSetBinder(
            binder,
            ConnectorTableFunction.class
        );

        // Register McapMetadataFunction via Provider pattern with ClassLoader wrapper
        // The Provider wraps the function with ClassLoaderSafeConnectorTableFunction
        // for proper plugin classloader isolation
        tableFunctionBinder
            .addBinding()
            .toProvider(McapMetadataFunctionProvider.class)
            .in(Scopes.SINGLETON);

        // Future table functions can be added here:
        // tableFunctionBinder.addBinding().to(AnotherTableFunction.class).in(Scopes.SINGLETON);
    }
}
