package io.trino.plugin.mcap;

import static java.util.Objects.requireNonNull;

import com.google.inject.Inject;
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

    private final FileAccessor fileAccessor;

    @Inject
    public McapMetadataFunctionProvider(FileAccessor fileAccessor) {
        this.fileAccessor = requireNonNull(fileAccessor, "fileAccessor is null");
    }

    @Override
    public ConnectorTableFunction get() {
        return new ClassLoaderSafeConnectorTableFunction(
            new McapMetadataFunction(fileAccessor),
            getClass().getClassLoader()
        );
    }
}
