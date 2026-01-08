# Change: Add S3/MinIO File Accessor Support

## Why

The MCAP connector currently only supports local filesystem access. Robotics teams commonly store MCAP files in S3-compatible object storage (AWS S3, MinIO) for scalability and durability. Adding S3 support enables querying MCAP files directly from cloud storage without downloading them first.

## What Changes

- Add `S3FileAccessor` implementation of `FileAccessor` interface using AWS SDK v2
- Add `S3FileAccessorConfig` for S3 connection settings (endpoint, region, credentials)
- Add `CompositeFileAccessor` that routes to Local or S3 based on URI scheme (`file://` vs `s3://`)
- Add `FileAccessorFactory` to create appropriate accessor from catalog configuration
- Modify `McapConnectorFactory` to use factory pattern instead of direct instantiation
- Add MinIO TestContainer for integration testing
- Add multi-container tests with Trino + MinIO on shared Docker network

## Impact

- Affected specs: New capability `s3-file-accessor`
- Affected code:
  - `McapConnectorFactory.java` - use FileAccessorFactory
  - `TrinoTestContainer.java` - add network and S3 config support
  - `pom.xml` - add MinIO TestContainers dependencies
- No breaking changes - local filesystem continues to work unchanged
- All existing unit tests remain unaffected
