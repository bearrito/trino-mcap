package io.trino.plugin.mcap;

import io.trino.filesystem.Location;
import io.trino.filesystem.TrinoFileSystem;
import io.trino.filesystem.TrinoInputFile;
import io.trino.filesystem.local.LocalFileSystem;
import io.trino.filesystem.local.LocalFileSystemConfig;
import io.trino.spi.Page;
import io.trino.spi.function.table.TableFunctionProcessorState.Processed;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;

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
    void testChannelMetadataIsReturned(@TempDir Path tempDir)
            throws IOException
    {
        Files.write(tempDir.resolve("channel.mcap"), new McapFileBuilder()
                .schema(1, "pkg/Type")
                .channel(3, 1, "/camera", Map.of("frame_id", "base_link"))
                .build());
        McapLocationResolver resolver = new McapLocationResolver(Optional.of(new LocalFileSystemConfig().setLocation(tempDir)));
        var processor = new McapMetadataFunctionProcessor(new LocalFileSystem(tempDir), resolver, tempDir + "/channel.mcap");

        Page page = ((Processed) processor.process()).getResult();

        Object channels = McapMetadataFunction.COLUMN_TYPES.get(5).getObjectValue(page.getBlock(5), 0);
        assertThat(channels).isEqualTo(List.of(List.of(3L, "/camera", "json", 1L, "pkg/Type", Map.of("frame_id", "base_link"))));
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

        Map<String, String> hints = Map.of(
                "s3://bucket/x.mcap", "Set fs.native-s3.enabled=true",
                "s3a://bucket/x.mcap", "Set fs.native-s3.enabled=true",
                "gs://bucket/x.mcap", "Set fs.native-gcs.enabled=true",
                "abfs://c@acct.dfs.core.windows.net/x.mcap", "Set fs.native-azure.enabled=true",
                "alluxio://host/x.mcap", "Enable its filesystem in the catalog properties");
        hints.forEach((path, hint) ->
                assertThatThrownBy(() -> new McapMetadataFunctionProcessor(fileSystem, RESOLVER, path).process())
                        .as(path)
                        .isInstanceOf(McapException.class)
                        .hasMessageContaining(hint)
                        .extracting(e -> ((McapException) e).getErrorCode())
                        .isEqualTo(McapErrorCode.MCAP_FILESYSTEM_NOT_ENABLED.toErrorCode()));
    }

    @Test
    void testOtherFilesystemArgumentErrorsAreInvalidPath()
    {
        TrinoFileSystem fileSystem = new LocalFileSystem(ROOT)
        {
            @Override
            public TrinoInputFile newInputFile(Location location)
            {
                throw new IllegalArgumentException("Location references data outside of the root: " + location);
            }
        };

        assertThatThrownBy(() -> new McapMetadataFunctionProcessor(fileSystem, RESOLVER, "s3://bucket/x.mcap").process())
                .isInstanceOf(McapException.class)
                .hasMessageContaining("Invalid path 's3://bucket/x.mcap': Location references data outside of the root")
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
        AtomicReference<TrackingInputFile> tracking = new AtomicReference<>();
        TrinoFileSystem fileSystem = new LocalFileSystem(ROOT)
        {
            @Override
            public TrinoInputFile newInputFile(Location location)
            {
                tracking.set(new TrackingInputFile(super.newInputFile(location)));
                return tracking.get();
            }
        };

        var processor = new McapMetadataFunctionProcessor(fileSystem, RESOLVER, ROOT + "/" + fileName);
        if (expectFailure) {
            assertThatThrownBy(processor::process).isInstanceOf(McapException.class);
        }
        else {
            processor.process();
        }
        assertThat(tracking.get().opened.get()).isPositive();
        assertThat(tracking.get().closed.get()).isEqualTo(tracking.get().opened.get());
    }

    private static McapMetadataFunctionProcessor processor(String path)
    {
        return new McapMetadataFunctionProcessor(new LocalFileSystem(ROOT), RESOLVER, path);
    }
}
