package io.trino.plugin.mcap;

import io.trino.spi.connector.ConnectorSplit;
import io.trino.spi.connector.ConnectorSplitSource;
import io.trino.spi.connector.ConnectorSplitSource.ConnectorSplitBatch;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.ExecutionException;

import static org.assertj.core.api.Assertions.assertThat;

class TestMcapSplitSource
{
    @Test
    void testSplitSourceReturnsSingleSplit() throws ExecutionException, InterruptedException
    {
        String testPath = "/test/path/file.mcap";
        McapMetadataFunctionSplitSource splitSource = new McapMetadataFunctionSplitSource(testPath);

        assertThat(splitSource.isFinished()).isFalse();

        ConnectorSplitBatch batch = splitSource.getNextBatch(10).get();

        assertThat(batch.getSplits()).hasSize(1);
        assertThat(batch.isNoMoreSplits()).isTrue();

        ConnectorSplit split = batch.getSplits().get(0);
        assertThat(split).isInstanceOf(McapMetadataFunctionSplit.class);

        McapMetadataFunctionSplit mcapSplit = (McapMetadataFunctionSplit) split;
        assertThat(mcapSplit.getPath()).isEqualTo(testPath);
    }

    @Test
    void testSplitSourceIsFinishedAfterFirstBatch() throws ExecutionException, InterruptedException
    {
        McapMetadataFunctionSplitSource splitSource = new McapMetadataFunctionSplitSource("/test/path");

        // First batch
        splitSource.getNextBatch(10).get();
        assertThat(splitSource.isFinished()).isTrue();

        // Second batch should be empty
        ConnectorSplitBatch batch = splitSource.getNextBatch(10).get();
        assertThat(batch.getSplits()).isEmpty();
        assertThat(batch.isNoMoreSplits()).isTrue();
    }

    @Test
    void testSplitSourceClose()
    {
        McapMetadataFunctionSplitSource splitSource = new McapMetadataFunctionSplitSource("/test/path");
        // Should not throw
        splitSource.close();
    }

    @Test
    void testSplitEquality()
    {
        McapMetadataFunctionSplit split1 = new McapMetadataFunctionSplit("/path/a.mcap");
        McapMetadataFunctionSplit split2 = new McapMetadataFunctionSplit("/path/a.mcap");
        McapMetadataFunctionSplit split3 = new McapMetadataFunctionSplit("/path/b.mcap");

        assertThat(split1).isEqualTo(split2);
        assertThat(split1).isNotEqualTo(split3);
        assertThat(split1.hashCode()).isEqualTo(split2.hashCode());
    }

    @Test
    void testSplitToString()
    {
        McapMetadataFunctionSplit split = new McapMetadataFunctionSplit("/path/test.mcap");
        String str = split.toString();

        assertThat(str).contains("McapMetadataFunctionSplit");
        assertThat(str).contains("/path/test.mcap");
    }

    @Test
    void testHandleEquality()
    {
        McapMetadataFunctionHandle handle1 = new McapMetadataFunctionHandle("/path/a.mcap");
        McapMetadataFunctionHandle handle2 = new McapMetadataFunctionHandle("/path/a.mcap");
        McapMetadataFunctionHandle handle3 = new McapMetadataFunctionHandle("/path/b.mcap");

        assertThat(handle1).isEqualTo(handle2);
        assertThat(handle1).isNotEqualTo(handle3);
        assertThat(handle1.hashCode()).isEqualTo(handle2.hashCode());
    }

    @Test
    void testHandleToString()
    {
        McapMetadataFunctionHandle handle = new McapMetadataFunctionHandle("/path/test.mcap");
        String str = handle.toString();

        assertThat(str).contains("McapMetadataFunctionHandle");
        assertThat(str).contains("/path/test.mcap");
    }

    @Test
    void testHandleGetPath()
    {
        String path = "/some/path/file.mcap";
        McapMetadataFunctionHandle handle = new McapMetadataFunctionHandle(path);

        assertThat(handle.getPath()).isEqualTo(path);
    }
}
