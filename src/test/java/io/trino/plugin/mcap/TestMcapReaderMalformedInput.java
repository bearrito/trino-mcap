package io.trino.plugin.mcap;

import io.trino.plugin.mcap.McapFileBuilder.Body;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.Arrays;
import java.util.Map;

import static io.trino.plugin.mcap.McapErrorCode.MCAP_CORRUPT_FILE;
import static io.trino.plugin.mcap.McapErrorCode.MCAP_UNSUPPORTED_FILE;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Crafted files: each must fail with a clear MCAP error, never a raw JDK exception or a large
 * allocation, or must return results that are not silently wrong.
 */
class TestMcapReaderMalformedInput
{
    private static final int OP_SCHEMA = 0x03;
    private static final int OP_CHANNEL = 0x04;
    private static final int OP_METADATA = 0x0C;

    @Test
    void testHugeStringLengthDoesNotAllocate()
    {
        // A 14-byte record claiming a ~2 GB string used to allocate it before noticing
        byte[] file = new McapFileBuilder()
                .record(OP_METADATA, new Body().uint32(0x7FFFFFF7L).raw(new byte[] {'x', 'x'}))
                .build();

        assertCorrupt(file, "name length 2147483639 exceeds the remaining 2 bytes");
    }

    @Test
    void testSchemaDataLengthAboveSignedRange()
    {
        // uint32 0xFFFFFFFF was read as -1 and caused NegativeArraySizeException
        byte[] file = new McapFileBuilder()
                .record(OP_SCHEMA, new Body().uint16(1).string("s").string("e").uint32(0xFFFFFFFFL))
                .build();

        assertCorrupt(file, "data length 4294967295 exceeds the remaining 0 bytes");
    }

    @Test
    void testShortRecordsAreCorruptNotUnderflow()
    {
        assertCorrupt(new McapFileBuilder().record(OP_CHANNEL, new byte[2]).build(), "channel record at offset 25 is too short");
        assertCorrupt(new McapFileBuilder().record(OP_METADATA, new byte[0]).build(), "metadata record at offset 25 is too short");
    }

    @Test
    void testMapLengthBeyondRecord()
    {
        byte[] file = new McapFileBuilder()
                .record(OP_METADATA, new Body().string("m").uint32(0xFFFFFFFFL))
                .build();

        assertCorrupt(file, "metadata length 4294967295 exceeds");
    }

    @Test
    void testMapEntryRunningPastMapLength()
    {
        // The map declares 6 bytes but its first key and value take 10
        Body entries = new Body().string("a").string("b");
        byte[] file = new McapFileBuilder()
                .record(OP_METADATA, new Body().string("m").uint32(6).raw(entries.bytes()))
                .build();

        assertCorrupt(file, "entries run past the map's declared length");
    }

    @Test
    void testInvalidUtf8()
    {
        byte[] file = new McapFileBuilder()
                .record(OP_METADATA, new Body().uint32(2).raw(new byte[] {(byte) 0xC3, (byte) 0x28}).map(Map.of()))
                .build();

        assertCorrupt(file, "name is not valid UTF-8");
    }

    @Test
    void testMissingStatisticsAreAbsentNotMadeUp()
            throws IOException
    {
        byte[] file = new McapFileBuilder().channel(1, 0, "/t").dataEnd().build();

        McapMetadata metadata = read(file);

        assertThat(metadata.getChannels()).extracting(Channel::getTopic).containsExactly("/t");
        assertThat(metadata.getMessageCount()).isEmpty();
        assertThat(metadata.getStartTimeNs()).isEmpty();
        assertThat(metadata.getEndTimeNs()).isEmpty();
    }

    @Test
    void testStatisticsAreRead()
            throws IOException
    {
        byte[] file = new McapFileBuilder().dataEnd().startSummary().statistics(7, 100, 200).build();

        McapMetadata metadata = read(file);

        assertThat(metadata.getMessageCount()).hasValue(7);
        assertThat(metadata.getStartTimeNs()).hasValue(100);
        assertThat(metadata.getEndTimeNs()).hasValue(200);
    }

    @Test
    void testStatisticsAboveSignedRangeAreAbsent()
            throws IOException
    {
        byte[] file = new McapFileBuilder().dataEnd().startSummary().statistics(-1, 0x8000000000000000L, Long.MAX_VALUE).build();

        McapMetadata metadata = read(file);

        assertThat(metadata.getMessageCount()).isEmpty();
        assertThat(metadata.getStartTimeNs()).isEmpty();
        assertThat(metadata.getEndTimeNs()).hasValue(Long.MAX_VALUE);
    }

    @Test
    void testChunksWithoutSummaryAreUnsupported()
    {
        // Channels would only be inside the (compressed, unread) chunk: returning none would be wrong
        byte[] file = new McapFileBuilder().chunk().dataEnd().build();

        assertThatThrownBy(() -> read(file))
                .isInstanceOfSatisfying(McapException.class, e ->
                        assertThat(e.getErrorCode()).isEqualTo(MCAP_UNSUPPORTED_FILE.toErrorCode()))
                .hasMessageContaining("has chunks but no summary section");
    }

    @Test
    void testDuplicateMetadataNamesAreMerged()
            throws IOException
    {
        byte[] file = new McapFileBuilder()
                .metadata("info", Map.of("a", "1", "b", "old"))
                .metadata("info", Map.of("b", "2"))
                .build();

        assertThat(read(file).getMetadata().get("info")).containsExactlyInAnyOrderEntriesOf(Map.of("a", "1", "b", "2"));
    }

    @Test
    void testChannelSchemaNameAndOrder()
            throws IOException
    {
        byte[] file = new McapFileBuilder()
                .schema(1, "pkg/Type")
                .channel(2, 1, "/b")
                .channel(1, 9, "/a")
                .build();

        McapMetadata metadata = read(file);

        assertThat(metadata.getChannels()).extracting(Channel::getTopic).containsExactly("/a", "/b");
        assertThat(metadata.getChannels()).extracting(Channel::getSchemaName).containsExactly("", "pkg/Type");
    }

    @Test
    void testMissingClosingMagic()
    {
        byte[] file = new McapFileBuilder().build();

        assertCorrupt(Arrays.copyOf(file, file.length - 8), "no closing magic at end of file");
    }

    @Test
    void testCorruptClosingMagic()
    {
        byte[] file = new McapFileBuilder().build();
        file[file.length - 1] = 'X';

        assertCorrupt(file, "no closing magic at end of file");
    }

    @Test
    void testRecordsAfterFooter()
    {
        McapFileBuilder builder = new McapFileBuilder().footer().channel(1, 0, "/hidden");

        assertCorrupt(builder.build(), "unexpected footer at offset 25");
    }

    @Test
    void testFooterWithWrongLength()
    {
        byte[] file = new McapFileBuilder().record(0x02, new byte[12]).buildWithoutFooter();
        byte[] withMagic = Arrays.copyOf(file, file.length + 8);
        System.arraycopy(McapFileBuilder.MAGIC, 0, withMagic, file.length, 8);

        assertCorrupt(withMagic, "no footer record before the closing magic");
    }

    @Test
    void testFileShorterThanMagic()
    {
        assertCorrupt(new byte[] {(byte) 0x89, 'M'}, "truncated, expected 8 bytes of opening magic, got 2");
    }

    private static void assertCorrupt(byte[] file, String message)
    {
        assertThatThrownBy(() -> read(file))
                .isInstanceOfSatisfying(McapException.class, e ->
                        assertThat(e.getErrorCode()).isEqualTo(MCAP_CORRUPT_FILE.toErrorCode()))
                .hasMessageStartingWith("Invalid MCAP file crafted.mcap: ")
                .hasMessageContaining(message);
    }

    private static McapMetadata read(byte[] file)
            throws IOException
    {
        return new McapReader(McapFileBuilder.inputFile(file), "crafted.mcap").readMetadata();
    }
}
