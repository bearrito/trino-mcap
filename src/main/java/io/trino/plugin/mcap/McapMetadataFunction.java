package io.trino.plugin.mcap;

import static com.google.common.collect.ImmutableList.toImmutableList;
import static io.trino.spi.StandardErrorCode.INVALID_FUNCTION_ARGUMENT;
import static io.trino.spi.function.table.ReturnTypeSpecification.GenericTable.GENERIC_TABLE;
import static io.trino.spi.type.BigintType.BIGINT;
import static io.trino.spi.type.VarcharType.VARCHAR;

import com.google.common.collect.ImmutableList;
import io.trino.spi.TrinoException;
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
import io.trino.spi.type.Type;
import io.trino.spi.type.TypeOperators;
import java.util.List;
import java.util.Map;
import java.util.Optional;

public class McapMetadataFunction extends AbstractConnectorTableFunction {

    private static final String SCHEMA_NAME = "system";
    private static final String FUNCTION_NAME = "mcap_metadata";

    private static final TypeOperators TYPE_OPERATORS = new TypeOperators();

    private static final MapType STRING_MAP_TYPE = new MapType(VARCHAR, VARCHAR, TYPE_OPERATORS);

    private static final RowType CHANNEL_TYPE = RowType.from(
        ImmutableList.of(
            new RowType.Field(Optional.of("channel_id"), BIGINT),
            new RowType.Field(Optional.of("topic"), VARCHAR),
            new RowType.Field(Optional.of("message_encoding"), VARCHAR),
            new RowType.Field(Optional.of("schema_id"), BIGINT),
            new RowType.Field(Optional.of("schema_name"), VARCHAR),
            new RowType.Field(Optional.of("metadata"), STRING_MAP_TYPE)
        )
    );

    // Metadata record name -> its key/value pairs
    private static final MapType METADATA_TYPE = new MapType(VARCHAR, STRING_MAP_TYPE, TYPE_OPERATORS);

    private static final Descriptor RETURNED_TYPE = new Descriptor(
        ImmutableList.of(
            new Descriptor.Field("file_path", Optional.of(VARCHAR)),
            new Descriptor.Field("file_size_bytes", Optional.of(BIGINT)),
            new Descriptor.Field("message_count", Optional.of(BIGINT)),
            new Descriptor.Field("start_time_ns", Optional.of(BIGINT)),
            new Descriptor.Field("end_time_ns", Optional.of(BIGINT)),
            new Descriptor.Field("channels", Optional.of(new ArrayType(CHANNEL_TYPE))),
            new Descriptor.Field("metadata", Optional.of(METADATA_TYPE))
        )
    );

    /** Output column types, in the order of the returned descriptor */
    static final List<Type> COLUMN_TYPES = RETURNED_TYPE.getFields().stream()
        .map(field -> field.getType().orElseThrow())
        .collect(toImmutableList());

    public McapMetadataFunction() {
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
        if (pathSlice == null) {
            throw new TrinoException(INVALID_FUNCTION_ARGUMENT, "PATH must not be null");
        }
        String path = pathSlice.toStringUtf8();

        // Create function handle
        McapMetadataFunctionHandle handle = new McapMetadataFunctionHandle(
            path
        );

        return TableFunctionAnalysis.builder()
            .handle(handle)
            .returnedType(RETURNED_TYPE)
            .build();
    }
}
