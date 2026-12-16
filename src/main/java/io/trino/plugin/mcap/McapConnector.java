package io.trino.plugin.mcap;

import static java.util.Objects.requireNonNull;

import com.google.common.collect.ImmutableSet;
import com.google.inject.Inject;
import io.airlift.bootstrap.LifeCycleManager;
import io.trino.filesystem.TrinoFileSystemFactory;
import io.trino.plugin.base.classloader.ClassLoaderSafeConnectorSplitManager;
import io.trino.plugin.base.classloader.ClassLoaderSafeTableFunctionProcessorProvider;
import io.trino.plugin.base.classloader.ClassLoaderSafeTableFunctionSplitProcessor;
import io.trino.spi.connector.Connector;
import io.trino.spi.connector.ConnectorMetadata;
import io.trino.spi.connector.ConnectorSession;
import io.trino.spi.connector.ConnectorSplit;
import io.trino.spi.connector.ConnectorSplitManager;
import io.trino.spi.connector.ConnectorSplitSource;
import io.trino.spi.connector.ConnectorTransactionHandle;
import io.trino.spi.function.FunctionProvider;
import io.trino.spi.function.table.ConnectorTableFunction;
import io.trino.spi.function.table.ConnectorTableFunctionHandle;
import io.trino.spi.function.table.TableFunctionProcessorProvider;
import io.trino.spi.function.table.TableFunctionSplitProcessor;
import io.trino.spi.transaction.IsolationLevel;
import java.util.Optional;
import java.util.Set;

public class McapConnector implements Connector {

    private final LifeCycleManager lifeCycleManager;
    private final TrinoFileSystemFactory fileSystemFactory;
    private final McapLocationResolver locationResolver;
    private final Set<ConnectorTableFunction> tableFunctions;

    @Inject
    public McapConnector(
        LifeCycleManager lifeCycleManager,
        TrinoFileSystemFactory fileSystemFactory,
        McapLocationResolver locationResolver,
        Set<ConnectorTableFunction> tableFunctions
    ) {
        this.lifeCycleManager = requireNonNull(
            lifeCycleManager,
            "lifeCycleManager is null"
        );
        this.fileSystemFactory = requireNonNull(
            fileSystemFactory,
            "fileSystemFactory is null"
        );
        this.locationResolver = requireNonNull(
            locationResolver,
            "locationResolver is null"
        );
        this.tableFunctions = ImmutableSet.copyOf(
            requireNonNull(tableFunctions, "tableFunctions is null")
        );
    }

    @Override
    public ConnectorTransactionHandle beginTransaction(
        IsolationLevel isolationLevel,
        boolean readOnly,
        boolean autoCommit
    ) {
        return McapTransactionHandle.INSTANCE;
    }

    @Override
    public ConnectorMetadata getMetadata(
        ConnectorSession session,
        ConnectorTransactionHandle transaction
    ) {
        return new McapMetadataImpl();
    }

    @Override
    public ConnectorSplitManager getSplitManager() {
        return new ClassLoaderSafeConnectorSplitManager(new McapSplitManager(), getClass().getClassLoader());
    }

    @Override
    public Set<ConnectorTableFunction> getTableFunctions() {
        // Return table functions injected via constructor
        // These were bound in McapModule and retrieved from Guice injector
        return tableFunctions;
    }

    @Override
    public Optional<FunctionProvider> getFunctionProvider() {
        return Optional.of(new McapFunctionProvider(fileSystemFactory, locationResolver));
    }

    @Override
    public void shutdown() {
        // Closes filesystem clients, such as the S3 client
        lifeCycleManager.stop();
    }

    private static class McapFunctionProvider implements FunctionProvider {

        private final TrinoFileSystemFactory fileSystemFactory;
        private final McapLocationResolver locationResolver;

        public McapFunctionProvider(
            TrinoFileSystemFactory fileSystemFactory,
            McapLocationResolver locationResolver
        ) {
            this.fileSystemFactory = fileSystemFactory;
            this.locationResolver = locationResolver;
        }

        @Override
        public TableFunctionProcessorProvider getTableFunctionProcessorProvider(
            ConnectorTableFunctionHandle functionHandle
        ) {
            if (functionHandle instanceof McapMetadataFunctionHandle) {
                return new ClassLoaderSafeTableFunctionProcessorProvider(
                    new McapTableFunctionProcessorProvider(fileSystemFactory, locationResolver),
                    getClass().getClassLoader()
                );
            }
            throw new IllegalArgumentException(
                "Unsupported function handle: " + functionHandle
            );
        }
    }

    private static class McapTableFunctionProcessorProvider
        implements TableFunctionProcessorProvider
    {

        private final TrinoFileSystemFactory fileSystemFactory;
        private final McapLocationResolver locationResolver;

        public McapTableFunctionProcessorProvider(
            TrinoFileSystemFactory fileSystemFactory,
            McapLocationResolver locationResolver
        ) {
            this.fileSystemFactory = fileSystemFactory;
            this.locationResolver = locationResolver;
        }

        @Override
        public TableFunctionSplitProcessor getSplitProcessor(
            ConnectorSession session,
            ConnectorTableFunctionHandle functionHandle,
            ConnectorSplit split
        ) {
            if (!(functionHandle instanceof McapMetadataFunctionHandle)) {
                throw new IllegalArgumentException(
                    "Unsupported function handle: " + functionHandle
                );
            }
            if (!(split instanceof McapMetadataFunctionSplit mcapSplit)) {
                throw new IllegalArgumentException(
                    "Unsupported split: " + split
                );
            }

            // process() opens the file, which may load filesystem client classes lazily
            return new ClassLoaderSafeTableFunctionSplitProcessor(
                new McapMetadataFunctionProcessor(
                    fileSystemFactory.create(session),
                    locationResolver,
                    mcapSplit.getPath()
                ),
                getClass().getClassLoader()
            );
        }
    }

    private static class McapMetadataImpl implements ConnectorMetadata {}

    private static class McapSplitManager implements ConnectorSplitManager {

        @Override
        public ConnectorSplitSource getSplits(
            ConnectorTransactionHandle transaction,
            ConnectorSession session,
            ConnectorTableFunctionHandle function
        ) {
            if (function instanceof McapMetadataFunctionHandle mcapHandle) {
                return new McapMetadataFunctionSplitSource(
                    mcapHandle.getPath()
                );
            }
            throw new IllegalArgumentException(
                "Unsupported function handle: " + function
            );
        }
    }
}
