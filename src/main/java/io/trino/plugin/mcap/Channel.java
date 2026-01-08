package io.trino.plugin.mcap;

import java.util.Map;
import java.util.Objects;

import static java.util.Objects.requireNonNull;

public class Channel
{
    private final int channelId;
    private final String topic;
    private final String messageEncoding;
    private final int schemaId;
    private final String schemaName;
    private final Map<String, String> metadata;

    public Channel(
            int channelId,
            String topic,
            String messageEncoding,
            int schemaId,
            String schemaName,
            Map<String, String> metadata)
    {
        this.channelId = channelId;
        this.topic = requireNonNull(topic, "topic is null");
        this.messageEncoding = requireNonNull(messageEncoding, "messageEncoding is null");
        this.schemaId = schemaId;
        this.schemaName = requireNonNull(schemaName, "schemaName is null");
        this.metadata = requireNonNull(metadata, "metadata is null");
    }

    public int getChannelId()
    {
        return channelId;
    }

    public String getTopic()
    {
        return topic;
    }

    public String getMessageEncoding()
    {
        return messageEncoding;
    }

    public int getSchemaId()
    {
        return schemaId;
    }

    public String getSchemaName()
    {
        return schemaName;
    }

    public Map<String, String> getMetadata()
    {
        return metadata;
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
        Channel channel = (Channel) o;
        return channelId == channel.channelId &&
                schemaId == channel.schemaId &&
                Objects.equals(topic, channel.topic) &&
                Objects.equals(messageEncoding, channel.messageEncoding) &&
                Objects.equals(schemaName, channel.schemaName) &&
                Objects.equals(metadata, channel.metadata);
    }

    @Override
    public int hashCode()
    {
        return Objects.hash(channelId, topic, messageEncoding, schemaId, schemaName, metadata);
    }

    @Override
    public String toString()
    {
        return "Channel{" +
                "channelId=" + channelId +
                ", topic='" + topic + '\'' +
                ", messageEncoding='" + messageEncoding + '\'' +
                ", schemaId=" + schemaId +
                ", schemaName='" + schemaName + '\'' +
                ", metadata=" + metadata +
                '}';
    }
}
