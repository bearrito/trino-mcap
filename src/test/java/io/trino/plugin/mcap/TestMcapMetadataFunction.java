package io.trino.plugin.mcap;

import static io.trino.spi.type.BigintType.BIGINT;
import static io.trino.spi.type.VarcharType.VARCHAR;
import static io.trino.spi.StandardErrorCode.INVALID_FUNCTION_ARGUMENT;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.airlift.slice.Slices;
import io.trino.spi.TrinoException;
import io.trino.spi.function.table.Argument;
import io.trino.spi.function.table.ConnectorTableFunction;
import io.trino.spi.function.table.Descriptor;
import io.trino.spi.function.table.ScalarArgument;
import io.trino.spi.function.table.TableFunctionAnalysis;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class TestMcapMetadataFunction {

    private McapMetadataFunction function;

    @BeforeEach
    void setUp() {
        function = new McapMetadataFunction();
    }

    @Test
    void testFunctionArguments() {
        List<?> arguments = function.getArguments();

        assertThat(arguments).hasSize(1);
    }

    @Test
    void testAnalyze() {
        String testPath = "/test/path/file.mcap";
        Map<String, Argument> arguments = Map.of(
            "PATH",
            ScalarArgument.builder()
                .type(VARCHAR)
                .value(Slices.utf8Slice(testPath))
                .build()
        );

        TableFunctionAnalysis analysis = function.analyze(
            null, // session not used
            null, // transaction not used
            arguments,
            null
        ); // access control not used

        assertThat(analysis).isNotNull();
        assertThat(analysis.getHandle()).isNotNull();
        assertThat(analysis.getHandle()).isInstanceOf(
            McapMetadataFunctionHandle.class
        );

        McapMetadataFunctionHandle handle =
            (McapMetadataFunctionHandle) analysis.getHandle();
        assertThat(handle.path()).isEqualTo(testPath);
    }

    @Test
    void testAnalyzeReturnedType() {
        String testPath = "/test/path/file.mcap";
        Map<String, Argument> arguments = Map.of(
            "PATH",
            ScalarArgument.builder()
                .type(VARCHAR)
                .value(Slices.utf8Slice(testPath))
                .build()
        );

        TableFunctionAnalysis analysis = function.analyze(
            null,
            null,
            arguments,
            null
        );

        assertThat(analysis.getReturnedType()).isPresent();
        Descriptor descriptor = analysis.getReturnedType().get();

        List<Descriptor.Field> fields = descriptor.getFields();
        assertThat(fields).hasSize(7);

        // Verify field names and types
        assertThat(fields.get(0).getName()).hasValue("file_path");
        assertThat(fields.get(0).getType()).hasValue(VARCHAR);

        assertThat(fields.get(1).getName()).hasValue("file_size_bytes");
        assertThat(fields.get(1).getType()).hasValue(BIGINT);

        assertThat(fields.get(2).getName()).hasValue("message_count");
        assertThat(fields.get(2).getType()).hasValue(BIGINT);

        assertThat(fields.get(3).getName()).hasValue("start_time_ns");
        assertThat(fields.get(3).getType()).hasValue(BIGINT);

        assertThat(fields.get(4).getName()).hasValue("end_time_ns");
        assertThat(fields.get(4).getType()).hasValue(BIGINT);

        assertThat(fields.get(5).getName()).hasValue("channels");
        assertThat(fields.get(5).getType().orElseThrow().getDisplayName()).isEqualTo(
            "array(row(channel_id bigint, topic varchar, message_encoding varchar, schema_id bigint, " +
                "schema_name varchar, metadata map(varchar, varchar)))");

        assertThat(fields.get(6).getName()).hasValue("metadata");
        assertThat(fields.get(6).getType().orElseThrow().getDisplayName())
            .isEqualTo("map(varchar, map(varchar, varchar))");
    }

    @Test
    void testNullPathIsUserError() {
        Map<String, Argument> arguments = Map.of(
            "PATH",
            ScalarArgument.builder().type(VARCHAR).value(null).build()
        );

        assertThatThrownBy(() -> function.analyze(null, null, arguments, null))
            .isInstanceOf(TrinoException.class)
            .hasMessage("PATH must not be null")
            .extracting(e -> ((TrinoException) e).getErrorCode())
            .isEqualTo(INVALID_FUNCTION_ARGUMENT.toErrorCode());
    }
}
