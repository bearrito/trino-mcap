package io.trino.plugin.mcap;

import static io.trino.spi.function.table.ReturnTypeSpecification.GenericTable.GENERIC_TABLE;
import static io.trino.spi.type.BigintType.BIGINT;
import static io.trino.spi.type.VarcharType.VARCHAR;
import static java.util.Objects.requireNonNull;

import com.google.common.collect.ImmutableList;
import com.google.inject.Inject;
import io.airlift.slice.Slices;
import io.trino.spi.connector.ConnectorSession;
import io.trino.spi.connector.ConnectorTransactionHandle;
import io.trino.spi.function.table.AbstractConnectorTableFunction;
import io.trino.spi.function.table.Argument;
import io.trino.spi.function.table.ConnectorTableFunctionHandle;
import io.trino.spi.function.table.Descriptor;
import io.trino.spi.function.table.ScalarArgument;
import io.trino.spi.function.table.ScalarArgumentSpecification;
import io.trino.spi.function.table.TableFunctionAnalysis;
import io.trino.spi.type.ArrayType;
import io.trino.spi.type.MapType;
import io.trino.spi.type.RowType;
import io.trino.spi.type.TypeOperators;
import java.util.List;
import java.util.Map;
import java.util.Optional;

public class McapMetadataFunction extends AbstractConnectorTableFunction {

    private static final String SCHEMA_NAME = "default";
    private static final String FUNCTION_NAME = "mcap_metadata";

    private final FileAccessor fileAccessor;

    @Inject
    public McapMetadataFunction(FileAccessor fileAccessor) {
        super(
            SCHEMA_NAME,
            FUNCTION_NAME,
            ImmutableList.of(
                ScalarArgumentSpecification.builder()
                    .name("PATH")
                    .type(VARCHAR)
                    .build()
            ),
            GENERIC_TABLE
        );
        this.fileAccessor = requireNonNull(
            fileAccessor,
            "fileAccessor is null"
        );
        System.err.println(
            "[MCAP DEBUG] McapMetadataFunction constructor completed with fileAccessor: " +
                fileAccessor.getClass().getName()
        );
    }

    @Override
    public TableFunctionAnalysis analyze(
        ConnectorSession session,
        ConnectorTransactionHandle transaction,
        Map<String, Argument> arguments,
        io.trino.spi.connector.ConnectorAccessControl accessControl
    ) {
        // Extract path argument
        ScalarArgument pathArgument = (ScalarArgument) arguments.get("PATH");
        io.airlift.slice.Slice pathSlice =
            (io.airlift.slice.Slice) pathArgument.getValue();
        String path = pathSlice.toStringUtf8();

        // Define output schema
        TypeOperators typeOperators = new TypeOperators();

        // Channel ROW type: ROW(channel_id BIGINT, topic VARCHAR, message_encoding VARCHAR, schema_id BIGINT, schema_name VARCHAR)
        RowType channelType = RowType.from(
            ImmutableList.of(
                new RowType.Field(Optional.of("channel_id"), BIGINT),
                new RowType.Field(Optional.of("topic"), VARCHAR),
                new RowType.Field(Optional.of("message_encoding"), VARCHAR),
                new RowType.Field(Optional.of("schema_id"), BIGINT),
                new RowType.Field(Optional.of("schema_name"), VARCHAR)
            )
        );

        // Channels ARRAY type
        ArrayType channelsType = new ArrayType(channelType);

        // Metadata nested MAP type: MAP(VARCHAR, MAP(VARCHAR, VARCHAR))
        MapType innerMapType = new MapType(VARCHAR, VARCHAR, typeOperators);
        MapType metadataType = new MapType(
            VARCHAR,
            innerMapType,
            typeOperators
        );

        // Build descriptor with all columns
        Descriptor returnedType = new Descriptor(
            ImmutableList.of(
                new Descriptor.Field("file_path", Optional.of(VARCHAR)),
                new Descriptor.Field("file_size_bytes", Optional.of(BIGINT)),
                new Descriptor.Field("message_count", Optional.of(BIGINT)),
                new Descriptor.Field("start_time_ns", Optional.of(BIGINT)),
                new Descriptor.Field("end_time_ns", Optional.of(BIGINT)),
                new Descriptor.Field("channels", Optional.of(channelsType)),
                new Descriptor.Field("metadata", Optional.of(metadataType))
            )
        );

        // Create function handle
        McapMetadataFunctionHandle handle = new McapMetadataFunctionHandle(
            path
        );

        return TableFunctionAnalysis.builder()
            .handle(handle)
            .returnedType(returnedType)
            .build();
    }

    public FileAccessor getFileAccessor() {
        return fileAccessor;
    }
}
