package io.trino.plugin.mcap;

import static java.util.Objects.requireNonNull;

import com.fasterxml.jackson.annotation.JsonProperty;
import io.trino.spi.function.table.ConnectorTableFunctionHandle;

public record McapMetadataFunctionHandle(@JsonProperty("path") String path)
        implements ConnectorTableFunctionHandle
{
    public McapMetadataFunctionHandle
    {
        requireNonNull(path, "path is null");
    }
}
