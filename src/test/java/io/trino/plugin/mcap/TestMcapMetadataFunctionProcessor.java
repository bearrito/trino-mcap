package io.trino.plugin.mcap;

import io.trino.filesystem.Location;
import io.trino.filesystem.TrinoFileSystem;
import io.trino.filesystem.TrinoInputFile;
import io.trino.filesystem.TrinoInputStream;
import io.trino.filesystem.local.LocalFileSystem;
import io.trino.filesystem.local.LocalFileSystemConfig;
import io.trino.filesystem.local.LocalInputFile;
import io.trino.spi.Page;
import io.trino.spi.function.table.TableFunctionProcessorState.Processed;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class TestMcapMetadataFunctionProcessor
{
    private static final Path ROOT = Path.of("src/test/resources/mcap").toAbsolutePath();
    private static final McapLocationResolver RESOLVER =
            new McapLocationResolver(Optional.of(new LocalFileSystemConfig().setLocation(ROOT)));

    @Test
    void testReadsLocalFile()
    {
        Processed state = (Processed) processor(ROOT + "/multi-channel.mcap").process();

        assertThat(state.getResult().getPositionCount()).isEqualTo(1);
    }

    @Test
    void testMissingStatisticsAreNull(@TempDir Path tempDir)
            throws IOException
    {
        Files.write(tempDir.resolve("no-stats.mcap"), new McapFileBuilder().channel(1, 0, "/t").build());
        McapLocationResolver resolver = new McapLocationResolver(Optional.of(new LocalFileSystemConfig().setLocation(tempDir)));
        var processor = new McapMetadataFunctionProcessor(new LocalFileSystem(tempDir), resolver, tempDir + "/no-stats.mcap");

        Page page = ((Processed) processor.process()).getResult();

        for (int column : new int[] {2, 3, 4}) {
            assertThat(page.getBlock(column).isNull(0)).as("column %s", column).isTrue();
        }
        assertThat(page.getBlock(1).isNull(0)).isFalse();
    }

    @Test
    void testFileNotFound()
    {
        assertThatThrownBy(() -> processor(ROOT + "/missing.mcap").process())
                .isInstanceOf(McapException.class)
                .hasMessageContaining("File not found: " + ROOT + "/missing.mcap")
                .extracting(e -> ((McapException) e).getErrorCode())
                .isEqualTo(McapErrorCode.MCAP_FILE_NOT_FOUND.toErrorCode());
    }

    @Test
    void testCorruptFileIsUserErrorNamingThePath()
    {
        String path = ROOT + "/invalid-magic.mcap";
        assertThatThrownBy(() -> processor(path).process())
                .isInstanceOf(McapException.class)
                .hasMessageContaining("Invalid MCAP file " + path)
                .extracting(e -> ((McapException) e).getErrorCode())
                .isEqualTo(McapErrorCode.MCAP_CORRUPT_FILE.toErrorCode());
    }

    @Test
    void testDisabledFilesystemGetsEnableHint()
    {
        TrinoFileSystem fileSystem = new LocalFileSystem(ROOT)
        {
            @Override
            public TrinoInputFile newInputFile(Location location)
            {
                throw new IllegalArgumentException("No factory for location: " + location);
            }
        };

        assertThatThrownBy(() -> new McapMetadataFunctionProcessor(fileSystem, RESOLVER, "s3://bucket/x.mcap").process())
                .isInstanceOf(McapException.class)
                .hasMessageContaining("fs.native-s3.enabled=true")
                .extracting(e -> ((McapException) e).getErrorCode())
                .isEqualTo(McapErrorCode.MCAP_FILESYSTEM_NOT_ENABLED.toErrorCode());
    }

    @Test
    void testOtherFilesystemArgumentErrorsAreInvalidPath()
    {
        assertThatThrownBy(() -> processor("local:///../outside.mcap").process())
                .isInstanceOf(McapException.class)
                .hasMessageContaining("Invalid path 'local:///../outside.mcap'")
                .hasMessageNotContaining("fs.native-s3.enabled")
                .extracting(e -> ((McapException) e).getErrorCode())
                .isEqualTo(McapErrorCode.MCAP_INVALID_PATH.toErrorCode());
    }

    @Test
    void testStreamClosedAfterSuccessfulRead()
    {
        assertStreamClosed("multi-channel.mcap", false);
    }

    @Test
    void testStreamClosedAfterFailedRead()
    {
        assertStreamClosed("invalid-magic.mcap", true);
    }

    private static void assertStreamClosed(String fileName, boolean expectFailure)
    {
        AtomicBoolean closed = new AtomicBoolean();
        TrinoFileSystem fileSystem = new LocalFileSystem(ROOT)
        {
            @Override
            public TrinoInputFile newInputFile(Location location)
            {
                return new LocalInputFile(location, ROOT.resolve(location.path()))
                {
                    @Override
                    public TrinoInputStream newStream()
                            throws IOException
                    {
                        return new CloseTrackingInputStream(super.newStream(), closed);
                    }
                };
            }
        };

        var processor = new McapMetadataFunctionProcessor(fileSystem, RESOLVER, ROOT + "/" + fileName);
        if (expectFailure) {
            assertThatThrownBy(processor::process).isInstanceOf(McapException.class);
        }
        else {
            processor.process();
        }
        assertThat(closed).isTrue();
    }

    private static McapMetadataFunctionProcessor processor(String path)
    {
        return new McapMetadataFunctionProcessor(new LocalFileSystem(ROOT), RESOLVER, path);
    }

    private static class CloseTrackingInputStream
            extends TrinoInputStream
    {
        private final TrinoInputStream delegate;
        private final AtomicBoolean closed;

        CloseTrackingInputStream(TrinoInputStream delegate, AtomicBoolean closed)
        {
            this.delegate = delegate;
            this.closed = closed;
        }

        @Override
        public long getPosition()
                throws IOException
        {
            return delegate.getPosition();
        }

        @Override
        public void seek(long position)
                throws IOException
        {
            delegate.seek(position);
        }

        @Override
        public int read()
                throws IOException
        {
            return delegate.read();
        }

        @Override
        public void close()
                throws IOException
        {
            closed.set(true);
            delegate.close();
        }
    }
}
