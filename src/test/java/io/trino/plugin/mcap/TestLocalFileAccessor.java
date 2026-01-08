package io.trino.plugin.mcap;

import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.nio.file.Paths;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class TestLocalFileAccessor
{
    private final LocalFileAccessor accessor = new LocalFileAccessor();
    private static final String TEST_FILE = "src/test/resources/mcap/minimal.mcap";

    @Test
    void testOpenFile()
            throws Exception
    {
        try (InputStream stream = accessor.openFile(TEST_FILE)) {
            assertThat(stream).isNotNull();
            assertThat(stream.read()).isNotEqualTo(-1); // Can read data
        }
    }

    @Test
    void testOpenFileWithFileProtocol()
            throws Exception
    {
        String absolutePath = Paths.get(TEST_FILE).toAbsolutePath().toString();
        try (InputStream stream = accessor.openFile("file://" + absolutePath)) {
            assertThat(stream).isNotNull();
            assertThat(stream.read()).isNotEqualTo(-1);
        }
    }

    @Test
    void testGetFileSize()
            throws Exception
    {
        long size = accessor.getFileSize(TEST_FILE);
        assertThat(size).isGreaterThan(0);
    }

    @Test
    void testExists()
    {
        assertThat(accessor.exists(TEST_FILE)).isTrue();
        assertThat(accessor.exists("nonexistent.mcap")).isFalse();
    }

    @Test
    void testFileNotFound()
    {
        assertThatThrownBy(() -> accessor.openFile("nonexistent.mcap"))
                .isInstanceOf(McapException.class)
                .hasMessageContaining("File not found");
    }

    @Test
    void testGetFileSizeNonexistent()
    {
        assertThatThrownBy(() -> accessor.getFileSize("nonexistent.mcap"))
                .isInstanceOf(McapException.class)
                .hasMessageContaining("File not found");
    }
}
