package io.trino.plugin.mcap;

import static java.util.Objects.requireNonNull;

import java.util.Map;

public record Channel(
        int channelId,
        String topic,
        String messageEncoding,
        int schemaId,
        String schemaName,
        Map<String, String> metadata)
{
    public Channel
    {
        requireNonNull(topic, "topic is null");
        requireNonNull(messageEncoding, "messageEncoding is null");
        requireNonNull(schemaName, "schemaName is null");
        requireNonNull(metadata, "metadata is null");
    }
}
