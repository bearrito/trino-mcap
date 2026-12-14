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
public class McapConfig {

    private String s3Endpoint;
    private String s3Region;
    private String s3AccessKey;
    private String s3SecretKey;
    private boolean s3PathStyleAccess; // default false, matching S3FileAccessorConfig

    /**
     * Creates a new McapConfig with default values.
     */
    public McapConfig() {}

    public String getS3Endpoint() {
        return s3Endpoint;
    }

    @Config("mcap.s3.endpoint")
    @ConfigDescription("S3 endpoint URL (e.g., http://minio:9000 for MinIO)")
    public McapConfig setS3Endpoint(String s3Endpoint) {
        this.s3Endpoint = s3Endpoint;
        return this;
    }

    public String getS3Region() {
        return s3Region;
    }

    @Config("mcap.s3.region")
    @ConfigDescription("S3 region (default: us-east-1)")
    public McapConfig setS3Region(String s3Region) {
        this.s3Region = s3Region;
        return this;
    }

    public String getS3AccessKey() {
        return s3AccessKey;
    }

    @Config("mcap.s3.access-key")
    @ConfigDescription("S3 access key")
    public McapConfig setS3AccessKey(String s3AccessKey) {
        this.s3AccessKey = s3AccessKey;
        return this;
    }

    public String getS3SecretKey() {
        return s3SecretKey;
    }

    @Config("mcap.s3.secret-key")
    @ConfigDescription("S3 secret key")
    public McapConfig setS3SecretKey(String s3SecretKey) {
        this.s3SecretKey = s3SecretKey;
        return this;
    }

    public boolean isS3PathStyleAccess() {
        return s3PathStyleAccess;
    }

    @Config("mcap.s3.path-style-access")
    @ConfigDescription("Use path-style access for S3 (required for MinIO)")
    public McapConfig setS3PathStyleAccess(boolean s3PathStyleAccess) {
        this.s3PathStyleAccess = s3PathStyleAccess;
        return this;
    }
}
