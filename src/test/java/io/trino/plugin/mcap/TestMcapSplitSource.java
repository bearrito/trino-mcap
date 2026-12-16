package io.trino.plugin.mcap;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class TestMcapSplitSource
{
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
