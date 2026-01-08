package io.trino.plugin.mcap;

import io.trino.spi.connector.Connector;
import io.trino.spi.connector.ConnectorMetadata;
import io.trino.spi.connector.ConnectorSession;
import io.trino.spi.connector.ConnectorTransactionHandle;
import io.trino.spi.transaction.IsolationLevel;

import static java.util.Objects.requireNonNull;

public class McapConnector
        implements Connector
{
    private final FileAccessor fileAccessor;

    public McapConnector(FileAccessor fileAccessor)
    {
        this.fileAccessor = requireNonNull(fileAccessor, "fileAccessor is null");
    }

    @Override
    public ConnectorTransactionHandle beginTransaction(IsolationLevel isolationLevel, boolean readOnly, boolean autoCommit)
    {
        return McapTransactionHandle.INSTANCE;
    }

    @Override
    public ConnectorMetadata getMetadata(ConnectorSession session, ConnectorTransactionHandle transaction)
    {
        return new McapMetadata();
    }

    @Override
    public void shutdown()
    {
        // No resources to clean up
    }

    private static class McapMetadata
            implements ConnectorMetadata
    {
    }
}
