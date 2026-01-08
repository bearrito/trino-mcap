package io.trino.plugin.mcap;

import static java.util.Objects.requireNonNull;

import com.google.common.collect.ImmutableSet;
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

    private final FileAccessor fileAccessor;
    private final Set<ConnectorTableFunction> tableFunctions;

    public McapConnector(
        FileAccessor fileAccessor,
        Set<ConnectorTableFunction> tableFunctions
    ) {
        this.fileAccessor = requireNonNull(
            fileAccessor,
            "fileAccessor is null"
        );
        this.tableFunctions = ImmutableSet.copyOf(
            requireNonNull(tableFunctions, "tableFunctions is null")
        );
        System.err.println(
            "[MCAP DEBUG] McapConnector created with " +
                this.tableFunctions.size() +
                " table functions"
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
        return new McapSplitManager();
    }

    @Override
    public Set<ConnectorTableFunction> getTableFunctions() {
        // Return table functions injected via constructor
        // These were bound in McapModule and retrieved from Guice injector
        System.err.println(
            "[MCAP DEBUG] getTableFunctions() called, returning " +
                tableFunctions.size() +
                " functions"
        );
        return tableFunctions;
    }

    @Override
    public Optional<FunctionProvider> getFunctionProvider() {
        return Optional.of(new McapFunctionProvider(fileAccessor));
    }

    @Override
    public void shutdown() {
        // No resources to clean up
    }

    private static class McapFunctionProvider implements FunctionProvider {

        private final FileAccessor fileAccessor;

        public McapFunctionProvider(FileAccessor fileAccessor) {
            this.fileAccessor = fileAccessor;
        }

        @Override
        public TableFunctionProcessorProvider getTableFunctionProcessorProvider(
            ConnectorTableFunctionHandle functionHandle
        ) {
            if (functionHandle instanceof McapMetadataFunctionHandle) {
                return new McapTableFunctionProcessorProvider(fileAccessor);
            }
            throw new IllegalArgumentException(
                "Unsupported function handle: " + functionHandle
            );
        }
    }

    private static class McapTableFunctionProcessorProvider
        implements TableFunctionProcessorProvider
    {

        private final FileAccessor fileAccessor;

        public McapTableFunctionProcessorProvider(FileAccessor fileAccessor) {
            this.fileAccessor = fileAccessor;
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

            return new McapMetadataFunctionProcessor(
                session,
                fileAccessor,
                mcapSplit.getPath()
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
