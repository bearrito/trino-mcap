package io.trino.plugin.mcap;

import com.google.common.collect.ImmutableMap;
import io.trino.spi.connector.Connector;
import io.trino.spi.connector.ConnectorFactory;
import io.trino.testing.TestingConnectorContext;
import org.junit.jupiter.api.Test;

import static com.google.common.collect.Iterables.getOnlyElement;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class TestMcapPlugin
{
    @Test
    void testCreateConnector()
    {
        McapPlugin plugin = new McapPlugin();

        ConnectorFactory factory = getOnlyElement(plugin.getConnectorFactories());
        assertThat(factory).isInstanceOf(McapConnectorFactory.class);
        assertThat(factory.getName()).isEqualTo("mcap");

        Connector connector = factory.create(
                "test-catalog",
                ImmutableMap.of(),
                new TestingConnectorContext());

        assertThat(connector).isNotNull();
        assertThat(connector).isInstanceOf(McapConnector.class);

        connector.shutdown();
    }

    @Test
    void testCreateConnectorWithFileSystems()
    {
        Connector connector = new McapConnectorFactory().create(
                "test-catalog",
                ImmutableMap.of(
                        "fs.native-local.enabled", "true",
                        "local.location", "/tmp",
                        "fs.native-s3.enabled", "true",
                        "s3.region", "us-east-1"),
                new TestingConnectorContext());

        connector.shutdown();
    }

    @Test
    void testOldS3PropertiesAreRejected()
    {
        assertThatThrownBy(() -> new McapConnectorFactory().create(
                "test-catalog",
                ImmutableMap.of("mcap.s3.endpoint", "http://localhost:9000"),
                new TestingConnectorContext()))
                .hasMessageContaining("mcap.s3.endpoint");
    }

    @Test
    void testConnectorFactoryName()
    {
        McapConnectorFactory factory = new McapConnectorFactory();
        assertThat(factory.getName()).isEqualTo("mcap");
    }
}
