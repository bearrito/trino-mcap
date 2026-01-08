package io.trino.plugin.mcap;

import io.trino.spi.connector.ConnectorSplit;
import io.trino.spi.connector.ConnectorSplitSource;

import java.util.Collections;
import java.util.List;
import java.util.concurrent.CompletableFuture;

import static java.util.concurrent.CompletableFuture.completedFuture;

public class McapMetadataFunctionSplitSource
        implements ConnectorSplitSource
{
    private final String path;
    private boolean finished;

    public McapMetadataFunctionSplitSource(String path)
    {
        this.path = path;
        this.finished = false;
    }

    @Override
    public CompletableFuture<ConnectorSplitBatch> getNextBatch(int maxSize)
    {
        if (finished) {
            return completedFuture(new ConnectorSplitBatch(Collections.emptyList(), true));
        }

        finished = true;
        ConnectorSplit split = new McapMetadataFunctionSplit(path);
        return completedFuture(new ConnectorSplitBatch(List.of(split), true));
    }

    @Override
    public void close()
    {
        // Nothing to close
    }

    @Override
    public boolean isFinished()
    {
        return finished;
    }
}
