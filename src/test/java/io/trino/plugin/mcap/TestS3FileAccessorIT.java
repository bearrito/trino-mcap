package io.trino.plugin.mcap;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.io.InputStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Integration tests for S3FileAccessor using real MinIO container.
 */
@Testcontainers
class TestS3FileAccessorIT
{
    @Container
    static MinIOTestContainer minio = new MinIOTestContainer();

    private static S3FileAccessor accessor;

    @BeforeAll
    static void setup()
    {
        minio.uploadTestFiles();

        S3FileAccessorConfig config = S3FileAccessorConfig.fromConfig(
                minio.getS3ConfigProperties()).orElseThrow();
        accessor = new S3FileAccessor(config);
    }

    @Test
    void testOpenFile()
            throws Exception
    {
        String s3Uri = minio.getS3Uri("minimal.mcap");

        try (InputStream stream = accessor.openFile(s3Uri)) {
            assertThat(stream).isNotNull();
            // Verify we can read MCAP magic bytes
            byte[] magic = new byte[8];
            int read = stream.read(magic);
            assertThat(read).isEqualTo(8);
            // MCAP files start with 0x89 'M' 'C' 'A' 'P'
            assertThat(magic[1]).isEqualTo((byte) 'M');
            assertThat(magic[2]).isEqualTo((byte) 'C');
            assertThat(magic[3]).isEqualTo((byte) 'A');
            assertThat(magic[4]).isEqualTo((byte) 'P');
        }
    }

    @Test
    void testGetFileSize()
            throws Exception
    {
        String s3Uri = minio.getS3Uri("minimal.mcap");

        long size = accessor.getFileSize(s3Uri);

        assertThat(size).isGreaterThan(0);
    }

    @Test
    void testExists()
    {
        assertThat(accessor.exists(minio.getS3Uri("minimal.mcap"))).isTrue();
        assertThat(accessor.exists(minio.getS3Uri("nonexistent.mcap"))).isFalse();
    }

    @Test
    void testOpenFileNotFound()
    {
        String s3Uri = minio.getS3Uri("nonexistent.mcap");

        assertThatThrownBy(() -> accessor.openFile(s3Uri))
                .isInstanceOf(McapException.class)
                .hasMessageContaining("S3 file not found");
    }

    @Test
    void testGetFileSizeNotFound()
    {
        String s3Uri = minio.getS3Uri("nonexistent.mcap");

        assertThatThrownBy(() -> accessor.getFileSize(s3Uri))
                .isInstanceOf(McapException.class)
                .hasMessageContaining("S3 file not found");
    }

    @Test
    void testReadMcapMetadataFromS3()
            throws Exception
    {
        String s3Uri = minio.getS3Uri("minimal.mcap");

        long fileSize = accessor.getFileSize(s3Uri);
        try (InputStream stream = accessor.openFile(s3Uri)) {
            McapReader reader = new McapReader(stream, fileSize);
            McapMetadata metadata = reader.readMetadata(s3Uri);

            assertThat(metadata).isNotNull();
            assertThat(metadata.getFilePath()).isEqualTo(s3Uri);
            assertThat(metadata.getFileSizeBytes()).isEqualTo(fileSize);
        }
    }
}
