package io.trino.plugin.mcap;

import static org.assertj.core.api.Assertions.assertThat;

import com.google.common.collect.ImmutableSet;
import io.trino.spi.connector.Connector;
import io.trino.spi.connector.ConnectorMetadata;
import io.trino.spi.connector.ConnectorSplitManager;
import io.trino.spi.connector.ConnectorTransactionHandle;
import io.trino.spi.function.FunctionProvider;
import io.trino.spi.function.table.ConnectorTableFunction;
import io.trino.spi.function.table.TableFunctionProcessorProvider;
import io.trino.spi.transaction.IsolationLevel;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class TestMcapConnector {

    private Connector connector;
    private FileAccessor fileAccessor;

    @BeforeEach
    void setUp() {
        fileAccessor = new LocalFileAccessor();
        Set<ConnectorTableFunction> tableFunctions = ImmutableSet.of(
            new McapMetadataFunction(fileAccessor)
        );
        connector = new McapConnector(fileAccessor, tableFunctions);
    }

    @Test
    void testBeginTransaction() {
        ConnectorTransactionHandle transaction = connector.beginTransaction(
            IsolationLevel.READ_COMMITTED,
            true,
            true
        );

        assertThat(transaction).isNotNull();
        assertThat(transaction).isEqualTo(McapTransactionHandle.INSTANCE);
    }

    @Test
    void testGetMetadata() {
        ConnectorTransactionHandle transaction = connector.beginTransaction(
            IsolationLevel.READ_COMMITTED,
            true,
            true
        );

        ConnectorMetadata metadata = connector.getMetadata(null, transaction);
        assertThat(metadata).isNotNull();
    }

    @Test
    void testGetSplitManager() {
        ConnectorSplitManager splitManager = connector.getSplitManager();
        assertThat(splitManager).isNotNull();
    }

    @Test
    void testGetTableFunctions() {
        Set<ConnectorTableFunction> functions = connector.getTableFunctions();

        assertThat(functions).isNotNull();
        assertThat(functions).hasSize(1);

        ConnectorTableFunction function = functions.iterator().next();
        assertThat(function).isInstanceOf(McapMetadataFunction.class);
    }

    @Test
    void testTableFunctionName() {
        Set<ConnectorTableFunction> functions = connector.getTableFunctions();
        ConnectorTableFunction function = functions.iterator().next();

        assertThat(function.getName()).isEqualTo("mcap_metadata");
        assertThat(function.getSchema()).isEqualTo("default");
    }

    @Test
    void testShutdown() {
        // Should not throw
        connector.shutdown();
    }

    @Test
    void testGetFunctionProvider() {
        Optional<FunctionProvider> provider = connector.getFunctionProvider();

        assertThat(provider).isPresent();
    }

    @Test
    void testFunctionProviderReturnsProcessorProvider() {
        FunctionProvider provider = connector
            .getFunctionProvider()
            .orElseThrow();
        McapMetadataFunctionHandle handle = new McapMetadataFunctionHandle(
            "/test/path.mcap"
        );

        TableFunctionProcessorProvider processorProvider =
            provider.getTableFunctionProcessorProvider(handle);

        assertThat(processorProvider).isNotNull();
    }
}
