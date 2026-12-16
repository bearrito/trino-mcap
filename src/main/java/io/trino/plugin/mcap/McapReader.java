package io.trino.plugin.mcap;

import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Simple MCAP file reader that extracts metadata and channel information.
 * Does not deserialize message chunks.
 */
public class McapReader
{
    private static final byte[] MAGIC_BYTES = {(byte) 0x89, 'M', 'C', 'A', 'P', '0', '\r', '\n'};
    private static final int MAGIC_LENGTH = 8;

    // MCAP opcodes
    private static final byte OP_HEADER = 0x01;
    private static final byte OP_FOOTER = 0x02;
    private static final byte OP_SCHEMA = 0x03;
    private static final byte OP_CHANNEL = 0x04;
    private static final byte OP_MESSAGE = 0x05;
    private static final byte OP_CHUNK = 0x06;
    private static final byte OP_MESSAGE_INDEX = 0x07;
    private static final byte OP_CHUNK_INDEX = 0x08;
    private static final byte OP_ATTACHMENT = 0x09;
    private static final byte OP_ATTACHMENT_INDEX = 0x0A;
    private static final byte OP_STATISTICS = 0x0B;
    private static final byte OP_METADATA = 0x0C;
    private static final byte OP_METADATA_INDEX = 0x0D;
    private static final byte OP_SUMMARY_OFFSET = 0x0E;
    private static final byte OP_DATA_END = 0x0F;

    private final InputStream inputStream;
    private final long fileSize;
    private final Map<Integer, Schema> schemas = new HashMap<>();
    private final Map<Integer, Channel> channels = new HashMap<>();
    private final Map<String, Map<String, String>> metadata = new HashMap<>();
    private long messageCount = 0;
    private long startTimeNs = Long.MAX_VALUE;
    private long endTimeNs = 0;
    private long position = 0;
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
        // Verify magic bytes at start
        byte[] magic = inputStream.readNBytes(MAGIC_LENGTH);
        position = MAGIC_LENGTH;
        if (!isValidMagic(magic)) {
            throw corrupt("incorrect magic bytes");
        }

        // Read records until we hit the footer
        while (true) {
            Record record = readRecord();
            if (record == null) {
                // Every complete MCAP file ends with a footer, so reaching EOF first
                // means the file was cut off on a record boundary
                throw corrupt("truncated, no footer record found");
            }

            switch (record.opcode) {
                case OP_HEADER:
                    // Header is required but we don't need to process it for metadata
                    break;
                case OP_SCHEMA:
                    processSchema(record.data);
                    break;
                case OP_CHANNEL:
                    processChannel(record.data);
                    break;
                case OP_METADATA:
                    processMetadata(record.data);
                    break;
                case OP_STATISTICS:
                    processStatistics(record.data);
                    break;
                case OP_DATA_END:
                    // Reached data end, but continue reading summary section
                    break;
                case OP_MESSAGE:
                case OP_CHUNK:
                    // Skip message data - we only care about metadata
                    break;
                case OP_FOOTER:
                    // Reached footer
                    return buildMetadata(filePath);
                default:
                    // Unknown opcode, skip
                    break;
            }
        }
    }

    private McapException corrupt(String detail)
    {
        return new McapException(McapErrorCode.MCAP_CORRUPT_FILE, "Invalid MCAP file " + filePath + ": " + detail);
    }

    private boolean isValidMagic(byte[] magic)
    {
        if (magic.length != MAGIC_LENGTH) {
            return false;
        }
        for (int i = 0; i < MAGIC_LENGTH; i++) {
            if (magic[i] != MAGIC_BYTES[i]) {
                return false;
            }
        }
        return true;
    }

    private Record readRecord()
            throws IOException
    {
        // Read opcode (1 byte)
        int opcodeInt = inputStream.read();
        if (opcodeInt == -1) {
            return null; // EOF
        }
        byte opcode = (byte) opcodeInt;

        // Read record length (8 bytes, little-endian)
        // readNBytes blocks until all bytes arrive; plain read() may return
        // fewer bytes than requested, e.g. on S3/network streams
        byte[] lengthBytes = inputStream.readNBytes(8);
        if (lengthBytes.length != 8) {
            throw corrupt("truncated, incomplete record header for opcode 0x"
                    + Integer.toHexString(opcodeInt));
        }
        long recordLength = ByteBuffer.wrap(lengthBytes).order(ByteOrder.LITTLE_ENDIAN).getLong();

        // Check against the file size before reading or skipping: skip() on some
        // streams (e.g. FileInputStream) silently moves past end of file
        // Compare by subtraction: adding a corrupt, huge length to position could overflow
        long dataStart = position + 9;
        if (recordLength < 0 || recordLength > fileSize - dataStart) {
            throw corrupt("truncated, record with opcode 0x" + Integer.toHexString(opcodeInt)
                    + " at offset " + position + " declares " + recordLength + " bytes but file size is " + fileSize);
        }
        position = dataStart + recordLength;

        // Skip records we don't parse (chunks can be many MB) without buffering them
        if (!isParsedOpcode(opcode)) {
            inputStream.skipNBytes(recordLength);
            return new Record(opcode, null);
        }

        // Read record data
        if (recordLength > Integer.MAX_VALUE) {
            throw corrupt("record too large: " + recordLength + " bytes");
        }
        byte[] data = inputStream.readNBytes((int) recordLength);
        if (data.length != recordLength) {
            throw corrupt("truncated, expected " + recordLength + " record bytes, got " + data.length);
        }

        return new Record(opcode, data);
    }

    private static boolean isParsedOpcode(byte opcode)
    {
        return opcode == OP_SCHEMA
                || opcode == OP_CHANNEL
                || opcode == OP_METADATA
                || opcode == OP_STATISTICS;
    }

    private void processSchema(byte[] data)
            throws IOException
    {
        ByteBuffer buffer = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN);

        int schemaId = buffer.getShort() & 0xFFFF;
        String name = readString(buffer);
        String encoding = readString(buffer);
        int dataLength = buffer.getInt();
        byte[] schemaData = new byte[dataLength];
        buffer.get(schemaData);

        schemas.put(schemaId, new Schema(schemaId, name, encoding, schemaData));
    }

    private void processChannel(byte[] data)
            throws IOException
    {
        ByteBuffer buffer = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN);

        int channelId = buffer.getShort() & 0xFFFF;
        int schemaId = buffer.getShort() & 0xFFFF;
        String topic = readString(buffer);
        String messageEncoding = readString(buffer);
        Map<String, String> metadata = readMetadataMap(buffer);

        Schema schema = schemas.get(schemaId);
        String schemaName = schema != null ? schema.name : "";

        channels.put(channelId, new Channel(channelId, topic, messageEncoding, schemaId, schemaName, metadata));
    }

    private void processMetadata(byte[] data)
            throws IOException
    {
        ByteBuffer buffer = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN);

        String name = readString(buffer);
        Map<String, String> metadataMap = readMetadataMap(buffer);

        metadata.put(name, metadataMap);
    }

    private void processStatistics(byte[] data)
            throws IOException
    {
        ByteBuffer buffer = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN);

        messageCount = buffer.getLong();
        int schemaCount = buffer.getShort() & 0xFFFF;
        int channelCount = buffer.getInt();
        int attachmentCount = buffer.getInt();
        int metadataCount = buffer.getInt();
        int chunkCount = buffer.getInt();
        startTimeNs = buffer.getLong();
        endTimeNs = buffer.getLong();

        // Rest of statistics contain channel message counts which we skip for now
    }

    private String readString(ByteBuffer buffer)
    {
        int length = buffer.getInt();
        if (length == 0) {
            return "";
        }
        byte[] bytes = new byte[length];
        buffer.get(bytes);
        return new String(bytes, StandardCharsets.UTF_8);
    }

    private Map<String, String> readMetadataMap(ByteBuffer buffer)
    {
        Map<String, String> map = new HashMap<>();
        // Read the total length of the map data
        int mapLength = buffer.getInt();

        if (mapLength == 0) {
            return map;
        }

        // Mark start and end positions
        int startPosition = buffer.position();
        int endPosition = startPosition + mapLength;

        // Read key-value pairs until we've consumed all the map data
        while (buffer.position() < endPosition) {
            String key = readString(buffer);
            String value = readString(buffer);
            map.put(key, value);
        }

        // Ensure we're at the correct position
        if (buffer.position() != endPosition) {
            buffer.position(endPosition);
        }

        return map;
    }

    private McapMetadata buildMetadata(String filePath)
    {
        return new McapMetadata(
                filePath,
                fileSize,
                messageCount,
                startTimeNs,
                endTimeNs,
                new ArrayList<>(channels.values()),
                metadata);
    }

    private static class Record
    {
        final byte opcode;
        final byte[] data;

        Record(byte opcode, byte[] data)
        {
            this.opcode = opcode;
            this.data = data;
        }
    }

    private static class Schema
    {
        final int id;
        final String name;
        final String encoding;
        final byte[] data;

        Schema(int id, String name, String encoding, byte[] data)
        {
            this.id = id;
            this.name = name;
            this.encoding = encoding;
            this.data = data;
        }
    }
}
