package io.trino.plugin.mcap;

import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class TestMcapMetadataFunctionProcessor
{
    private static final String TEST_FILE = "src/test/resources/mcap/multi-channel.mcap";

    @Test
    void testStreamClosedAfterSuccessfulRead()
            throws Exception
    {
        AtomicBoolean closed = new AtomicBoolean();
        byte[] data = Files.readAllBytes(Paths.get(TEST_FILE));

        processor(data, closed).process();

        assertThat(closed).isTrue();
    }

    @Test
    void testStreamClosedAfterFailedRead()
    {
        AtomicBoolean closed = new AtomicBoolean();
        byte[] notMcap = "not an mcap file".getBytes();

        assertThatThrownBy(() -> processor(notMcap, closed).process())
                .isInstanceOf(McapException.class);
        assertThat(closed).isTrue();
    }

    private static McapMetadataFunctionProcessor processor(byte[] data, AtomicBoolean closed)
    {
        FileAccessor accessor = new FileAccessor()
        {
            @Override
            public InputStream openFile(String path)
            {
                return new FilterInputStream(new ByteArrayInputStream(data))
                {
                    @Override
                    public void close()
                            throws IOException
                    {
                        closed.set(true);
                        super.close();
                    }
                };
            }

            @Override
            public long getFileSize(String path)
            {
                return data.length;
            }

            @Override
            public boolean exists(String path)
            {
                return true;
            }
        };
        // The processor does not use the session
        return new McapMetadataFunctionProcessor(null, accessor, "test.mcap");
    }
}
