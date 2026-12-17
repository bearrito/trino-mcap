package io.trino.plugin.mcap;

import static java.util.Objects.requireNonNull;

import java.util.List;
import java.util.Map;
import java.util.OptionalLong;

public record McapMetadata(
        String filePath,
        long fileSizeBytes,
        OptionalLong messageCount,
        OptionalLong startTimeNs,
        OptionalLong endTimeNs,
        List<Channel> channels,
        Map<String, Map<String, String>> metadata)
{
    public McapMetadata
    {
        requireNonNull(filePath, "filePath is null");
        requireNonNull(messageCount, "messageCount is null");
        requireNonNull(startTimeNs, "startTimeNs is null");
        requireNonNull(endTimeNs, "endTimeNs is null");
        requireNonNull(channels, "channels is null");
        requireNonNull(metadata, "metadata is null");
    }
}
