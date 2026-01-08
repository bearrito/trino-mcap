package io.trino.plugin.mcap;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.trino.spi.connector.ConnectorSplit;

import java.util.Objects;

import static java.util.Objects.requireNonNull;

public class McapMetadataFunctionSplit
        implements ConnectorSplit
{
    private final String path;

    @JsonCreator
    public McapMetadataFunctionSplit(@JsonProperty("path") String path)
    {
        this.path = requireNonNull(path, "path is null");
    }

    @JsonProperty
    public String getPath()
    {
        return path;
    }



    @Override
    public boolean equals(Object o)
    {
        if (this == o) {
            return true;
        }
        if (o == null || getClass() != o.getClass()) {
            return false;
        }
        McapMetadataFunctionSplit that = (McapMetadataFunctionSplit) o;
        return Objects.equals(path, that.path);
    }

    @Override
    public int hashCode()
    {
        return Objects.hash(path);
    }

    @Override
    public String toString()
    {
        return "McapMetadataFunctionSplit{path='" + path + "'}";
    }
}
