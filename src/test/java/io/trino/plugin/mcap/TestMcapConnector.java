package io.trino.plugin.mcap;

import static io.trino.testing.TestingConnectorSession.SESSION;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.trino.plugin.base.classloader.ClassLoaderSafeTableFunctionSplitProcessor;
import io.trino.spi.connector.Connector;
import io.trino.spi.connector.ConnectorMetadata;
import io.trino.spi.connector.ConnectorSplitManager;
import io.trino.spi.connector.ConnectorTransactionHandle;
import io.trino.spi.function.FunctionProvider;
import io.trino.spi.function.table.ConnectorTableFunction;
import io.trino.spi.function.table.TableFunctionProcessorProvider;
import io.trino.spi.function.table.TableFunctionSplitProcessor;
import io.trino.spi.transaction.IsolationLevel;
import io.trino.testing.TestingConnectorContext;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class TestMcapConnector {

    private Connector connector;

    @BeforeEach
    void setUp() {
        connector = new McapConnectorFactory().create(
            "test",
            Map.of(),
            new TestingConnectorContext()
        );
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

    }

    @Test
    void testTableFunctionName() {
        Set<ConnectorTableFunction> functions = connector.getTableFunctions();
        ConnectorTableFunction function = functions.iterator().next();

        assertThat(function.getName()).isEqualTo("mcap_metadata");
        assertThat(function.getSchema()).isEqualTo("system");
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

    @Test
    void testSplitProcessorRunsUnderPluginClassLoader() {
        McapMetadataFunctionHandle handle = new McapMetadataFunctionHandle("/data/x.mcap");
        TableFunctionSplitProcessor processor = connector
            .getFunctionProvider()
            .orElseThrow()
            .getTableFunctionProcessorProvider(handle)
            .getSplitProcessor(SESSION, handle, new McapMetadataFunctionSplit("/data/x.mcap"));

        assertThat(processor).isInstanceOf(ClassLoaderSafeTableFunctionSplitProcessor.class);
        // No local filesystem in this catalog: the wrapped processor still reports it clearly
        assertThatThrownBy(processor::process)
            .isInstanceOfSatisfying(McapException.class, e ->
                assertThat(e.getErrorCode()).isEqualTo(McapErrorCode.MCAP_FILESYSTEM_NOT_ENABLED.toErrorCode()));
    }

    @Test
    void testSplitReportsRetainedSize() {
        String path = "s3://bucket/" + "x".repeat(1000) + ".mcap";

        assertThat(new McapMetadataFunctionSplit(path).getRetainedSizeInBytes()).isGreaterThan(1000);
    }
}
