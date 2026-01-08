package io.trino.plugin.mcap;

import static java.util.Objects.requireNonNull;

import com.google.common.collect.ImmutableSet;
import io.trino.spi.connector.Connector;
import io.trino.spi.connector.ConnectorMetadata;
import io.trino.spi.connector.ConnectorSession;
import io.trino.spi.connector.ConnectorSplitManager;
import io.trino.spi.connector.ConnectorSplitSource;
import io.trino.spi.connector.ConnectorTransactionHandle;
import io.trino.spi.function.table.ConnectorTableFunction;
import io.trino.spi.function.table.ConnectorTableFunctionHandle;
import io.trino.spi.function.table.TableFunctionSplitProcessor;
import io.trino.spi.transaction.IsolationLevel;
import io.trino.spi.type.Type;
import java.util.List;
import java.util.Set;

public class McapConnector implements Connector {

    private final FileAccessor fileAccessor;

    public McapConnector(FileAccessor fileAccessor) {
        this.fileAccessor = requireNonNull(
            fileAccessor,
            "fileAccessor is null"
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
        return ImmutableSet.of(new McapMetadataFunction(fileAccessor));
    }

    @Override
    public void shutdown() {
        // No resources to clean up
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

    public TableFunctionSplitProcessor getTableFunctionSplitProcessor(
        ConnectorSession session,
        ConnectorTableFunctionHandle functionHandle,
        io.trino.spi.connector.ConnectorSplit split,
        List<Type> outputTypes
    ) {
        if (!(functionHandle instanceof McapMetadataFunctionHandle)) {
            throw new IllegalArgumentException(
                "Unsupported function handle: " + functionHandle
            );
        }
        if (!(split instanceof McapMetadataFunctionSplit)) {
            throw new IllegalArgumentException("Unsupported split: " + split);
        }

        McapMetadataFunctionHandle mcapHandle =
            (McapMetadataFunctionHandle) functionHandle;
        McapMetadataFunctionSplit mcapSplit = (McapMetadataFunctionSplit) split;

        return new McapMetadataFunctionProcessor(
            session,
            fileAccessor,
            mcapSplit.getPath(),
            outputTypes
        );
    }
}
