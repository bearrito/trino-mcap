package io.trino.plugin.mcap;

import io.airlift.configuration.Config;
import io.airlift.configuration.ConfigDescription;

/**
 * Configuration for the MCAP connector.
 *
 * This class is used with Airlift's configuration binding system to validate
 * and inject catalog properties. All properties are optional - the connector
 * works with default values.
 */
public class McapConfig
{
    /**
     * No specific MCAP connector configuration properties yet.
     *
     * S3 configuration is handled by Trino's FileSystemModule using standard
     * S3 properties (s3.endpoint, s3.region, s3.aws-access-key, etc.) and
     * enabling with fs.native-s3.enabled=true.
     *
     * This class exists to:
     * 1. Follow Trino's standard connector configuration pattern
     * 2. Provide a place to add MCAP-specific configuration in the future
     * 3. Enable proper configuration validation through Airlift
     *
     * Future properties might include:
     * - mcap.reader.buffer-size - Buffer size for MCAP file reading
     * - mcap.enable-statistics - Whether to read statistics records
     * - mcap.enable-message-indexes - Whether to use message indexes
     */

    /**
     * Creates a new McapConfig with default values.
     */
    public McapConfig()
    {
    }

    // Placeholder for future configuration properties
    // Example:
    //
    // private DataSize readerBufferSize = DataSize.of(8, Unit.MEGABYTE);
    //
    // public DataSize getReaderBufferSize()
    // {
    //     return readerBufferSize;
    // }
    //
    // @Config("mcap.reader.buffer-size")
    // @ConfigDescription("Buffer size for MCAP file reading")
    // public McapConfig setReaderBufferSize(DataSize readerBufferSize)
    // {
    //     this.readerBufferSize = readerBufferSize;
    //     return this;
    // }
}
