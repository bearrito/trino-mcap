package io.trino.plugin.mcap;

import io.trino.filesystem.TrinoInput;
import io.trino.filesystem.TrinoInputFile;
import io.trino.plugin.mcap.McapFileBuilder.Body;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Map;

import static io.trino.plugin.mcap.McapFileBuilder.inputFile;
import static io.trino.plugin.mcap.McapErrorCode.MCAP_UNSUPPORTED_FILE;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class TestMcapReader
{
    private static final Path TEST_RESOURCES = Path.of("src/test/resources/mcap");

    @Test
    void testMinimalMcapFile()
            throws Exception
    {
        McapMetadata metadata = readFixture("minimal.mcap");

        assertThat(metadata.getFilePath()).isEqualTo("minimal.mcap");
        assertThat(metadata.getFileSizeBytes()).isEqualTo(Files.size(TEST_RESOURCES.resolve("minimal.mcap")));
        assertThat(metadata.getChannels()).isEmpty();
        assertThat(metadata.getMetadata()).isEmpty();
    }

    @Test
    void testMetadataOnlyMcapFile()
            throws Exception
    {
        McapMetadata metadata = readFixture("metadata-only.mcap");

        assertThat(metadata.getMetadata()).containsOnlyKeys("robot_info");
        assertThat(metadata.getMetadata().get("robot_info"))
                .containsEntry("robot_id", "R2D2")
                .containsEntry("version", "1.0.0");
    }

    @Test
    void testMetadataMultipleMcapFile()
            throws Exception
    {
        McapMetadata metadata = readFixture("metadata-multiple.mcap");

        assertThat(metadata.getMetadata()).containsOnlyKeys("robot_info", "session_info", "hardware_config");
        assertThat(metadata.getMetadata().get("robot_info")).containsEntry("robot_id", "C3PO");
        assertThat(metadata.getMetadata().get("session_info")).containsEntry("session_id", "session_12345");
        assertThat(metadata.getMetadata().get("hardware_config")).containsEntry("sensor_count", "5");
    }

    @Test
    void testSingleChannelMcapFile()
            throws Exception
    {
        McapMetadata metadata = readFixture("single-channel.mcap");

        assertThat(metadata.getChannels()).hasSize(1);
        Channel channel = metadata.getChannels().get(0);
        assertThat(channel.getTopic()).isEqualTo("/sensors/temperature");
        assertThat(channel.getMessageEncoding()).isEqualTo("json");
        assertThat(channel.getSchemaName()).isEqualTo("sensor_msgs/Temperature");

        assertThat(metadata.getMessageCount()).hasValue(5);
        assertThat(metadata.getStartTimeNs().getAsLong()).isGreaterThan(0);
        assertThat(metadata.getEndTimeNs().getAsLong()).isGreaterThan(metadata.getStartTimeNs().getAsLong());
    }

    @Test
    void testMultiChannelMcapFile()
            throws Exception
    {
        McapMetadata metadata = readFixture("multi-channel.mcap");

        assertThat(metadata.getChannels())
                .extracting(Channel::getTopic)
                .containsExactlyInAnyOrder("/sensors/temperature", "/robot/position", "/robot/status");
        assertThat(metadata.getMessageCount().getAsLong()).isGreaterThan(0);
        assertThat(metadata.getMetadata().get("recording_info")).containsEntry("robot_id", "BB8");
    }

    @Test
    void testFixturesAreReadFromTheSummaryWithoutScanning()
            throws Exception
    {
        for (String fixture : new String[] {"minimal.mcap", "metadata-only.mcap", "metadata-multiple.mcap", "single-channel.mcap", "multi-channel.mcap"}) {
            TrackingInputFile file = new TrackingInputFile(inputFile(Files.readAllBytes(TEST_RESOURCES.resolve(fixture))));

            new McapReader(file, fixture).readMetadata();

            assertThat(file.streamsOpened).as("sequential scans of %s", fixture).hasValue(0);
            assertThat(file.closed.get()).as("closed inputs of %s", fixture).isEqualTo(file.opened.get());
        }
    }

    @Test
    void testLargeFileReadsOnlyFooterSummaryAndMetadata()
            throws Exception
    {
        // 8 MiB of chunks, plus a chunk index group in the summary that must not be read
        McapFileBuilder builder = new McapFileBuilder();
        long metadataOffset = builder.position();
        builder.metadata("info", Map.of("k", "v"));
        long metadataLength = builder.position() - metadataOffset;
        for (int i = 0; i < 8; i++) {
            builder.chunk(1024 * 1024);
        }
        builder.dataEnd().startSummary();
        long schemaStart = builder.position();
        builder.schema(1, "pkg/Type");
        long channelStart = builder.position();
        builder.channel(1, 1, "/t");
        long statisticsStart = builder.position();
        builder.statistics(10, 1, 2, 1, 1);
        long indexStart = builder.position();
        builder.metadataIndex(metadataOffset, metadataLength, "info");
        long chunkIndexStart = builder.position();
        builder.record(0x08, new byte[64 * 1024]);
        long summaryOffsetsStart = builder.position();
        builder.startSummaryOffsets()
                .summaryOffset(0x03, schemaStart, channelStart - schemaStart)
                .summaryOffset(0x04, channelStart, statisticsStart - channelStart)
                .summaryOffset(0x0B, statisticsStart, indexStart - statisticsStart)
                .summaryOffset(0x0D, indexStart, chunkIndexStart - indexStart)
                .summaryOffset(0x08, chunkIndexStart, summaryOffsetsStart - chunkIndexStart);
        TrackingInputFile file = new TrackingInputFile(inputFile(builder.build()));

        McapMetadata metadata = new McapReader(file, "large.mcap").readMetadata();

        assertThat(metadata.getChannels()).extracting(Channel::getSchemaName).containsExactly("pkg/Type");
        assertThat(metadata.getMetadata()).isEqualTo(Map.of("info", Map.of("k", "v")));
        assertThat(metadata.getMessageCount()).hasValue(10);
        assertThat(file.streamsOpened).hasValue(0);
        assertThat(file.bytesRead.get()).isLessThan(1024);
    }

    @Test
    void testSummaryWithoutMetadataIndexFallsBackToScan()
            throws Exception
    {
        // Statistics say there is one metadata record but the summary does not index it
        byte[] file = new McapFileBuilder()
                .metadata("info", Map.of("k", "v"))
                .dataEnd()
                .startSummary()
                .statistics(0, 0, 0, 0, 1)
                .build();
        TrackingInputFile tracking = new TrackingInputFile(inputFile(file));

        McapMetadata metadata = new McapReader(tracking, "unindexed.mcap").readMetadata();

        assertThat(metadata.getMetadata()).isEqualTo(Map.of("info", Map.of("k", "v")));
        assertThat(tracking.streamsOpened).hasValue(1);
    }

    @Test
    void testChannelsOnlyInsideChunksWithIncompleteSummary()
    {
        byte[] file = new McapFileBuilder()
                .chunk()
                .dataEnd()
                .startSummary()
                .statistics(0, 0, 0, 2, 0)
                .build();

        assertThatThrownBy(() -> new McapReader(inputFile(file), "x.mcap").readMetadata())
                .isInstanceOfSatisfying(McapException.class, e ->
                        assertThat(e.getErrorCode()).isEqualTo(MCAP_UNSUPPORTED_FILE.toErrorCode()))
                .hasMessageContaining("does not list all channels (0 of 2)");
    }

    @Test
    void testChannelsOutsideSummaryWithoutStatisticsAreScanned()
            throws Exception
    {
        // No statistics, channel only in the (unchunked) data section, metadata indexed in the summary
        McapFileBuilder builder = new McapFileBuilder().channel(1, 0, "/topic");
        long metadataOffset = builder.position();
        builder.metadata("m", Map.of("k", "v"));
        long metadataLength = builder.position() - metadataOffset;
        builder.dataEnd().startSummary().metadataIndex(metadataOffset, metadataLength, "m");

        McapMetadata metadata = new McapReader(inputFile(builder.build()), "x.mcap").readMetadata();

        assertThat(metadata.getChannels()).extracting(Channel::getTopic).containsExactly("/topic");
        assertThat(metadata.getMetadata()).isEqualTo(Map.of("m", Map.of("k", "v")));
    }

    @Test
    void testChannelsOnlyInsideChunksWithoutStatistics()
    {
        // Summary holds a metadata index (reached via summary offsets) but no statistics or channels
        McapFileBuilder indexed = new McapFileBuilder();
        long metadataOffset = indexed.position();
        indexed.metadata("m", Map.of());
        long metadataLength = indexed.position() - metadataOffset;
        indexed.chunk().dataEnd().startSummary();
        long indexStart = indexed.position();
        indexed.metadataIndex(metadataOffset, metadataLength, "m");
        long indexLength = indexed.position() - indexStart;
        indexed.startSummaryOffsets().summaryOffset(0x0D, indexStart, indexLength);

        // Summary holds only a schema
        McapFileBuilder schemaOnly = new McapFileBuilder().chunk().dataEnd().startSummary().schema(1, "pkg/T");

        for (byte[] file : new byte[][] {indexed.build(), schemaOnly.build()}) {
            assertThatThrownBy(() -> new McapReader(inputFile(file), "x.mcap").readMetadata())
                    .isInstanceOfSatisfying(McapException.class, e ->
                            assertThat(e.getErrorCode()).isEqualTo(MCAP_UNSUPPORTED_FILE.toErrorCode()))
                    .hasMessageContaining("does not list all channels");
        }
    }

    @Test
    void testRepeatedMetadataIndexIsReadOnce()
            throws Exception
    {
        // 200 index entries for the same 64 KiB record used to read it 200 times
        McapFileBuilder builder = new McapFileBuilder();
        long metadataOffset = builder.position();
        builder.metadata("m", Map.of("k", "v".repeat(64 * 1024)));
        long metadataLength = builder.position() - metadataOffset;
        builder.dataEnd().startSummary().statistics(0, 0, 0, 0, 1);
        for (int i = 0; i < 200; i++) {
            builder.metadataIndex(metadataOffset, metadataLength, "m");
        }
        TrackingInputFile file = new TrackingInputFile(inputFile(builder.build()));

        new McapReader(file, "x.mcap").readMetadata();

        assertThat(file.bytesRead.get()).isLessThan(2 * metadataLength);
    }

    @Test
    void testRepeatedSummaryGroupDoesNotHideMissingMetadata()
            throws Exception
    {
        // Statistics say 2 metadata records; only "a" is indexed, but its group is listed twice
        McapFileBuilder builder = new McapFileBuilder();
        long aOffset = builder.position();
        builder.metadata("a", Map.of("k", "1"));
        long aLength = builder.position() - aOffset;
        builder.metadata("b", Map.of("k", "2")).dataEnd().startSummary();
        long statisticsStart = builder.position();
        builder.statistics(0, 0, 0, 0, 2);
        long indexStart = builder.position();
        builder.metadataIndex(aOffset, aLength, "a");
        long indexLength = builder.position() - indexStart;
        builder.startSummaryOffsets()
                .summaryOffset(0x0B, statisticsStart, indexStart - statisticsStart)
                .summaryOffset(0x0D, indexStart, indexLength)
                .summaryOffset(0x0D, indexStart, indexLength);

        McapMetadata metadata = new McapReader(inputFile(builder.build()), "x.mcap").readMetadata();

        assertThat(metadata.getMetadata()).containsOnlyKeys("a", "b");
    }

    @Test
    void testOverlappingSummaryGroups()
    {
        McapFileBuilder builder = new McapFileBuilder().dataEnd().startSummary();
        long channelStart = builder.position();
        builder.channel(1, 0, "/t");
        long channelLength = builder.position() - channelStart;
        builder.startSummaryOffsets()
                .summaryOffset(0x04, channelStart, channelLength)
                .summaryOffset(0x03, channelStart, channelLength);

        assertThatThrownBy(() -> new McapReader(inputFile(builder.build()), "x.mcap").readMetadata())
                .isInstanceOf(McapException.class)
                .hasMessageContaining("overlaps another group");
    }

    @Test
    void testMetadataIndexSpanningTwoRecords()
    {
        McapFileBuilder builder = new McapFileBuilder();
        long aOffset = builder.position();
        builder.metadata("a", Map.of()).metadata("hidden", Map.of("x", "y"));
        long bothLength = builder.position() - aOffset;
        builder.dataEnd().startSummary().metadataIndex(aOffset, bothLength, "a");

        assertThatThrownBy(() -> new McapReader(inputFile(builder.build()), "x.mcap").readMetadata())
                .isInstanceOf(McapException.class)
                .hasMessageContaining("metadata index for 'a' has length " + bothLength);
    }

    @Test
    void testLargeSummaryWithoutOffsetsIsStreamed()
            throws Exception
    {
        // Without summary offsets the summary includes a 2 MiB chunk index, which is skipped
        byte[] file = new McapFileBuilder()
                .dataEnd()
                .startSummary()
                .channel(1, 0, "/t")
                .statistics(3, 1, 2, 1, 0)
                .record(0x08, new byte[2 * 1024 * 1024])
                .build();
        TrackingInputFile tracking = new TrackingInputFile(inputFile(file));

        McapMetadata metadata = new McapReader(tracking, "x.mcap").readMetadata();

        assertThat(metadata.getChannels()).extracting(Channel::getTopic).containsExactly("/t");
        assertThat(metadata.getMessageCount()).hasValue(3);
        assertThat(tracking.streamsOpened).hasValue(1);
        assertThat(tracking.bytesRead.get()).isLessThan(64 * 1024);
    }

    @Test
    void testRetainedSizeBudget()
    {
        byte[] file = new McapFileBuilder()
                .metadata("a", Map.of("k", "x".repeat(600)))
                .metadata("b", Map.of("k", "x".repeat(600)))
                .build();

        assertThatThrownBy(() -> new McapReader(inputFile(file), "x.mcap", 1000).readMetadata())
                .isInstanceOfSatisfying(McapException.class, e ->
                        assertThat(e.getErrorCode()).isEqualTo(MCAP_UNSUPPORTED_FILE.toErrorCode()))
                .hasMessageContaining("larger than the 1000 byte limit");
    }

    @Test
    void testRetainedSizeIsNotDoubleCountedByFallbackScan()
            throws Exception
    {
        // The channel is both in the summary and the data section; the metadata needs a scan
        String topic = "/" + "t".repeat(600);
        byte[] file = new McapFileBuilder()
                .channel(1, 0, topic)
                .metadata("m", Map.of())
                .dataEnd()
                .startSummary()
                .channel(1, 0, topic)
                .statistics(0, 0, 0, 1, 1)
                .build();

        McapMetadata metadata = new McapReader(inputFile(file), "x.mcap", 1000).readMetadata();

        assertThat(metadata.getChannels()).hasSize(1);
        assertThat(metadata.getMetadata()).containsOnlyKeys("m");
    }

    @Test
    void testMetadataIndexOutsideDataSection()
    {
        McapFileBuilder builder = new McapFileBuilder().dataEnd().startSummary();
        builder.metadataIndex(builder.position(), 100, "info");

        assertThatThrownBy(() -> new McapReader(inputFile(builder.build()), "x.mcap").readMetadata())
                .isInstanceOf(McapException.class)
                .hasMessageContaining("metadata index for 'info' points outside the data section");
    }

    @Test
    void testMetadataIndexPointingAtOtherRecord()
    {
        McapFileBuilder builder = new McapFileBuilder();
        long channelOffset = builder.position();
        builder.channel(1, 0, "/t");
        long channelLength = builder.position() - channelOffset;
        builder.dataEnd().startSummary().metadataIndex(channelOffset, channelLength, "info");

        assertThatThrownBy(() -> new McapReader(inputFile(builder.build()), "x.mcap").readMetadata())
                .isInstanceOf(McapException.class)
                .hasMessageContaining("does not point at a metadata record");
    }

    @Test
    void testSummaryOffsetOutsideSummary()
    {
        McapFileBuilder builder = new McapFileBuilder().dataEnd().startSummary().statistics(0, 0, 0);
        builder.startSummaryOffsets().summaryOffset(0x0B, 8, 1000);

        assertThatThrownBy(() -> new McapReader(inputFile(builder.build()), "x.mcap").readMetadata())
                .isInstanceOf(McapException.class)
                .hasMessageContaining("summary offset for group 0x0b points outside the summary section");
    }

    @Test
    void testSummaryStartOutsideFile()
            throws Exception
    {
        byte[] file = new McapFileBuilder().build();
        // summary_start is the first footer field, 8 + 29 bytes from the end
        ByteBuffer.wrap(file).order(ByteOrder.LITTLE_ENDIAN).putLong(file.length - 8 - 20, 1L << 40);

        assertThatThrownBy(() -> new McapReader(inputFile(file), "x.mcap").readMetadata())
                .isInstanceOf(McapException.class)
                .hasMessageContaining("footer summary_start 1099511627776 is outside the file");
    }

    @Test
    void testInvalidMagicBytes()
    {
        assertThatThrownBy(() -> readFixture("invalid-magic.mcap"))
                .isInstanceOf(McapException.class)
                .hasMessageContaining("Invalid MCAP file invalid-magic.mcap: incorrect magic bytes");
    }

    @Test
    void testTruncatedFilesFail()
            throws Exception
    {
        byte[] full = Files.readAllBytes(TEST_RESOURCES.resolve("multi-channel.mcap"));
        for (int length : new int[] {42, 46, 500, full.length - 1}) {
            byte[] truncated = Arrays.copyOf(full, length);
            assertThatThrownBy(() -> new McapReader(inputFile(truncated), "truncated.mcap").readMetadata())
                    .as("cut at %s bytes", length)
                    .isInstanceOf(McapException.class)
                    .hasMessageContaining("truncated");
        }
    }

    @Test
    void testHugeRecordLengthInScannedFileFails()
    {
        // A file without a summary is scanned; adding this length to the position would overflow a long
        McapFileBuilder builder = new McapFileBuilder();
        long recordStart = builder.position();
        byte[] file = builder.channel(1, 0, "/t").build();
        ByteBuffer.wrap(file).order(ByteOrder.LITTLE_ENDIAN).putLong((int) recordStart + 1, Long.MAX_VALUE);

        assertThatThrownBy(() -> new McapReader(inputFile(file), "corrupt.mcap").readMetadata())
                .isInstanceOf(McapException.class)
                .hasMessageContaining("declares " + Long.MAX_VALUE + " bytes");
    }

    @Test
    void testIoErrorPropagates()
            throws Exception
    {
        TrinoInputFile delegate = inputFile(Files.readAllBytes(TEST_RESOURCES.resolve("multi-channel.mcap")));
        TrinoInputFile failing = new TrackingInputFile(delegate)
        {
            @Override
            public TrinoInput newInput()
            {
                return new TrinoInput()
                {
                    @Override
                    public void readFully(long position, byte[] buffer, int offset, int length)
                            throws IOException
                    {
                        throw new IOException("connection reset");
                    }

                    @Override
                    public int readTail(byte[] buffer, int offset, int length)
                            throws IOException
                    {
                        throw new IOException("connection reset");
                    }

                    @Override
                    public void close() {}
                };
            }
        };

        assertThatThrownBy(() -> new McapReader(failing, "failing.mcap").readMetadata())
                .isInstanceOf(IOException.class)
                .hasMessageContaining("connection reset");
    }

    @Test
    void testOversizedRecordIsRejectedBeforeReading()
    {
        // Scanned file whose metadata record claims more than the limit: only its header is present
        long length = McapReader.MAX_RECORD_BYTES + 1L;
        byte[] head = new McapFileBuilder().record(0x0C, new byte[0]).buildWithoutFooter();
        System.arraycopy(new Body().uint64(length).bytes(), 0, head, head.length - 8, 8);
        byte[] emptyFile = new McapFileBuilder().build();
        byte[] tail = Arrays.copyOfRange(emptyFile, emptyFile.length - 37, emptyFile.length); // footer with summary_start 0, closing magic

        assertThatThrownBy(() -> new McapReader(new SparseInputFile(head, tail, head.length + length + 1000), "big.mcap").readMetadata())
                .hasMessageContaining("over the " + McapReader.MAX_RECORD_BYTES + " byte limit")
                .isInstanceOfSatisfying(McapException.class, e ->
                        assertThat(e.getErrorCode()).isEqualTo(MCAP_UNSUPPORTED_FILE.toErrorCode()));
    }

    private static McapMetadata readFixture(String name)
            throws IOException
    {
        return new McapReader(inputFile(Files.readAllBytes(TEST_RESOURCES.resolve(name))), name).readMetadata();
    }

    /**
     * A large virtual file of which only the start and end exist.
     */
    private static final class SparseInputFile
            extends TrackingInputFile
    {
        private final byte[] head;
        private final byte[] tail;
        private final long length;

        SparseInputFile(byte[] head, byte[] tail, long length)
        {
            super(inputFile(head));
            this.head = head;
            this.tail = tail;
            this.length = length;
        }

        @Override
        public long length()
        {
            return length;
        }

        @Override
        public TrinoInput newInput()
        {
            return new TrinoInput()
            {
                @Override
                public void readFully(long position, byte[] buffer, int offset, int count)
                {
                    for (int i = 0; i < count; i++) {
                        long at = position + i;
                        long fromEnd = length - at;
                        buffer[offset + i] = at < head.length ? head[(int) at] : fromEnd <= tail.length ? tail[(int) (tail.length - fromEnd)] : 0;
                    }
                }

                @Override
                public int readTail(byte[] buffer, int offset, int count)
                {
                    readFully(length - count, buffer, offset, count);
                    return count;
                }

                @Override
                public void close() {}
            };
        }
    }
}
