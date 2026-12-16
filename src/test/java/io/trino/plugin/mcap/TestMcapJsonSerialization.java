package io.trino.plugin.mcap;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.airlift.json.ObjectMapperProvider;
import org.junit.jupiter.api.Test;

/**
 * Trino sends the function handle and the split from the coordinator to workers
 * as JSON, using an object mapper configured like this one.
 */
class TestMcapJsonSerialization
{
    private final ObjectMapper mapper = new ObjectMapperProvider().get();

    @Test
    void testHandleRoundTrip()
            throws Exception
    {
        McapMetadataFunctionHandle handle = new McapMetadataFunctionHandle("s3://bucket/a.mcap");

        String json = mapper.writeValueAsString(handle);

        assertThat(json).isEqualTo("{\"path\":\"s3://bucket/a.mcap\"}");
        assertThat(mapper.readValue(json, McapMetadataFunctionHandle.class)).isEqualTo(handle);
    }

    @Test
    void testSplitRoundTrip()
            throws Exception
    {
        McapMetadataFunctionSplit split = new McapMetadataFunctionSplit("/data/a.mcap");

        String json = mapper.writeValueAsString(split);

        assertThat(json).isEqualTo("{\"path\":\"/data/a.mcap\"}");
        assertThat(mapper.readValue(json, McapMetadataFunctionSplit.class)).isEqualTo(split);
    }
}
