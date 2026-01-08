package io.trino.plugin.mcap;

import static java.util.Objects.requireNonNull;

import com.google.inject.Injector;
import com.google.inject.Key;
import com.google.inject.TypeLiteral;
import io.airlift.bootstrap.Bootstrap;
import io.airlift.json.JsonModule;
import io.trino.spi.connector.Connector;
import io.trino.spi.connector.ConnectorContext;
import io.trino.spi.connector.ConnectorFactory;
import io.trino.spi.function.table.ConnectorTableFunction;
import java.util.Map;
import java.util.Set;

/**
 * Factory for creating MCAP connector instances.
 *
 * This factory uses Guice Bootstrap/Injector pattern for proper dependency
 * injection and configuration validation, following the standard approach
 * used by official Trino connectors (Hive, Iceberg, Delta Lake).
 *
 * The initialization flow:
 * 1. Create Bootstrap with required modules (JsonModule, TypeDeserializerModule, McapModule)
 * 2. Set configuration properties for validation
 * 3. Initialize injector (validates config, creates singletons)
 * 4. Retrieve table functions from injector
 * 5. Create connector with injected dependencies
 *
 * This ensures:
 * - Configuration validation happens before connector creation
 * - All dependencies properly initialized
 * - Table functions registered correctly regardless of S3 configuration
 * - Clear error messages for configuration issues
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

        // Create FileAccessor (temporary - will be replaced with TrinoFileSystem)
        // This needs to happen before injector creation so it can be bound
        FileAccessor fileAccessor = FileAccessorFactory.create(config);

        // Create Guice Bootstrap with required modules
        Bootstrap app = new Bootstrap(
            // JsonModule provides JSON serialization/deserialization
            new JsonModule(),
            // McapModule contains our connector-specific bindings
            new McapModule(),
            // Anonymous module to bind FileAccessor instance
            // This allows Guice to inject it into McapMetadataFunction
            binder -> binder.bind(FileAccessor.class).toInstance(fileAccessor)
            // Note: FileSystemModule integration deferred to phase 2
            // For now, we'll use FileAccessor until TrinoFileSystem migration is complete
        );

        // Initialize injector with configuration validation
        // This will validate all @Config annotated properties
        // Any configuration errors will throw exceptions here with clear messages
        Injector injector = app
            .doNotInitializeLogging()
            .setRequiredConfigurationProperties(config)
            .initialize();

        // Retrieve table functions from injector
        // These were bound in McapModule using Multibinder
        // Guice will have injected FileAccessor into McapMetadataFunction
        Set<ConnectorTableFunction> tableFunctions = injector.getInstance(
            Key.get(new TypeLiteral<Set<ConnectorTableFunction>>() {})
        );
        System.err.println(
            "[MCAP DEBUG] Retrieved " +
                tableFunctions.size() +
                " table functions from injector"
        );
        for (ConnectorTableFunction function : tableFunctions) {
            System.err.println(
                "[MCAP DEBUG]   - " + function.getClass().getName()
            );
        }

        // Create and return connector with injected dependencies
        return new McapConnector(fileAccessor, tableFunctions);
    }
}
