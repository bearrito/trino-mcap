# Implementation Tasks

## 1. Research and Planning
- [x] 1.1 Research official Trino connector patterns (Hive, Iceberg, Delta Lake)
- [x] 1.2 Understand Guice Bootstrap/Injector lifecycle
- [x] 1.3 Review FileSystemModule and TrinoFileSystem API
- [ ] 1.4 Document migration strategy from FileAccessor to TrinoFileSystem
- [ ] 1.5 Identify all code locations requiring changes

## 2. Configuration Validation Framework
- [ ] 2.1 Create `McapConfig.java` with `@Config` annotations for S3 properties
- [ ] 2.2 Add dependency on `io.airlift:configuration` for config binding
- [ ] 2.3 Test configuration validation with valid and invalid properties
- [ ] 2.4 Document standard Trino S3 properties (s3.endpoint, s3.region, etc.)

## 3. Guice Module Setup
- [ ] 3.1 Create `McapModule.java` extending `AbstractConfigurationAwareModule`
- [ ] 3.2 Bind `McapConfig` using `ConfigBinder.configBinder(binder).bindConfig()`
- [ ] 3.3 Add `FileSystemModule` to handle S3 filesystem registration
- [ ] 3.4 Bind table functions using `Multibinder<ConnectorTableFunction>`
- [ ] 3.5 Configure singleton scopes for stateful components

## 4. Connector Factory Refactoring
- [ ] 4.1 Update `McapConnectorFactory.create()` to use Bootstrap/Injector pattern
- [ ] 4.2 Add required modules (McapModule, FileSystemModule, JsonModule, etc.)
- [ ] 4.3 Call `setRequiredConfigurationProperties(config)` for validation
- [ ] 4.4 Retrieve table functions from injector: `injector.getInstance(new Key<Set<ConnectorTableFunction>>() {})`
- [ ] 4.5 Pass injected dependencies to McapConnector constructor

## 5. Connector Constructor Updates
- [ ] 5.1 Update `McapConnector` constructor to accept `Set<ConnectorTableFunction>` parameter
- [ ] 5.2 Store table functions as instance field
- [ ] 5.3 Return stored table functions from `getTableFunctions()` method
- [ ] 5.4 Remove direct instantiation of McapMetadataFunction

## 6. FileSystem Migration (Choose One Approach)

### Option A: Migrate to TrinoFileSystem (Recommended)
- [ ] 6.1 Replace `FileAccessor` interface with `TrinoFileSystem` usage
- [ ] 6.2 Update `McapReader` to use `TrinoFileSystem.newInputFile(location).newStream()`
- [ ] 6.3 Update `McapMetadataFunction` to accept `TrinoFileSystemFactory` via injection
- [ ] 6.4 Remove `S3FileAccessor`, `CompositeFileAccessor`, `FileAccessorFactory`
- [ ] 6.5 Update all file access code to use TrinoFileSystem API

### Option B: Keep FileAccessor with Guice Provider
- [ ] 6.1 Create `FileAccessorProvider` implementing `Provider<FileAccessor>`
- [ ] 6.2 Move FileAccessor creation logic to provider with proper error handling
- [ ] 6.3 Bind FileAccessor using `.toProvider(FileAccessorProvider.class).in(Scopes.SINGLETON)`
- [ ] 6.4 Inject FileAccessor into table functions via Guice

## 7. Table Function Registration
- [ ] 7.1 Create `McapTableFunctionModule` for table function bindings
- [ ] 7.2 Update `McapMetadataFunction` constructor to accept injected dependencies
- [ ] 7.3 Remove `@JsonCreator` if present (Guice handles instantiation)
- [ ] 7.4 Verify table function is bound as singleton or per-request as appropriate

## 8. Testing Updates
- [ ] 8.1 Update `TrinoTestContainer.withS3Config()` to use standard Trino properties
  - Change `mcap.s3.endpoint` → `s3.endpoint`
  - Add `fs.native-s3.enabled=true`
- [ ] 8.2 Re-enable `TestTrinoWithMinIOIT` (remove `@Disabled`)
- [ ] 8.3 Update `TestS3FileAccessorIT` if FileAccessor interface changes
- [ ] 8.4 Add test for configuration validation (invalid S3 config should fail fast)
- [ ] 8.5 Add test for local files when S3 is configured (backward compatibility)

## 9. Error Handling and Logging
- [ ] 9.1 Add debug logging to McapModule setup
- [ ] 9.2 Add debug logging to FileSystemModule integration
- [ ] 9.3 Ensure configuration errors throw clear exceptions with property names
- [ ] 9.4 Add logging for S3 client initialization success/failure

## 10. Documentation
- [ ] 10.1 Update README.md with new S3 configuration format
- [ ] 10.2 Add migration guide from `mcap.s3.*` to standard properties
- [ ] 10.3 Update ARCHITECTURE.md with Guice initialization flow diagram
- [ ] 10.4 Update S3_IMPLEMENTATION_STATUS.md with resolution details
- [ ] 10.5 Add example catalog configurations for S3 and MinIO

## 11. Dependency Management
- [ ] 11.1 Add `io.airlift:configuration` dependency if not present
- [ ] 11.2 Add `io.airlift:bootstrap` dependency if not present
- [ ] 11.3 Verify `com.google.inject:guice` dependency version
- [ ] 11.4 Check for conflicts with Trino's provided dependencies
- [ ] 11.5 Update pom.xml with proper scopes (provided vs compile)

## 12. Integration Testing
- [ ] 12.1 Test with MinIO container (TestTrinoWithMinIOIT)
- [ ] 12.2 Test with real AWS S3 (manual verification or CI integration)
- [ ] 12.3 Test with invalid S3 credentials (should fail fast with clear error)
- [ ] 12.4 Test with missing S3 config (should work with local files only)
- [ ] 12.5 Test table function registration in all scenarios

## 13. Regression Testing
- [ ] 13.1 Run full test suite and verify 100% pass rate
- [ ] 13.2 Test local filesystem access (should still work)
- [ ] 13.3 Test mcap_metadata() table function with local files
- [ ] 13.4 Test mcap_metadata() table function with S3 files
- [ ] 13.5 Verify plugin packages correctly with all dependencies

## 14. Final Validation
- [ ] 14.1 Run `openspec validate fix-s3-table-function-registration --strict`
- [ ] 14.2 Review all spec deltas for accuracy
- [ ] 14.3 Confirm all tasks marked complete
- [ ] 14.4 Update proposal.md if scope changed during implementation
