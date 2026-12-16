package io.trino.plugin.mcap;

import static io.trino.plugin.mcap.McapErrorCode.MCAP_FILESYSTEM_ERROR;
import static io.trino.plugin.mcap.McapErrorCode.MCAP_FILESYSTEM_NOT_ENABLED;
import static io.trino.plugin.mcap.McapErrorCode.MCAP_FILE_NOT_FOUND;
import static io.trino.plugin.mcap.McapErrorCode.MCAP_INVALID_PATH;
import static io.trino.spi.function.table.TableFunctionProcessorState.Finished.FINISHED;
import static io.trino.spi.type.BigintType.BIGINT;
import static io.trino.spi.type.VarcharType.VARCHAR;

import com.google.common.collect.ImmutableList;
import io.airlift.slice.Slices;
import io.trino.filesystem.Location;
import io.trino.filesystem.TrinoFileSystem;
import io.trino.filesystem.TrinoInputFile;
import io.trino.spi.Page;
import io.trino.spi.block.ArrayBlockBuilder;
import io.trino.spi.block.BlockBuilder;
import io.trino.spi.block.MapBlockBuilder;
import io.trino.spi.block.RowBlockBuilder;
import io.trino.spi.function.table.TableFunctionProcessorState;
import io.trino.spi.function.table.TableFunctionSplitProcessor;
import io.trino.spi.type.ArrayType;
import io.trino.spi.type.MapType;
import io.trino.spi.type.RowType;
import io.trino.spi.type.Type;
import io.trino.spi.type.TypeOperators;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.NoSuchFileException;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalLong;

public class McapMetadataFunctionProcessor
    implements TableFunctionSplitProcessor
{

    private final TrinoFileSystem fileSystem;
    private final McapLocationResolver locationResolver;
    private final String path;
    private final List<Type> outputTypes;
    private boolean finished;

    public McapMetadataFunctionProcessor(
        TrinoFileSystem fileSystem,
        McapLocationResolver locationResolver,
        String path
    ) {
        this.fileSystem = fileSystem;
        this.locationResolver = locationResolver;
        this.path = path;
        this.outputTypes = buildOutputTypes();
        this.finished = false;
    }

    private static List<Type> buildOutputTypes() {
        TypeOperators typeOperators = new TypeOperators();

        // Channel ROW type
        RowType channelType = RowType.from(
            ImmutableList.of(
                new RowType.Field(Optional.of("channel_id"), BIGINT),
                new RowType.Field(Optional.of("topic"), VARCHAR),
                new RowType.Field(Optional.of("message_encoding"), VARCHAR),
                new RowType.Field(Optional.of("schema_id"), BIGINT),
                new RowType.Field(Optional.of("schema_name"), VARCHAR)
            )
        );

        ArrayType channelsType = new ArrayType(channelType);

        MapType innerMapType = new MapType(VARCHAR, VARCHAR, typeOperators);
        MapType metadataType = new MapType(
            VARCHAR,
            innerMapType,
            typeOperators
        );

        return ImmutableList.of(
            VARCHAR, // file_path
            BIGINT, // file_size_bytes
            BIGINT, // message_count
            BIGINT, // start_time_ns
            BIGINT, // end_time_ns
            channelsType, // channels
            metadataType // metadata
        );
    }

    @Override
    public TableFunctionProcessorState process() {
        if (finished) {
            return FINISHED;
        }

        try {
            // Read MCAP file
            TrinoInputFile inputFile = openInputFile();
            long fileSize = inputFile.length();
            McapMetadata metadata;
            try (InputStream inputStream = inputFile.newStream()) {
                McapReader reader = new McapReader(inputStream, fileSize);
                metadata = reader.readMetadata(path);
            }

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
                    "Cannot read " + path + ": no filesystem is enabled for this location. " +
                        "Enable it in the catalog properties, for example fs.native-s3.enabled=true",
                    e
                );
            }
            throw new McapException(MCAP_INVALID_PATH, "Invalid path '" + path + "': " + e.getMessage(), e);
        }
    }

    private Page buildPage(McapMetadata metadata) {
        BlockBuilder[] builders = new BlockBuilder[outputTypes.size()];
        for (int i = 0; i < outputTypes.size(); i++) {
            builders[i] = outputTypes.get(i).createBlockBuilder(null, 1);
        }

        // Column 0: file_path (VARCHAR)
        VARCHAR.writeSlice(
            builders[0],
            Slices.utf8Slice(metadata.getFilePath())
        );

        // Column 1: file_size_bytes (BIGINT)
        BIGINT.writeLong(builders[1], metadata.getFileSizeBytes());

        // Column 2: message_count (BIGINT)
        // Statistics are optional in MCAP: without them these are NULL, not made-up values
        writeOptionalLong(builders[2], metadata.getMessageCount());

        // Column 3: start_time_ns (BIGINT)
        writeOptionalLong(builders[3], metadata.getStartTimeNs());

        // Column 4: end_time_ns (BIGINT)
        writeOptionalLong(builders[4], metadata.getEndTimeNs());

        // Column 5: channels (ARRAY(ROW(...)))
        writeChannelsArray(builders[5], metadata.getChannels());

        // Column 6: metadata (MAP(VARCHAR, MAP(VARCHAR, VARCHAR)))
        writeMetadataMap(builders[6], metadata.getMetadata());

        // Build blocks into a page
        return new Page(
            1,
            builders[0].build(),
            builders[1].build(),
            builders[2].build(),
            builders[3].build(),
            builders[4].build(),
            builders[5].build(),
            builders[6].build()
        );
    }

    private static void writeOptionalLong(BlockBuilder builder, OptionalLong value) {
        if (value.isPresent()) {
            BIGINT.writeLong(builder, value.getAsLong());
        } else {
            builder.appendNull();
        }
    }

    private void writeChannelsArray(
        BlockBuilder arrayBuilder,
        List<Channel> channels
    ) {
        ArrayType arrayType = (ArrayType) outputTypes.get(5);
        RowType rowType = (RowType) arrayType.getElementType();

        ((ArrayBlockBuilder) arrayBuilder).buildEntry(elementBuilder -> {
            for (Channel channel : channels) {
                RowBlockBuilder rowBuilder = (RowBlockBuilder) elementBuilder;
                rowBuilder.buildEntry(fieldBuilders -> {
                    // Field 0: channel_id (BIGINT)
                    BIGINT.writeLong(
                        fieldBuilders.get(0),
                        channel.getChannelId()
                    );

                    // Field 1: topic (VARCHAR)
                    VARCHAR.writeSlice(
                        fieldBuilders.get(1),
                        Slices.utf8Slice(channel.getTopic())
                    );

                    // Field 2: message_encoding (VARCHAR)
                    VARCHAR.writeSlice(
                        fieldBuilders.get(2),
                        Slices.utf8Slice(channel.getMessageEncoding())
                    );

                    // Field 3: schema_id (BIGINT)
                    BIGINT.writeLong(
                        fieldBuilders.get(3),
                        channel.getSchemaId()
                    );

                    // Field 4: schema_name (VARCHAR)
                    VARCHAR.writeSlice(
                        fieldBuilders.get(4),
                        Slices.utf8Slice(channel.getSchemaName())
                    );
                });
            }
        });
    }

    private void writeMetadataMap(
        BlockBuilder mapBuilder,
        Map<String, Map<String, String>> metadata
    ) {
        MapType outerMapType = (MapType) outputTypes.get(6);
        MapType innerMapType = (MapType) outerMapType.getValueType();

        ((MapBlockBuilder) mapBuilder).buildEntry(
            (keyBuilder, valueBuilder) -> {
                for (Map.Entry<
                    String,
                    Map<String, String>
                > outerEntry : metadata.entrySet()) {
                    // Write outer key (metadata name)
                    VARCHAR.writeSlice(
                        keyBuilder,
                        Slices.utf8Slice(outerEntry.getKey())
                    );

                    // Write outer value (inner map)
                    ((MapBlockBuilder) valueBuilder).buildEntry(
                        (innerKeyBuilder, innerValueBuilder) -> {
                            for (Map.Entry<
                                String,
                                String
                            > innerEntry : outerEntry.getValue().entrySet()) {
                                VARCHAR.writeSlice(
                                    innerKeyBuilder,
                                    Slices.utf8Slice(innerEntry.getKey())
                                );
                                VARCHAR.writeSlice(
                                    innerValueBuilder,
                                    Slices.utf8Slice(innerEntry.getValue())
                                );
                            }
                        }
                    );
                }
            }
        );
    }

    @Override
    public void close() {
        // Nothing to close
    }
}
