package io.trino.plugin.mcap;

import io.trino.filesystem.TrinoInput;
import io.trino.filesystem.TrinoInputFile;
import io.trino.filesystem.TrinoInputStream;

import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.OptionalLong;
import java.util.Set;
import java.util.TreeMap;

import static io.trino.plugin.mcap.McapErrorCode.MCAP_CORRUPT_FILE;
import static io.trino.plugin.mcap.McapErrorCode.MCAP_UNSUPPORTED_FILE;
import static java.util.Objects.requireNonNull;

/**
 * Reads the channel, metadata and statistics records of an MCAP file
 * (<a href="https://mcap.dev/spec">spec</a>). Message data is never read.
 *
 * <p>The reader follows the spec's layout rather than scanning the file: it reads the footer
 * from the end of the file, then only the summary groups it needs (via the summary offsets
 * when present), then each metadata record via its index. On object storage that is a handful
 * of ranged reads however large the file is. Only when a file has no summary, or the summary
 * is missing records the statistics say exist, does it fall back to scanning the data section.
 *
 * <p>The file is untrusted input: every length and offset inside it is checked against the
 * bytes that actually exist before anything is allocated, so a corrupt or malicious file fails
 * with {@link McapErrorCode#MCAP_CORRUPT_FILE} instead of exhausting memory.
 */
public class McapReader
{
    private static final byte[] MAGIC = {(byte) 0x89, 'M', 'C', 'A', 'P', '0', '\r', '\n'};
    private static final int RECORD_HEADER_LENGTH = 9; // opcode (1) + length (8)
    private static final int FOOTER_BODY_LENGTH = 20; // summary_start (8) + summary_offset_start (8) + summary_crc (4)
    private static final int FOOTER_RECORD_LENGTH = RECORD_HEADER_LENGTH + FOOTER_BODY_LENGTH;

    // Upper bound on any single buffered read (a record, a summary group, or the summary);
    // no legitimate file comes close for the records this reader needs
    static final int MAX_RECORD_BYTES = 64 * 1024 * 1024;

    // Default budget for the channel and metadata text kept for one file (approximate, in
    // characters), so a file of many large records cannot exhaust the worker's memory
    static final long DEFAULT_MAX_RETAINED_BYTES = 64 * 1024 * 1024;

    // A summary without summary offsets is read in one request up to this size, else streamed
    private static final int MAX_SINGLE_READ_SUMMARY = 1024 * 1024;

    private static final byte OP_FOOTER = 0x02;
    private static final byte OP_SCHEMA = 0x03;
    private static final byte OP_CHANNEL = 0x04;
    private static final byte OP_CHUNK = 0x06;
    private static final byte OP_STATISTICS = 0x0B;
    private static final byte OP_METADATA = 0x0C;
    private static final byte OP_METADATA_INDEX = 0x0D;
    private static final byte OP_SUMMARY_OFFSET = 0x0E;

    // Data section records this reader uses
    private static final Set<Byte> DATA_RECORDS = Set.of(OP_SCHEMA, OP_CHANNEL, OP_METADATA, OP_STATISTICS);
    // Summary groups holding the records this reader uses
    private static final Set<Byte> WANTED_GROUPS = Set.of(OP_SCHEMA, OP_CHANNEL, OP_STATISTICS, OP_METADATA_INDEX);

    private final TrinoInputFile inputFile;
    private final String filePath;
    private final Map<Integer, String> schemaNames = new TreeMap<>();
    private final Map<Integer, ChannelRecord> channels = new TreeMap<>();
    private final Map<String, Map<String, String>> metadata = new LinkedHashMap<>();
    // Keyed by offset: an index record repeated in the file must not be read or counted twice
    private final Map<Long, MetadataIndex> metadataIndexes = new LinkedHashMap<>();
    private final List<SummaryOffset> summaryOffsets = new ArrayList<>();
    private Statistics statistics;
    private long fileSize;
    private final long maxRetainedBytes;
    private long channelBytes;
    private long metadataBytes;

    public McapReader(TrinoInputFile inputFile, String filePath)
    {
        this(inputFile, filePath, DEFAULT_MAX_RETAINED_BYTES);
    }

    McapReader(TrinoInputFile inputFile, String filePath, long maxRetainedBytes)
    {
        this.inputFile = requireNonNull(inputFile, "inputFile is null");
        this.filePath = requireNonNull(filePath, "filePath is null");
        this.maxRetainedBytes = maxRetainedBytes;
    }

    public McapMetadata readMetadata()
            throws IOException
    {
        fileSize = inputFile.length();
        if (fileSize < MAGIC.length) {
            throw corrupt("truncated, expected 8 bytes of opening magic, got " + fileSize);
        }
        try (TrinoInput input = inputFile.newInput()) {
            checkMagic(read(input, 0, MAGIC.length));
            if (fileSize < 2L * MAGIC.length + FOOTER_RECORD_LENGTH) {
                throw corrupt("truncated, " + fileSize + " bytes is too short to hold a footer");
            }

            long footerStart = fileSize - MAGIC.length - FOOTER_RECORD_LENGTH;
            ByteBuffer tail = littleEndian(read(input, footerStart, FOOTER_RECORD_LENGTH + MAGIC.length));
            if (!Arrays.equals(Arrays.copyOfRange(tail.array(), FOOTER_RECORD_LENGTH, tail.capacity()), MAGIC)) {
                throw corrupt("no closing magic at end of file, the file is truncated or not MCAP");
            }
            byte opcode = tail.get();
            long length = tail.getLong();
            if (opcode != OP_FOOTER || length != FOOTER_BODY_LENGTH) {
                throw corrupt("no footer record before the closing magic at offset " + footerStart);
            }
            long summaryStart = tail.getLong();
            long summaryOffsetStart = tail.getLong();

            if (summaryStart == 0) {
                if (scan(MAGIC.length, footerStart, DATA_RECORDS)) {
                    // Channel and schema records are then only inside the chunks, which are
                    // compressed and not read, so returning no channels would be silently wrong
                    throw unsupported("it has chunks but no summary section, so its channels cannot be read without decompressing every chunk");
                }
                return buildMetadata();
            }

            readSummary(input, summaryStart, summaryOffsetStart, footerStart);
            readIndexedMetadata(input, summaryStart);
            if (summaryIsIncomplete()) {
                metadata.clear();
                metadataBytes = 0;
                boolean sawChunk = scan(MAGIC.length, summaryStart, DATA_RECORDS);
                boolean channelsMissing = statistics == null ? channels.isEmpty() : channels.size() < statistics.channelCount();
                if (sawChunk && channelsMissing) {
                    throw unsupported("its summary does not list all channels"
                            + (statistics == null ? "" : " (" + channels.size() + " of " + statistics.channelCount() + ")")
                            + " and the rest are inside chunks, which are not read");
                }
            }
            return buildMetadata();
        }
    }

    private void readSummary(TrinoInput input, long summaryStart, long summaryOffsetStart, long footerStart)
            throws IOException
    {
        if (summaryStart < MAGIC.length || summaryStart > footerStart) {
            throw corrupt("footer summary_start " + summaryStart + " is outside the file");
        }
        if (summaryOffsetStart == 0) {
            // Without offsets the summary also holds the chunk and message indexes, which can be
            // large: stream it then, keeping only the records this reader uses
            if (footerStart - summaryStart <= MAX_SINGLE_READ_SUMMARY) {
                parseRecords(read(input, summaryStart, footerStart - summaryStart), summaryStart);
            }
            else {
                scan(summaryStart, footerStart, WANTED_GROUPS);
            }
            return;
        }
        if (summaryOffsetStart < summaryStart || summaryOffsetStart > footerStart) {
            throw corrupt("footer summary_offset_start " + summaryOffsetStart + " is outside the summary section");
        }

        // Summary offsets say where each group of summary records is, so the chunk and
        // attachment indexes (the bulk of a large file's summary) are never read
        parseRecords(read(input, summaryOffsetStart, footerStart - summaryOffsetStart), summaryOffsetStart);
        List<SummaryOffset> groups = summaryOffsets.stream()
                .filter(group -> WANTED_GROUPS.contains(group.opcode()))
                .distinct()
                .sorted(Comparator.comparingLong(SummaryOffset::start))
                .toList();
        long previousEnd = summaryStart;
        for (SummaryOffset group : groups) {
            if (group.start() < summaryStart || group.length() < 0 || group.length() > summaryOffsetStart - group.start()) {
                throw corrupt("summary offset for group " + hex(group.opcode()) + " points outside the summary section");
            }
            // Overlapping groups would make the same bytes be read and counted more than once
            if (group.start() < previousEnd) {
                throw corrupt("summary offset for group " + hex(group.opcode()) + " overlaps another group");
            }
            previousEnd = group.start() + group.length();
            parseRecords(read(input, group.start(), group.length()), group.start());
        }
    }

    private void readIndexedMetadata(TrinoInput input, long dataEnd)
            throws IOException
    {
        for (MetadataIndex index : metadataIndexes.values()) {
            if (index.offset() < MAGIC.length || index.length() < RECORD_HEADER_LENGTH || index.length() > dataEnd - index.offset()) {
                throw corrupt("metadata index for '" + index.name() + "' points outside the data section");
            }
            ByteBuffer record = littleEndian(read(input, index.offset(), index.length()));
            byte opcode = record.get();
            if (opcode != OP_METADATA) {
                throw corrupt("metadata index for '" + index.name() + "' does not point at a metadata record");
            }
            // The index must describe exactly one record, so it cannot smuggle in others
            long bodyLength = record.getLong();
            if (bodyLength != index.length() - RECORD_HEADER_LENGTH) {
                throw corrupt("metadata index for '" + index.name() + "' has length " + index.length()
                        + " but the record at offset " + index.offset() + " is " + (RECORD_HEADER_LENGTH + bodyLength) + " bytes");
            }
            parseRecord(opcode, littleEndian(record.slice()), index.offset());
        }
    }

    /**
     * Whether records the statistics say exist are missing from the summary. Without statistics
     * there is no way to tell, so a summary without channels or without metadata indexes is
     * treated as incomplete: writers may leave either out of the summary.
     */
    private boolean summaryIsIncomplete()
    {
        if (statistics == null) {
            return metadataIndexes.isEmpty() || channels.isEmpty();
        }
        return metadataIndexes.size() < statistics.metadataCount() || channels.size() < statistics.channelCount();
    }

    /**
     * Reads the records between {@code start} and {@code end} sequentially, buffering only
     * those with the given opcodes and skipping the rest. Returns whether it saw a chunk.
     */
    private boolean scan(long start, long end, Set<Byte> parsedOpcodes)
            throws IOException
    {
        boolean sawChunk = false;
        try (TrinoInputStream stream = inputFile.newStream()) {
            stream.seek(start);
            long position = start;
            while (position < end) {
                long recordStart = position;
                if (end - recordStart < RECORD_HEADER_LENGTH) {
                    throw corrupt("truncated, incomplete record header at offset " + recordStart);
                }
                ByteBuffer header = littleEndian(readExactly(stream, RECORD_HEADER_LENGTH, "record header"));
                byte opcode = header.get();
                long length = header.getLong();
                // Compare by subtraction: adding a corrupt, huge length to position could overflow.
                // Checking before skipping matters too: skip() on some streams (e.g. FileInputStream)
                // silently moves past end of file.
                long bodyStart = recordStart + RECORD_HEADER_LENGTH;
                if (length < 0 || length > end - bodyStart) {
                    throw corrupt("record with opcode " + hex(opcode) + " at offset " + recordStart
                            + " declares " + length + " bytes but its section ends at offset " + end);
                }
                position = bodyStart + length;

                if (opcode == OP_FOOTER) {
                    throw corrupt("unexpected footer at offset " + recordStart + ", before the end of the file");
                }
                if (opcode == OP_CHUNK) {
                    sawChunk = true;
                }
                if (parsedOpcodes.contains(opcode)) {
                    checkReadSize(length, recordStart);
                    parseRecord(opcode, littleEndian(readExactly(stream, (int) length, "record body")), recordStart);
                }
                else {
                    // Chunks and messages can be large: skip them without buffering
                    stream.skipNBytes(length);
                }
            }
        }
        return sawChunk;
    }

    /**
     * Parses a run of whole records, such as a summary group.
     */
    private void parseRecords(byte[] bytes, long baseOffset)
    {
        ByteBuffer buffer = littleEndian(bytes);
        while (buffer.hasRemaining()) {
            long offset = baseOffset + buffer.position();
            if (buffer.remaining() < RECORD_HEADER_LENGTH) {
                throw corrupt("truncated record header at offset " + offset);
            }
            byte opcode = buffer.get();
            long length = buffer.getLong();
            if (length < 0 || length > buffer.remaining()) {
                throw corrupt("record with opcode " + hex(opcode) + " at offset " + offset + " declares " + length
                        + " bytes but only " + buffer.remaining() + " remain in its section");
            }
            ByteBuffer body = littleEndian(buffer.slice(buffer.position(), (int) length));
            buffer.position(buffer.position() + (int) length);
            parseRecord(opcode, body, offset);
        }
    }

    private void parseRecord(byte opcode, ByteBuffer body, long offset)
    {
        switch (opcode) {
            case OP_SCHEMA -> parseSchema(new Fields(body, "schema record at offset " + offset));
            case OP_CHANNEL -> parseChannel(new Fields(body, "channel record at offset " + offset));
            case OP_METADATA -> parseMetadata(new Fields(body, "metadata record at offset " + offset));
            case OP_STATISTICS -> parseStatistics(new Fields(body, "statistics record at offset " + offset));
            case OP_METADATA_INDEX -> parseMetadataIndex(new Fields(body, "metadata index record at offset " + offset));
            case OP_SUMMARY_OFFSET -> parseSummaryOffset(new Fields(body, "summary offset record at offset " + offset));
            default -> {} // records this reader does not use
        }
    }

    private void parseMetadataIndex(Fields fields)
    {
        long offset = fields.uint64();
        long length = fields.uint64();
        String name = fields.string("name");
        metadataIndexes.putIfAbsent(offset, new MetadataIndex(offset, length, name));
    }

    private void parseSummaryOffset(Fields fields)
    {
        byte groupOpcode = fields.uint8();
        long groupStart = fields.uint64();
        long groupLength = fields.uint64();
        summaryOffsets.add(new SummaryOffset(groupOpcode, groupStart, groupLength));
    }

    private void parseSchema(Fields fields)
    {
        int id = fields.uint16();
        String name = fields.string("name");
        fields.string("encoding");
        fields.skip(fields.length("data"));
        String previous = schemaNames.put(id, name);
        channelBytes += name.length() - (previous == null ? 0 : previous.length());
        checkRetained();
    }

    private void parseChannel(Fields fields)
    {
        int id = fields.uint16();
        int schemaId = fields.uint16();
        String topic = fields.string("topic");
        String messageEncoding = fields.string("message_encoding");
        Map<String, String> channelMetadata = fields.map("metadata");
        ChannelRecord channel = new ChannelRecord(id, schemaId, topic, messageEncoding, channelMetadata);
        ChannelRecord previous = channels.put(id, channel);
        channelBytes += channel.size() - (previous == null ? 0 : previous.size());
        checkRetained();
    }

    private void parseMetadata(Fields fields)
    {
        String name = fields.string("name");
        Map<String, String> values = fields.map("metadata");
        // Names need not be unique: merge rather than let a later record hide an earlier one
        metadata.computeIfAbsent(name, _ -> new LinkedHashMap<>()).putAll(values);
        metadataBytes += name.length() + size(values);
        checkRetained();
    }

    private void parseStatistics(Fields fields)
    {
        long messageCount = fields.uint64();
        fields.uint16(); // schema_count
        long channelCount = fields.uint32();
        fields.uint32(); // attachment_count
        long metadataCount = fields.uint32();
        fields.uint32(); // chunk_count
        long startTime = fields.uint64();
        long endTime = fields.uint64();
        statistics = new Statistics(messageCount, startTime, endTime, channelCount, metadataCount);
    }

    private McapMetadata buildMetadata()
    {
        List<Channel> channelList = new ArrayList<>(channels.size());
        for (ChannelRecord channel : channels.values()) {
            channelList.add(new Channel(
                    channel.id(),
                    channel.topic(),
                    channel.messageEncoding(),
                    channel.schemaId(),
                    schemaNames.getOrDefault(channel.schemaId(), ""),
                    channel.metadata()));
        }
        return new McapMetadata(
                filePath,
                fileSize,
                statistics == null ? OptionalLong.empty() : unsigned(statistics.messageCount()),
                statistics == null ? OptionalLong.empty() : unsigned(statistics.startTime()),
                statistics == null ? OptionalLong.empty() : unsigned(statistics.endTime()),
                channelList,
                metadata);
    }

    private byte[] read(TrinoInput input, long position, long length)
            throws IOException
    {
        checkReadSize(length, position);
        byte[] bytes = new byte[(int) length];
        input.readFully(position, bytes, 0, bytes.length);
        return bytes;
    }

    private void checkReadSize(long length, long position)
    {
        if (length > MAX_RECORD_BYTES) {
            throw unsupported(length + " bytes at offset " + position + " would have to be read at once, over the "
                    + MAX_RECORD_BYTES + " byte limit");
        }
    }

    private byte[] readExactly(InputStream stream, int length, String what)
            throws IOException
    {
        // readNBytes blocks until all bytes arrive; plain read() may return fewer,
        // e.g. on S3/network streams
        byte[] bytes = stream.readNBytes(length);
        if (bytes.length != length) {
            throw corrupt("truncated, expected " + length + " bytes of " + what + ", got " + bytes.length);
        }
        return bytes;
    }

    private void checkMagic(byte[] magic)
    {
        if (!Arrays.equals(magic, MAGIC)) {
            throw corrupt("incorrect magic bytes");
        }
    }

    private static ByteBuffer littleEndian(byte[] bytes)
    {
        return littleEndian(ByteBuffer.wrap(bytes));
    }

    private static ByteBuffer littleEndian(ByteBuffer buffer)
    {
        return buffer.order(ByteOrder.LITTLE_ENDIAN);
    }

    /**
     * Statistics are uint64; values of 2^63 and above do not fit a BIGINT and read as negative,
     * so they are reported as NULL rather than as a wrong number.
     */
    private static OptionalLong unsigned(long value)
    {
        return value < 0 ? OptionalLong.empty() : OptionalLong.of(value);
    }

    private void checkRetained()
    {
        if (channelBytes + metadataBytes > maxRetainedBytes) {
            throw unsupported("its channels and metadata are larger than the " + maxRetainedBytes + " byte limit");
        }
    }

    private static long size(Map<String, String> map)
    {
        long size = 0;
        for (Map.Entry<String, String> entry : map.entrySet()) {
            size += entry.getKey().length() + entry.getValue().length();
        }
        return size;
    }

    private McapException unsupported(String detail)
    {
        return new McapException(MCAP_UNSUPPORTED_FILE, "Unsupported MCAP file " + filePath + ": " + detail);
    }

    private McapException corrupt(String detail)
    {
        return new McapException(MCAP_CORRUPT_FILE, "Invalid MCAP file " + filePath + ": " + detail);
    }

    private static String hex(byte opcode)
    {
        return String.format("0x%02x", opcode & 0xFF);
    }

    /**
     * Bounds-checked little-endian field reader over one record body.
     */
    private final class Fields
    {
        private final ByteBuffer buffer;
        private final String record;

        Fields(ByteBuffer body, String record)
        {
            this.buffer = body;
            this.record = record;
        }

        byte uint8()
        {
            require(1, "field");
            return buffer.get();
        }

        int uint16()
        {
            require(2, "field");
            return buffer.getShort() & 0xFFFF;
        }

        long uint32()
        {
            require(4, "field");
            return Integer.toUnsignedLong(buffer.getInt());
        }

        long uint64()
        {
            require(8, "field");
            return buffer.getLong();
        }

        /**
         * Reads a uint32 length prefix and checks the bytes it declares are present.
         */
        int length(String field)
        {
            long length = uint32();
            if (length > buffer.remaining()) {
                throw corrupt(record + ": " + field + " length " + length + " exceeds the remaining " + buffer.remaining() + " bytes");
            }
            return (int) length;
        }

        String string(String field)
        {
            int length = length(field);
            ByteBuffer bytes = buffer.slice(buffer.position(), length);
            buffer.position(buffer.position() + length);
            try {
                return StandardCharsets.UTF_8.newDecoder().decode(bytes).toString();
            }
            catch (CharacterCodingException e) {
                throw corrupt(record + ": " + field + " is not valid UTF-8");
            }
        }

        Map<String, String> map(String field)
        {
            int length = length(field);
            int end = buffer.position() + length;
            Map<String, String> map = new LinkedHashMap<>();
            while (buffer.position() < end) {
                String key = string(field + " key");
                String value = string(field + " value");
                if (buffer.position() > end) {
                    throw corrupt(record + ": " + field + " entries run past the map's declared length");
                }
                map.put(key, value);
            }
            return map;
        }

        void skip(int length)
        {
            require(length, "field");
            buffer.position(buffer.position() + length);
        }

        private void require(int bytes, String what)
        {
            if (buffer.remaining() < bytes) {
                throw corrupt(record + " is too short: " + what + " needs " + bytes + " bytes, " + buffer.remaining() + " remain");
            }
        }
    }

    private record ChannelRecord(int id, int schemaId, String topic, String messageEncoding, Map<String, String> metadata)
    {
        long size()
        {
            return topic.length() + messageEncoding.length() + McapReader.size(metadata);
        }
    }

    private record MetadataIndex(long offset, long length, String name) {}

    private record SummaryOffset(byte opcode, long start, long length) {}

    private record Statistics(long messageCount, long startTime, long endTime, long channelCount, long metadataCount) {}
}
