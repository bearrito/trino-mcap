package io.trino.plugin.mcap;

import io.trino.spi.connector.Connector;
import io.trino.spi.connector.ConnectorMetadata;
import io.trino.spi.connector.ConnectorSession;
import io.trino.spi.connector.ConnectorSplitManager;
import io.trino.spi.connector.ConnectorTransactionHandle;
import io.trino.spi.function.table.ConnectorTableFunction;
import io.trino.spi.transaction.IsolationLevel;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class TestMcapConnector
{
    private Connector connector;

    @BeforeEach
    void setUp()
    {
        connector = new McapConnector(new LocalFileAccessor());
    }

    @Test
    void testBeginTransaction()
    {
        ConnectorTransactionHandle transaction = connector.beginTransaction(
                IsolationLevel.READ_COMMITTED,
                true,
                true);

        assertThat(transaction).isNotNull();
        assertThat(transaction).isEqualTo(McapTransactionHandle.INSTANCE);
    }

    @Test
    void testGetMetadata()
    {
        ConnectorTransactionHandle transaction = connector.beginTransaction(
                IsolationLevel.READ_COMMITTED,
                true,
                true);

        ConnectorMetadata metadata = connector.getMetadata(null, transaction);
        assertThat(metadata).isNotNull();
    }

    @Test
    void testGetSplitManager()
    {
        ConnectorSplitManager splitManager = connector.getSplitManager();
        assertThat(splitManager).isNotNull();
    }

    @Test
    void testGetTableFunctions()
    {
        Set<ConnectorTableFunction> functions = connector.getTableFunctions();

        assertThat(functions).isNotNull();
        assertThat(functions).hasSize(1);

        ConnectorTableFunction function = functions.iterator().next();
        assertThat(function).isInstanceOf(McapMetadataFunction.class);
    }

    @Test
    void testTableFunctionName()
    {
        Set<ConnectorTableFunction> functions = connector.getTableFunctions();
        ConnectorTableFunction function = functions.iterator().next();

        assertThat(function.getName()).isEqualTo("mcap_metadata");
        assertThat(function.getSchema()).isEqualTo("default");
    }

    @Test
    void testShutdown()
    {
        // Should not throw
        connector.shutdown();
    }
}
