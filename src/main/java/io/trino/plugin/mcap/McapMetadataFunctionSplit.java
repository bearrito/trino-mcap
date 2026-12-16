package io.trino.plugin.mcap;

import static io.airlift.slice.SizeOf.estimatedSizeOf;
import static io.airlift.slice.SizeOf.instanceSize;
import static java.util.Objects.requireNonNull;

import com.fasterxml.jackson.annotation.JsonProperty;
import io.trino.spi.connector.ConnectorSplit;

public record McapMetadataFunctionSplit(@JsonProperty("path") String path)
        implements ConnectorSplit
{
    private static final int INSTANCE_SIZE = instanceSize(McapMetadataFunctionSplit.class);

    public McapMetadataFunctionSplit
    {
        requireNonNull(path, "path is null");
    }

    @Override
    public long getRetainedSizeInBytes()
    {
        // Required by Trino's memory accounting, e.g. with fault-tolerant execution
        return INSTANCE_SIZE + estimatedSizeOf(path);
    }
}
