# Change: Fix S3 Table Function Registration Issue

## Why

The MCAP connector fails to register table functions when S3 configuration properties are present in the catalog. This prevents users from querying MCAP files stored in S3/MinIO, despite the S3FileAccessor implementation being functionally complete. The root cause is architectural: the connector doesn't follow Trino's standard Guice-based initialization pattern, which means configuration validation and dependency injection don't happen properly.

Research of official Trino connectors (Hive, Iceberg, Delta Lake) reveals that all S3-enabled connectors use:
1. Guice Bootstrap/Injector for dependency injection
2. Configuration validation through Airlift's `@Config` annotations
3. FileSystemModule for filesystem abstraction (including S3)
4. Table functions retrieved from injector after initialization

The current implementation uses direct instantiation and manual configuration parsing, which causes silent failures when S3 properties are present.

## What Changes

**Architectural Refactoring** (BREAKING for configuration):
- Adopt Trino's standard Guice-based connector initialization pattern
- Use Trino's built-in `TrinoFileSystem` instead of custom `FileAccessor` interface
- Integrate `FileSystemModule` for S3 support with standard Trino S3 properties
- Add proper configuration validation using Airlift `@Config` annotations
- Move table function registration to Guice module bindings

**Migration Path**:
- Deprecate custom `mcap.s3.*` properties in favor of standard Trino S3 properties
- Provide migration guide from `FileAccessor` to `TrinoFileSystem`
- Keep LocalFileAccessor as fallback during migration

## Impact

**Affected Specs**:
- `s3-file-accessor` - Modified to use TrinoFileSystem and standard Trino patterns
- `mcap-table-function` - Modified to use Guice injection for table function registration

**Affected Code**:
- `McapConnectorFactory.java` - Add Guice Bootstrap/Injector pattern
- `McapConnector.java` - Receive table functions via constructor injection
- `S3FileAccessor.java` - Migrate to TrinoFileSystem interface or remove
- `FileAccessorFactory.java` - Replace with Guice module
- New: `McapModule.java` - Guice module for dependency bindings
- New: `McapConfig.java` - Configuration with `@Config` validation

**Breaking Changes**:
- **BREAKING**: S3 configuration properties change from `mcap.s3.*` to Trino standard `fs.native-s3.*` and `s3.*`
  - Old: `mcap.s3.endpoint`, `mcap.s3.region`, etc.
  - New: `s3.endpoint`, `s3.region`, `fs.native-s3.enabled=true`
- **BREAKING**: `FileAccessor` interface may be replaced by `TrinoFileSystem`

**Benefits**:
- Standard Trino configuration properties (better documentation, familiar to users)
- Automatic configuration validation with clear error messages
- Proper dependency injection and lifecycle management
- Compatible with all Trino filesystem features (caching, credentials, etc.)
- S3 table functions will work correctly

**Test Impact**:
- 6 disabled TestTrinoWithMinIOIT tests will be re-enabled
- Catalog configuration in tests updated to use standard properties
- May need to update TestS3FileAccessorIT if interface changes

**Documentation Impact**:
- Update README.md with new S3 configuration format
- Add migration guide from old to new properties
- Update S3_IMPLEMENTATION_STATUS.md with resolution details
