package io.trino.plugin.mcap;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayInputStream;
import java.io.FileInputStream;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Arrays;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class TestMcapReader
{
    private static final String TEST_RESOURCES = "src/test/resources/mcap/";

    @Test
    void testMinimalMcapFile()
            throws Exception
    {
        Path filePath = Paths.get(TEST_RESOURCES + "minimal.mcap");
        long fileSize = Files.size(filePath);

        try (InputStream inputStream = new FileInputStream(filePath.toFile())) {
            McapReader reader = new McapReader(inputStream, fileSize);
            McapMetadata metadata = reader.readMetadata(filePath.toString());

            assertThat(metadata.getFilePath()).isEqualTo(filePath.toString());
            assertThat(metadata.getFileSizeBytes()).isEqualTo(fileSize);
            assertThat(metadata.getChannels()).isEmpty();
            assertThat(metadata.getMetadata()).isEmpty();
        }
    }

    @Test
    void testMetadataOnlyMcapFile()
            throws Exception
    {
        Path filePath = Paths.get(TEST_RESOURCES + "metadata-only.mcap");
        long fileSize = Files.size(filePath);

        try (InputStream inputStream = new FileInputStream(filePath.toFile())) {
            McapReader reader = new McapReader(inputStream, fileSize);
            McapMetadata metadata = reader.readMetadata(filePath.toString());

            assertThat(metadata.getFilePath()).isEqualTo(filePath.toString());
            assertThat(metadata.getMetadata()).hasSize(1);
            assertThat(metadata.getMetadata()).containsKey("robot_info");
            assertThat(metadata.getMetadata().get("robot_info")).containsEntry("robot_id", "R2D2");
            assertThat(metadata.getMetadata().get("robot_info")).containsEntry("version", "1.0.0");
        }
    }

    @Test
    void testMetadataMultipleMcapFile()
            throws Exception
    {
        Path filePath = Paths.get(TEST_RESOURCES + "metadata-multiple.mcap");
        long fileSize = Files.size(filePath);

        try (InputStream inputStream = new FileInputStream(filePath.toFile())) {
            McapReader reader = new McapReader(inputStream, fileSize);
            McapMetadata metadata = reader.readMetadata(filePath.toString());

            assertThat(metadata.getMetadata()).hasSize(3);
            assertThat(metadata.getMetadata()).containsKey("robot_info");
            assertThat(metadata.getMetadata()).containsKey("session_info");
            assertThat(metadata.getMetadata()).containsKey("hardware_config");

            assertThat(metadata.getMetadata().get("robot_info")).containsEntry("robot_id", "C3PO");
            assertThat(metadata.getMetadata().get("session_info")).containsEntry("session_id", "session_12345");
            assertThat(metadata.getMetadata().get("hardware_config")).containsEntry("sensor_count", "5");
        }
    }

    @Test
    void testSingleChannelMcapFile()
            throws Exception
    {
        Path filePath = Paths.get(TEST_RESOURCES + "single-channel.mcap");
        long fileSize = Files.size(filePath);

        try (InputStream inputStream = new FileInputStream(filePath.toFile())) {
            McapReader reader = new McapReader(inputStream, fileSize);
            McapMetadata metadata = reader.readMetadata(filePath.toString());

            assertThat(metadata.getChannels()).hasSize(1);

            Channel channel = metadata.getChannels().get(0);
            assertThat(channel.getTopic()).isEqualTo("/sensors/temperature");
            assertThat(channel.getMessageEncoding()).isEqualTo("json");
            assertThat(channel.getSchemaName()).isEqualTo("sensor_msgs/Temperature");

            // Statistics should show message count
            assertThat(metadata.getMessageCount()).hasValue(5);
            assertThat(metadata.getStartTimeNs().getAsLong()).isGreaterThan(0);
            assertThat(metadata.getEndTimeNs().getAsLong()).isGreaterThan(metadata.getStartTimeNs().getAsLong());
        }
    }

    @Test
    void testMultiChannelMcapFile()
            throws Exception
    {
        Path filePath = Paths.get(TEST_RESOURCES + "multi-channel.mcap");
        long fileSize = Files.size(filePath);

        try (InputStream inputStream = new FileInputStream(filePath.toFile())) {
            McapReader reader = new McapReader(inputStream, fileSize);
            McapMetadata metadata = reader.readMetadata(filePath.toString());

            assertThat(metadata.getChannels()).hasSize(3);
            assertThat(metadata.getMessageCount().getAsLong()).isGreaterThan(0);

            // Check we have the expected channels
            assertThat(metadata.getChannels())
                    .extracting(Channel::getTopic)
                    .containsExactlyInAnyOrder("/sensors/temperature", "/robot/position", "/robot/status");

            // Check metadata was included
            assertThat(metadata.getMetadata()).containsKey("recording_info");
            assertThat(metadata.getMetadata().get("recording_info")).containsEntry("robot_id", "BB8");
        }
    }

    @Test
    void testInvalidMagicBytes()
    {
        Path filePath = Paths.get(TEST_RESOURCES + "invalid-magic.mcap");

        assertThatThrownBy(() -> {
            long fileSize = Files.size(filePath);
            try (InputStream inputStream = new FileInputStream(filePath.toFile())) {
                McapReader reader = new McapReader(inputStream, fileSize);
                reader.readMetadata(filePath.toString());
            }
        })
        .isInstanceOf(McapException.class)
        .hasMessageContaining("Invalid MCAP file");
    }

    @Test
    void testStreamReturningShortReads()
            throws Exception
    {
        // Network streams (e.g. S3) may return fewer bytes than requested per read() call
        Path filePath = Paths.get(TEST_RESOURCES + "multi-channel.mcap");
        long fileSize = Files.size(filePath);

        try (InputStream inputStream = new OneByteAtATimeInputStream(new FileInputStream(filePath.toFile()))) {
            McapReader reader = new McapReader(inputStream, fileSize);
            McapMetadata metadata = reader.readMetadata(filePath.toString());

            assertThat(metadata.getChannels()).hasSize(3);
            assertThat(metadata.getMetadata()).containsKey("recording_info");
        }
    }

    @Test
    void testTruncatedRecordHeaderFails()
            throws Exception
    {
        // The second record starts at byte 42; cut the file 4 bytes into its 9-byte header
        byte[] full = Files.readAllBytes(Paths.get(TEST_RESOURCES + "multi-channel.mcap"));
        byte[] truncated = Arrays.copyOf(full, 46);

        McapReader reader = new McapReader(new ByteArrayInputStream(truncated), truncated.length);
        assertThatThrownBy(() -> reader.readMetadata("truncated.mcap"))
                .isInstanceOf(McapException.class)
                .hasMessageContaining("truncated");
    }

    @Test
    void testIoErrorPropagates()
            throws Exception
    {
        byte[] full = Files.readAllBytes(Paths.get(TEST_RESOURCES + "multi-channel.mcap"));
        InputStream failing = new FilterInputStream(new ByteArrayInputStream(full))
        {
            private int remaining = 100;

            @Override
            public int read()
                    throws IOException
            {
                checkRemaining(1);
                return super.read();
            }

            @Override
            public int read(byte[] b, int off, int len)
                    throws IOException
            {
                checkRemaining(len);
                return super.read(b, off, len);
            }

            private void checkRemaining(int len)
                    throws IOException
            {
                remaining -= len;
                if (remaining < 0) {
                    throw new IOException("connection reset");
                }
            }
        };

        McapReader reader = new McapReader(failing, full.length);
        assertThatThrownBy(() -> reader.readMetadata("failing.mcap"))
                .isInstanceOf(IOException.class)
                .hasMessageContaining("connection reset");
    }

    @Test
    void testTruncatedInsideSkippedChunkFails(@TempDir Path tempDir)
            throws Exception
    {
        // The chunk record spans bytes 145-786. Chunks are skipped rather than read, and
        // FileInputStream.skip() does not detect end of file, so this needs the size check.
        byte[] full = Files.readAllBytes(Paths.get(TEST_RESOURCES + "multi-channel.mcap"));
        Path truncated = tempDir.resolve("truncated.mcap");
        Files.write(truncated, Arrays.copyOf(full, 500));

        try (InputStream inputStream = new FileInputStream(truncated.toFile())) {
            McapReader reader = new McapReader(inputStream, Files.size(truncated));
            assertThatThrownBy(() -> reader.readMetadata(truncated.toString()))
                    .isInstanceOf(McapException.class)
                    .hasMessageContaining("truncated");
        }
    }

    @Test
    void testTruncatedOnRecordBoundaryFails()
            throws Exception
    {
        // The second record starts at byte 42, so this file is the magic plus one whole record
        byte[] full = Files.readAllBytes(Paths.get(TEST_RESOURCES + "multi-channel.mcap"));
        byte[] truncated = Arrays.copyOf(full, 42);

        McapReader reader = new McapReader(new ByteArrayInputStream(truncated), truncated.length);
        assertThatThrownBy(() -> reader.readMetadata("truncated.mcap"))
                .isInstanceOf(McapException.class)
                .hasMessageContaining("no footer record found");
    }

    @Test
    void testHugeRecordLengthFails()
            throws Exception
    {
        // Adding this length to the current position overflows a long
        byte[] corrupt = Files.readAllBytes(Paths.get(TEST_RESOURCES + "multi-channel.mcap"));
        ByteBuffer.wrap(corrupt).order(ByteOrder.LITTLE_ENDIAN).putLong(43, Long.MAX_VALUE);

        McapReader reader = new McapReader(new ByteArrayInputStream(corrupt), corrupt.length);
        assertThatThrownBy(() -> reader.readMetadata("corrupt.mcap"))
                .isInstanceOf(McapException.class)
                .hasMessageContaining("declares " + Long.MAX_VALUE + " bytes");
    }

    private static class OneByteAtATimeInputStream
            extends FilterInputStream
    {
        OneByteAtATimeInputStream(InputStream in)
        {
            super(in);
        }

        @Override
        public int read(byte[] b, int off, int len)
                throws IOException
        {
            return super.read(b, off, Math.min(len, 1));
        }
    }
}
