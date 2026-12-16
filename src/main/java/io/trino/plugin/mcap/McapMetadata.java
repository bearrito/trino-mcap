package io.trino.plugin.mcap;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.OptionalLong;

import static java.util.Objects.requireNonNull;

public class McapMetadata
{
    private final String filePath;
    private final long fileSizeBytes;
    private final OptionalLong messageCount;
    private final OptionalLong startTimeNs;
    private final OptionalLong endTimeNs;
    private final List<Channel> channels;
    private final Map<String, Map<String, String>> metadata;

    public McapMetadata(
            String filePath,
            long fileSizeBytes,
            OptionalLong messageCount,
            OptionalLong startTimeNs,
            OptionalLong endTimeNs,
            List<Channel> channels,
            Map<String, Map<String, String>> metadata)
    {
        this.filePath = requireNonNull(filePath, "filePath is null");
        this.fileSizeBytes = fileSizeBytes;
        this.messageCount = requireNonNull(messageCount, "messageCount is null");
        this.startTimeNs = requireNonNull(startTimeNs, "startTimeNs is null");
        this.endTimeNs = requireNonNull(endTimeNs, "endTimeNs is null");
        this.channels = requireNonNull(channels, "channels is null");
        this.metadata = requireNonNull(metadata, "metadata is null");
    }

    public String getFilePath()
    {
        return filePath;
    }

    public long getFileSizeBytes()
    {
        return fileSizeBytes;
    }

    public OptionalLong getMessageCount()
    {
        return messageCount;
    }

    public OptionalLong getStartTimeNs()
    {
        return startTimeNs;
    }

    public OptionalLong getEndTimeNs()
    {
        return endTimeNs;
    }

    public List<Channel> getChannels()
    {
        return channels;
    }

    public Map<String, Map<String, String>> getMetadata()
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
        McapMetadata that = (McapMetadata) o;
        return fileSizeBytes == that.fileSizeBytes &&
                messageCount.equals(that.messageCount) &&
                startTimeNs.equals(that.startTimeNs) &&
                endTimeNs.equals(that.endTimeNs) &&
                Objects.equals(filePath, that.filePath) &&
                Objects.equals(channels, that.channels) &&
                Objects.equals(metadata, that.metadata);
    }

    @Override
    public int hashCode()
    {
        return Objects.hash(filePath, fileSizeBytes, messageCount, startTimeNs, endTimeNs, channels, metadata);
    }

    @Override
    public String toString()
    {
        return "McapMetadata{" +
                "filePath='" + filePath + '\'' +
                ", fileSizeBytes=" + fileSizeBytes +
                ", messageCount=" + messageCount +
                ", startTimeNs=" + startTimeNs +
                ", endTimeNs=" + endTimeNs +
                ", channels=" + channels +
                ", metadata=" + metadata +
                '}';
    }
}
