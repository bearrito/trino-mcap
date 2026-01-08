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

**Phase 1: Guice Integration** (COMPLETED):
- ✅ Adopt Trino's standard Guice-based connector initialization pattern
- ✅ Add proper configuration validation using Airlift `@Config` annotations
- ✅ Move table function registration to Guice module bindings
- ✅ Keep existing `FileAccessor` interface (LocalFileAccessor, S3FileAccessor, CompositeFileAccessor)
- ✅ Continue using custom `mcap.s3.*` properties

**Phase 2: ClassLoader Wrapper for Table Functions** (COMPLETED):
- ✅ Created `McapMetadataFunctionProvider` implementing `Provider<ConnectorTableFunction>`
- ✅ Wrapped table function with `ClassLoaderSafeConnectorTableFunction` for plugin classloader isolation
- ✅ Updated `McapModule` to use provider binding instead of direct binding
- ✅ Changed `trino-plugin-toolkit` dependency scope from `provided` to `compile` to include wrapper class
- ✅ Fixed table function schema from `"default"` to `"system"` (required by Trino)
- ✅ Updated test queries to use fully qualified names: `mcap.system.mcap_metadata(...)`
- ✅ Fixed UNNEST syntax to provide all 5 column aliases for channel ROW type

**Phase 3: TrinoFileSystem Migration** (CANCELLED - API Not Available):
- ❌ TrinoFileSystem API not available in Trino 479
- ❌ Classes not found: `io.trino.spi.connector.TrinoFileSystemFactory`, `io.trino.spi.connector.TrinoFileSystem`, `io.trino.spi.connector.Location`
- ❌ FileSystemModule not in trino-plugin-toolkit-479
- **Decision**: Keep FileAccessor approach, which is simpler and works well for our use case

**Final Architecture**:
- Guice Bootstrap/Injector for dependency injection
- Multibinder with Provider pattern for table function registration
- ClassLoaderSafeConnectorTableFunction wrapper for plugin classloader isolation
- FileAccessor interface for filesystem abstraction (custom, not Trino's)
- S3FileAccessor with lazy initialization for S3/MinIO support
- Custom `mcap.s3.*` configuration properties
- Table functions in `system` schema with fully qualified names

## Impact

**Affected Specs**:
- `s3-file-accessor` - Modified to use TrinoFileSystem and standard Trino patterns
- `mcap-table-function` - Modified to use Guice injection for table function registration

**Affected Code**:
- ✅ `McapConnectorFactory.java` - Added Guice Bootstrap/Injector pattern
- ✅ `McapConnector.java` - Receives table functions via constructor injection
- ✅ `McapMetadataFunction.java` - Changed schema to `"system"`, added `@Inject`
- ✅ `S3FileAccessor.java` - Retained (no changes needed)
- ✅ `FileAccessorFactory.java` - Retained (Guice binds FileAccessor instance directly)
- ✅ `pom.xml` - Changed `trino-plugin-toolkit` scope to `compile`
- ✅ `TestTrinoWithMinIOIT.java` - Updated queries to use `mcap.system.mcap_metadata(...)`, fixed UNNEST syntax
- ✅ New: `McapModule.java` - Guice module with Multibinder for table functions
- ✅ New: `McapConfig.java` - Configuration validation with `@Config` annotations
- ✅ New: `McapMetadataFunctionProvider.java` - Provider wrapping function with ClassLoaderSafeConnectorTableFunction
- ✅ New: `Makefile` - Build automation for clean, package, and test targets
- ✅ New: Documentation updates for Trino repository reference in `.gitignore`, `CLAUDE.md`, `AGENTS.md`

**Breaking Changes**:
- **NONE**: S3 configuration properties remain `mcap.s3.*` (no breaking changes)
- **NONE**: `FileAccessor` interface retained (no migration needed)
- **Query Syntax**: Users must now use fully qualified function names: `mcap.system.mcap_metadata(PATH => '...')` instead of just `mcap_metadata(PATH => '...')`

**Benefits**:
- ✅ Proper Guice-based dependency injection (follows Trino standards)
- ✅ Automatic configuration validation with clear error messages
- ✅ Table functions properly registered via Multibinder with Provider pattern
- ✅ Plugin classloader isolation correctly handled
- ✅ **S3 table functions now work correctly** - all tests passing
- ✅ Simple FileAccessor interface retained (no complex migration needed)
- ✅ Follows official JDBC connector patterns for table function registration

**Test Impact**:
- ✅ All 6 TestTrinoWithMinIOIT tests now passing (re-enabled and fixed)
- ✅ All 6 TestS3FileAccessorIT tests passing
- ✅ **12/12 integration tests passing**
- ✅ All 16 unit tests still passing
- All catalog configuration remains unchanged (same `mcap.s3.*` properties)

**Documentation Impact**:
- Update S3_IMPLEMENTATION_STATUS.md with Phase 1 completion and Phase 2 cancellation
- No breaking changes to document (configuration format unchanged)
- Add note about Guice integration as the solution
