package io.trino.plugin.mcap;

import java.util.Map;
import java.util.Optional;

import static java.util.Objects.requireNonNull;

/**
 * Configuration for S3 file access.
 * Parsed from catalog properties with the "mcap.s3." prefix.
 */
public class S3FileAccessorConfig
{
    private static final String PREFIX = "mcap.s3.";

    private final String endpoint;
    private final String region;
    private final String accessKey;
    private final String secretKey;
    private final boolean pathStyleAccess;

    private S3FileAccessorConfig(
            String endpoint,
            String region,
            String accessKey,
            String secretKey,
            boolean pathStyleAccess)
    {
        this.endpoint = endpoint;
        this.region = requireNonNull(region, "region is null");
        this.accessKey = accessKey;
        this.secretKey = secretKey;
        this.pathStyleAccess = pathStyleAccess;
    }

    /**
     * Creates an S3FileAccessorConfig from catalog properties.
     *
     * @param config The catalog configuration map
     * @return Optional containing config if S3 endpoint is configured, empty otherwise
     */
    public static Optional<S3FileAccessorConfig> fromConfig(Map<String, String> config)
    {
        String endpoint = config.get(PREFIX + "endpoint");
        if (endpoint == null || endpoint.isBlank()) {
            return Optional.empty();
        }

        String region = config.getOrDefault(PREFIX + "region", "us-east-1");
        String accessKey = config.get(PREFIX + "access-key");
        String secretKey = config.get(PREFIX + "secret-key");
        boolean pathStyleAccess = Boolean.parseBoolean(
                config.getOrDefault(PREFIX + "path-style-access", "false"));

        return Optional.of(new S3FileAccessorConfig(
                endpoint,
                region,
                accessKey,
                secretKey,
                pathStyleAccess));
    }

    public String getEndpoint()
    {
        return endpoint;
    }

    public String getRegion()
    {
        return region;
    }

    public Optional<String> getAccessKey()
    {
        return Optional.ofNullable(accessKey);
    }

    public Optional<String> getSecretKey()
    {
        return Optional.ofNullable(secretKey);
    }

    public boolean isPathStyleAccess()
    {
        return pathStyleAccess;
    }

    /**
     * Whether explicit credentials are configured.
     */
    public boolean hasCredentials()
    {
        return accessKey != null && !accessKey.isBlank()
                && secretKey != null && !secretKey.isBlank();
    }
}
