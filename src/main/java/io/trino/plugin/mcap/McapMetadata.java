package io.trino.plugin.mcap;

import java.util.List;
import java.util.Map;
import java.util.Objects;

import static java.util.Objects.requireNonNull;

public class McapMetadata
{
    private final String filePath;
    private final long fileSizeBytes;
    private final long messageCount;
    private final long startTimeNs;
    private final long endTimeNs;
    private final List<Channel> channels;
    private final Map<String, Map<String, String>> metadata;

    public McapMetadata(
            String filePath,
            long fileSizeBytes,
            long messageCount,
            long startTimeNs,
            long endTimeNs,
            List<Channel> channels,
            Map<String, Map<String, String>> metadata)
    {
        this.filePath = requireNonNull(filePath, "filePath is null");
        this.fileSizeBytes = fileSizeBytes;
        this.messageCount = messageCount;
        this.startTimeNs = startTimeNs;
        this.endTimeNs = endTimeNs;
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

    public long getMessageCount()
    {
        return messageCount;
    }

    public long getStartTimeNs()
    {
        return startTimeNs;
    }

    public long getEndTimeNs()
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
                messageCount == that.messageCount &&
                startTimeNs == that.startTimeNs &&
                endTimeNs == that.endTimeNs &&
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
