package io.trino.plugin.mcap;

import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.OptionalLong;
import java.util.TreeMap;

import static io.trino.plugin.mcap.McapErrorCode.MCAP_CORRUPT_FILE;
import static io.trino.plugin.mcap.McapErrorCode.MCAP_UNSUPPORTED_FILE;

/**
 * Reads the channel, metadata and statistics records of an MCAP file
 * (<a href="https://mcap.dev/spec">spec</a>). Message data is never read.
 *
 * <p>The file is untrusted input: every length inside it is checked against the bytes that
 * actually remain before anything is allocated, so a corrupt or malicious file fails with
 * {@link McapErrorCode#MCAP_CORRUPT_FILE} instead of exhausting memory.
 */
public class McapReader
{
    private static final byte[] MAGIC = {(byte) 0x89, 'M', 'C', 'A', 'P', '0', '\r', '\n'};
    private static final int RECORD_HEADER_LENGTH = 9; // opcode (1) + length (8)
    private static final int FOOTER_BODY_LENGTH = 20; // summary_start (8) + summary_offset_start (8) + summary_crc (4)

    // Records we parse are buffered whole; no legitimate schema, channel, metadata or
    // statistics record comes close to this
    static final int MAX_RECORD_BYTES = 64 * 1024 * 1024;

    private static final byte OP_FOOTER = 0x02;
    private static final byte OP_SCHEMA = 0x03;
    private static final byte OP_CHANNEL = 0x04;
    private static final byte OP_CHUNK = 0x06;
    private static final byte OP_STATISTICS = 0x0B;
    private static final byte OP_METADATA = 0x0C;

    private final InputStream inputStream;
    private final long fileSize;
    private final Map<Integer, String> schemaNames = new TreeMap<>();
    private final Map<Integer, ChannelRecord> channels = new TreeMap<>();
    private final Map<String, Map<String, String>> metadata = new LinkedHashMap<>();
    private Statistics statistics;
    private long position;
    private String filePath = "";

    public McapReader(InputStream inputStream, long fileSize)
    {
        this.inputStream = inputStream;
        this.fileSize = fileSize;
    }

    public McapMetadata readMetadata(String filePath)
            throws IOException
    {
        this.filePath = filePath;
        checkMagic(readExactly(MAGIC.length, "opening magic"));
        position = MAGIC.length;

        boolean sawChunk = false;
        while (true) {
            long recordStart = position;
            int opcodeInt = inputStream.read();
            if (opcodeInt == -1) {
                // Every complete MCAP file ends with a footer, so reaching EOF first
                // means the file was cut off on a record boundary
                throw corrupt("truncated, no footer record found");
            }
            byte opcode = (byte) opcodeInt;
            byte[] lengthBytes = inputStream.readNBytes(8);
            if (lengthBytes.length != 8) {
                throw corrupt("truncated, incomplete record header for opcode " + hex(opcode));
            }
            long length = ByteBuffer.wrap(lengthBytes).order(ByteOrder.LITTLE_ENDIAN).getLong();

            // Compare by subtraction: adding a corrupt, huge length to position could overflow.
            // Checking before skipping matters too: skip() on some streams (e.g. FileInputStream)
            // silently moves past end of file.
            long bodyStart = recordStart + RECORD_HEADER_LENGTH;
            if (length < 0 || length > fileSize - bodyStart) {
                throw corrupt("truncated, record with opcode " + hex(opcode) + " at offset " + recordStart
                        + " declares " + length + " bytes but file size is " + fileSize);
            }
            position = bodyStart + length;

            if (opcode == OP_FOOTER) {
                readFooter(length, recordStart, sawChunk);
                return buildMetadata();
            }
            if (opcode == OP_CHUNK) {
                sawChunk = true;
            }
            if (!isParsedOpcode(opcode)) {
                // Chunks and messages can be large: skip them without buffering
                inputStream.skipNBytes(length);
                continue;
            }
            if (length > MAX_RECORD_BYTES) {
                throw new McapException(MCAP_UNSUPPORTED_FILE, "Unsupported MCAP file " + filePath + ": record with opcode "
                        + hex(opcode) + " at offset " + recordStart + " is " + length + " bytes, over the "
                        + MAX_RECORD_BYTES + " byte limit");
            }
            parseRecord(opcode, readExactly((int) length, "record body"), recordStart);
        }
    }

    private void readFooter(long length, long recordStart, boolean sawChunk)
            throws IOException
    {
        if (length != FOOTER_BODY_LENGTH) {
            throw corrupt("footer at offset " + recordStart + " is " + length + " bytes, expected " + FOOTER_BODY_LENGTH);
        }
        if (fileSize - position != MAGIC.length) {
            throw corrupt("footer at offset " + recordStart + " is not followed by the closing magic at end of file");
        }
        ByteBuffer footer = ByteBuffer.wrap(readExactly(FOOTER_BODY_LENGTH, "footer")).order(ByteOrder.LITTLE_ENDIAN);
        long summaryStart = footer.getLong();
        checkMagic(readExactly(MAGIC.length, "closing magic"));

        if (summaryStart == 0 && sawChunk) {
            // Channel and schema records are then only inside the chunks, which are compressed
            // and not read, so returning no channels would be silently wrong
            throw new McapException(MCAP_UNSUPPORTED_FILE, "Unsupported MCAP file " + filePath
                    + ": it has chunks but no summary section, so its channels cannot be read without decompressing every chunk");
        }
    }

    private static boolean isParsedOpcode(byte opcode)
    {
        return opcode == OP_SCHEMA
                || opcode == OP_CHANNEL
                || opcode == OP_METADATA
                || opcode == OP_STATISTICS;
    }

    private void parseRecord(byte opcode, byte[] body, long offset)
    {
        switch (opcode) {
            case OP_SCHEMA -> parseSchema(new Fields(body, "schema record at offset " + offset));
            case OP_CHANNEL -> parseChannel(new Fields(body, "channel record at offset " + offset));
            case OP_METADATA -> parseMetadata(new Fields(body, "metadata record at offset " + offset));
            case OP_STATISTICS -> parseStatistics(new Fields(body, "statistics record at offset " + offset));
            default -> throw new IllegalArgumentException("Unexpected opcode " + hex(opcode));
        }
    }

    private void parseSchema(Fields fields)
    {
        int id = fields.uint16();
        String name = fields.string("name");
        fields.string("encoding");
        fields.skip(fields.length("data"));
        schemaNames.put(id, name);
    }

    private void parseChannel(Fields fields)
    {
        int id = fields.uint16();
        int schemaId = fields.uint16();
        String topic = fields.string("topic");
        String messageEncoding = fields.string("message_encoding");
        Map<String, String> channelMetadata = fields.map("metadata");
        channels.put(id, new ChannelRecord(id, schemaId, topic, messageEncoding, channelMetadata));
    }

    private void parseMetadata(Fields fields)
    {
        String name = fields.string("name");
        Map<String, String> values = fields.map("metadata");
        // Names need not be unique: merge rather than let a later record hide an earlier one
        metadata.computeIfAbsent(name, _ -> new LinkedHashMap<>()).putAll(values);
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
                statistics == null ? OptionalLong.empty() : OptionalLong.of(statistics.messageCount()),
                statistics == null ? OptionalLong.empty() : OptionalLong.of(statistics.startTime()),
                statistics == null ? OptionalLong.empty() : OptionalLong.of(statistics.endTime()),
                channelList,
                metadata);
    }

    private byte[] readExactly(int length, String what)
            throws IOException
    {
        // readNBytes blocks until all bytes arrive; plain read() may return fewer,
        // e.g. on S3/network streams
        byte[] bytes = inputStream.readNBytes(length);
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

        Fields(byte[] body, String record)
        {
            this.buffer = ByteBuffer.wrap(body).order(ByteOrder.LITTLE_ENDIAN);
            this.record = record;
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

    private record ChannelRecord(int id, int schemaId, String topic, String messageEncoding, Map<String, String> metadata) {}

    private record Statistics(long messageCount, long startTime, long endTime, long channelCount, long metadataCount) {}
}
