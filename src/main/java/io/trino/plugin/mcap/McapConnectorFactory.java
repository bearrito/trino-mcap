package io.trino.plugin.mcap;

import static java.util.Objects.requireNonNull;

import io.trino.spi.connector.Connector;
import io.trino.spi.connector.ConnectorContext;
import io.trino.spi.connector.ConnectorFactory;
import java.util.Map;

public class McapConnectorFactory implements ConnectorFactory {

    @Override
    public String getName() {
        return "mcap";
    }

    @Override
    public Connector create(
        String catalogName,
        Map<String, String> config,
        ConnectorContext context
    ) {
        requireNonNull(catalogName, "catalogName is null");
        requireNonNull(config, "config is null");
        requireNonNull(context, "context is null");

        FileAccessor fileAccessor = FileAccessorFactory.create(config);
        return new McapConnector(fileAccessor);
    }
}
