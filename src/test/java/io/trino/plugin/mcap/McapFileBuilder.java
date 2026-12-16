package io.trino.plugin.mcap;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.Map;

/**
 * Builds small MCAP files byte by byte, including deliberately malformed ones.
 */
final class McapFileBuilder
{
    static final byte[] MAGIC = {(byte) 0x89, 'M', 'C', 'A', 'P', '0', '\r', '\n'};

    private final ByteArrayOutputStream out = new ByteArrayOutputStream();
    private long summaryStart;

    McapFileBuilder()
    {
        out.writeBytes(MAGIC);
        record(0x01, new Body().string("").string("")); // header: profile, library
    }

    McapFileBuilder record(int opcode, Body body)
    {
        return record(opcode, body.bytes());
    }

    McapFileBuilder record(int opcode, byte[] body)
    {
        out.write(opcode);
        out.writeBytes(new Body().uint64(body.length).bytes());
        out.writeBytes(body);
        return this;
    }

    McapFileBuilder schema(int id, String name)
    {
        return record(0x03, new Body().uint16(id).string(name).string("jsonschema").uint32(2).raw(new byte[] {'{', '}'}));
    }

    McapFileBuilder channel(int id, int schemaId, String topic)
    {
        return record(0x04, new Body().uint16(id).uint16(schemaId).string(topic).string("json").map(Map.of()));
    }

    McapFileBuilder metadata(String name, Map<String, String> values)
    {
        return record(0x0C, new Body().string(name).map(values));
    }

    McapFileBuilder statistics(long messageCount, long startTime, long endTime)
    {
        return record(0x0B, new Body().uint64(messageCount).uint16(0).uint32(0).uint32(0).uint32(0).uint32(0)
                .uint64(startTime).uint64(endTime).uint32(0));
    }

    McapFileBuilder chunk()
    {
        return record(0x06, new byte[32]);
    }

    McapFileBuilder dataEnd()
    {
        return record(0x0F, new Body().uint32(0));
    }

    /**
     * Marks where the summary section starts; the footer will point here.
     */
    McapFileBuilder startSummary()
    {
        summaryStart = out.size();
        return this;
    }

    McapFileBuilder footer()
    {
        return record(0x02, new Body().uint64(summaryStart).uint64(0).uint32(0));
    }

    /**
     * Adds the footer and closing magic.
     */
    byte[] build()
    {
        footer();
        out.writeBytes(MAGIC);
        return out.toByteArray();
    }

    /**
     * The bytes written so far, without footer or closing magic.
     */
    byte[] buildWithoutFooter()
    {
        return out.toByteArray();
    }

    static final class Body
    {
        private final ByteArrayOutputStream out = new ByteArrayOutputStream();

        Body uint16(int value)
        {
            return raw(ByteBuffer.allocate(2).order(ByteOrder.LITTLE_ENDIAN).putShort((short) value).array());
        }

        Body uint32(long value)
        {
            return raw(ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt((int) value).array());
        }

        Body uint64(long value)
        {
            return raw(ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN).putLong(value).array());
        }

        Body string(String value)
        {
            byte[] bytes = value.getBytes(StandardCharsets.UTF_8);
            return uint32(bytes.length).raw(bytes);
        }

        Body map(Map<String, String> values)
        {
            Body entries = new Body();
            values.forEach((key, value) -> entries.string(key).string(value));
            byte[] bytes = entries.bytes();
            return uint32(bytes.length).raw(bytes);
        }

        Body raw(byte[] bytes)
        {
            out.writeBytes(bytes);
            return this;
        }

        byte[] bytes()
        {
            return out.toByteArray();
        }
    }
}
