package io.trino.plugin.mcap;

import java.util.Map;
import java.util.Optional;

/**
 * Factory for creating FileAccessor instances from catalog configuration.
 * Creates a CompositeFileAccessor that routes to Local or S3 based on URI scheme.
 */
public final class FileAccessorFactory
{
    private FileAccessorFactory() {}

    /**
     * Creates a FileAccessor from catalog configuration.
     *
     * @param config The catalog configuration map
     * @return A CompositeFileAccessor that handles both local and S3 paths
     */
    public static FileAccessor create(Map<String, String> config)
    {
        LocalFileAccessor localAccessor = new LocalFileAccessor();

        Optional<S3FileAccessorConfig> s3Config = S3FileAccessorConfig.fromConfig(config);

        S3FileAccessor s3Accessor = s3Config
                .map(S3FileAccessor::new)
                .orElse(null);

        return new CompositeFileAccessor(localAccessor, s3Accessor);
    }

    /**
     * Creates a FileAccessor for local filesystem only.
     * Used when no configuration is available or S3 is not needed.
     *
     * @return A LocalFileAccessor
     */
    public static FileAccessor createLocal()
    {
        return new LocalFileAccessor();
    }
}
