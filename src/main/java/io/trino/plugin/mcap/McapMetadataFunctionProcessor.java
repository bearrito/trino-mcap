package io.trino.plugin.mcap;

import static io.trino.plugin.mcap.McapErrorCode.MCAP_FILESYSTEM_ERROR;
import static io.trino.plugin.mcap.McapErrorCode.MCAP_FILESYSTEM_NOT_ENABLED;
import static io.trino.plugin.mcap.McapErrorCode.MCAP_FILE_NOT_FOUND;
import static io.trino.plugin.mcap.McapErrorCode.MCAP_INVALID_PATH;
import static io.trino.plugin.mcap.McapMetadataFunction.COLUMN_TYPES;
import static io.trino.spi.function.table.TableFunctionProcessorState.Finished.FINISHED;
import static io.trino.spi.type.BigintType.BIGINT;
import static io.trino.spi.type.VarcharType.VARCHAR;

import io.airlift.slice.Slices;
import io.trino.filesystem.Location;
import io.trino.filesystem.TrinoFileSystem;
import io.trino.filesystem.TrinoInputFile;
import io.trino.spi.Page;
import io.trino.spi.block.ArrayBlockBuilder;
import io.trino.spi.block.Block;
import io.trino.spi.block.BlockBuilder;
import io.trino.spi.block.MapBlockBuilder;
import io.trino.spi.block.RowBlockBuilder;
import io.trino.spi.function.table.TableFunctionProcessorState;
import io.trino.spi.function.table.TableFunctionSplitProcessor;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.nio.file.NoSuchFileException;
import java.util.List;
import java.util.Map;
import java.util.OptionalLong;

public class McapMetadataFunctionProcessor
    implements TableFunctionSplitProcessor
{

    private final TrinoFileSystem fileSystem;
    private final McapLocationResolver locationResolver;
    private final String path;
    private boolean finished;

    public McapMetadataFunctionProcessor(
        TrinoFileSystem fileSystem,
        McapLocationResolver locationResolver,
        String path
    ) {
        this.fileSystem = fileSystem;
        this.locationResolver = locationResolver;
        this.path = path;
        this.finished = false;
    }

    @Override
    public TableFunctionProcessorState process() {
        if (finished) {
            return FINISHED;
        }

        try {
            // Read MCAP file
            TrinoInputFile inputFile = openInputFile();
            McapMetadata metadata = new McapReader(inputFile, path).readMetadata();

            // Build output page
            Page page = buildPage(metadata);
            finished = true;

            return TableFunctionProcessorState.Processed.produced(page);
        } catch (FileNotFoundException | NoSuchFileException e) {
            throw new McapException(MCAP_FILE_NOT_FOUND, "File not found: " + path, e);
        } catch (IOException e) {
            throw new McapException(MCAP_FILESYSTEM_ERROR, "Failed to read MCAP file " + path + ": " + e.getMessage(), e);
        }
    }

    private TrinoInputFile openInputFile() {
        Location location = locationResolver.resolve(path);
        try {
            return fileSystem.newInputFile(location);
        } catch (IllegalArgumentException | IllegalStateException e) {
            // Trino's filesystem manager uses this message when no filesystem is enabled for the scheme
            if (e.getMessage() != null && e.getMessage().startsWith("No factory for location")) {
                throw new McapException(
                    MCAP_FILESYSTEM_NOT_ENABLED,
                    "Cannot read " + path + ": no filesystem is enabled for this location. " + enableHint(location),
                    e
                );
            }
            throw new McapException(MCAP_INVALID_PATH, "Invalid path '" + path + "': " + e.getMessage(), e);
        }
    }

    private static String enableHint(Location location) {
        String property = switch (location.scheme().orElse("")) {
            case "s3", "s3a", "s3n" -> "fs.native-s3.enabled";
            case "gs" -> "fs.native-gcs.enabled";
            case "abfs", "abfss", "wasb", "wasbs" -> "fs.native-azure.enabled";
            default -> null;
        };
        if (property == null) {
            return "Enable its filesystem in the catalog properties";
        }
        return "Set " + property + "=true in the catalog properties";
    }

    private static Page buildPage(McapMetadata metadata) {
        BlockBuilder[] builders = new BlockBuilder[COLUMN_TYPES.size()];
        for (int i = 0; i < COLUMN_TYPES.size(); i++) {
            builders[i] = COLUMN_TYPES.get(i).createBlockBuilder(null, 1);
        }

        VARCHAR.writeSlice(builders[0], Slices.utf8Slice(metadata.filePath()));
        BIGINT.writeLong(builders[1], metadata.fileSizeBytes());
        // Statistics are optional in MCAP: without them these are NULL, not made-up values
        writeOptionalLong(builders[2], metadata.messageCount());
        writeOptionalLong(builders[3], metadata.startTimeNs());
        writeOptionalLong(builders[4], metadata.endTimeNs());
        writeChannelsArray(builders[5], metadata.channels());
        writeMetadataMap(builders[6], metadata.metadata());

        Block[] blocks = new Block[builders.length];
        for (int i = 0; i < builders.length; i++) {
            blocks[i] = builders[i].build();
        }
        return new Page(1, blocks);
    }

    private static void writeOptionalLong(BlockBuilder builder, OptionalLong value) {
        if (value.isPresent()) {
            BIGINT.writeLong(builder, value.getAsLong());
        } else {
            builder.appendNull();
        }
    }

    private static void writeChannelsArray(BlockBuilder arrayBuilder, List<Channel> channels) {
        ((ArrayBlockBuilder) arrayBuilder).buildEntry(elementBuilder -> {
            for (Channel channel : channels) {
                ((RowBlockBuilder) elementBuilder).buildEntry(fieldBuilders -> {
                    BIGINT.writeLong(fieldBuilders.get(0), channel.channelId());
                    VARCHAR.writeSlice(fieldBuilders.get(1), Slices.utf8Slice(channel.topic()));
                    VARCHAR.writeSlice(fieldBuilders.get(2), Slices.utf8Slice(channel.messageEncoding()));
                    BIGINT.writeLong(fieldBuilders.get(3), channel.schemaId());
                    VARCHAR.writeSlice(fieldBuilders.get(4), Slices.utf8Slice(channel.schemaName()));
                    writeStringMap(fieldBuilders.get(5), channel.metadata());
                });
            }
        });
    }

    private static void writeMetadataMap(BlockBuilder mapBuilder, Map<String, Map<String, String>> metadata) {
        ((MapBlockBuilder) mapBuilder).buildEntry((keyBuilder, valueBuilder) -> {
            for (Map.Entry<String, Map<String, String>> metadataRecord : metadata.entrySet()) {
                VARCHAR.writeSlice(keyBuilder, Slices.utf8Slice(metadataRecord.getKey()));
                writeStringMap(valueBuilder, metadataRecord.getValue());
            }
        });
    }

    private static void writeStringMap(BlockBuilder mapBuilder, Map<String, String> map) {
        ((MapBlockBuilder) mapBuilder).buildEntry((keyBuilder, valueBuilder) -> {
            for (Map.Entry<String, String> entry : map.entrySet()) {
                VARCHAR.writeSlice(keyBuilder, Slices.utf8Slice(entry.getKey()));
                VARCHAR.writeSlice(valueBuilder, Slices.utf8Slice(entry.getValue()));
            }
        });
    }
}
