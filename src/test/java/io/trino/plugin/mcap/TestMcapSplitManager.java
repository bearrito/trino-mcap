package io.trino.plugin.mcap;

import io.trino.spi.connector.ConnectorSplitManager;
import io.trino.spi.connector.ConnectorSplitSource;
import io.trino.spi.connector.ConnectorSplitSource.ConnectorSplitBatch;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.concurrent.ExecutionException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class TestMcapSplitManager
{
    private ConnectorSplitManager splitManager;

    @BeforeEach
    void setUp()
    {
        McapConnector connector = new McapConnector(new LocalFileAccessor());
        splitManager = connector.getSplitManager();
    }

    @Test
    void testGetSplitsWithValidHandle() throws ExecutionException, InterruptedException
    {
        String testPath = "/test/path/file.mcap";
        McapMetadataFunctionHandle handle = new McapMetadataFunctionHandle(testPath);

        ConnectorSplitSource splitSource = splitManager.getSplits(
                McapTransactionHandle.INSTANCE,
                null,  // session not used
                handle);

        assertThat(splitSource).isNotNull();
        assertThat(splitSource).isInstanceOf(McapMetadataFunctionSplitSource.class);

        ConnectorSplitBatch batch = splitSource.getNextBatch(10).get();
        assertThat(batch.getSplits()).hasSize(1);

        McapMetadataFunctionSplit split = (McapMetadataFunctionSplit) batch.getSplits().get(0);
        assertThat(split.getPath()).isEqualTo(testPath);
    }

    @Test
    void testGetSplitsWithInvalidHandle()
    {
        // Create a mock invalid handle
        io.trino.spi.function.table.ConnectorTableFunctionHandle invalidHandle =
                new io.trino.spi.function.table.ConnectorTableFunctionHandle() {};

        assertThatThrownBy(() -> splitManager.getSplits(
                McapTransactionHandle.INSTANCE,
                null,
                invalidHandle))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Unsupported function handle");
    }
}
