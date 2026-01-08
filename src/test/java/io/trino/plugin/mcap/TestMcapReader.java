package io.trino.plugin.mcap;

import org.junit.jupiter.api.Test;

import java.io.FileInputStream;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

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
            assertThat(metadata.getMessageCount()).isEqualTo(5);
            assertThat(metadata.getStartTimeNs()).isGreaterThan(0);
            assertThat(metadata.getEndTimeNs()).isGreaterThan(metadata.getStartTimeNs());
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
            assertThat(metadata.getMessageCount()).isGreaterThan(0);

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
}
