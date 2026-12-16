package io.trino.plugin.mcap;

import com.google.inject.Provider;
import io.trino.plugin.base.classloader.ClassLoaderSafeConnectorTableFunction;
import io.trino.spi.function.table.ConnectorTableFunction;

/**
 * Provides {@link McapMetadataFunction} wrapped so that analysis runs with the
 * plugin's class loader as the thread context class loader.
 */
public class McapMetadataFunctionProvider
    implements Provider<ConnectorTableFunction>
{

    @Override
    public ConnectorTableFunction get() {
        return new ClassLoaderSafeConnectorTableFunction(
            new McapMetadataFunction(),
            getClass().getClassLoader()
        );
    }
}
