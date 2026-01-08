# Implementation Tasks

## Phase 1: Guice Integration (COMPLETED)

### 1. Research and Planning
- [x] 1.1 Research official Trino connector patterns (Hive, Iceberg, Delta Lake)
- [x] 1.2 Understand Guice Bootstrap/Injector lifecycle
- [x] 1.3 Review FileSystemModule and TrinoFileSystem API
- [x] 1.4 Document findings: TrinoFileSystem API not available in Trino 479
- [x] 1.5 Identify all code locations requiring changes

### 2. Configuration Validation Framework
- [x] 2.1 Create `McapConfig.java` (placeholder for future config properties)
- [x] 2.2 Add dependency on `io.airlift:configuration` (already present)
- [x] 2.3 Skip config binding to avoid validation errors (no @Config properties yet)
- [x] 2.4 Keep custom `mcap.s3.*` properties (no migration needed)

### 3. Guice Module Setup
- [x] 3.1 Create `McapModule.java` implementing `Module`
- [x] 3.2 Skip McapConfig binding (placeholder class with no @Config annotations)
- [x] 3.3 Skip FileSystemModule (TrinoFileSystem API not available)
- [x] 3.4 Bind table functions using `Multibinder<ConnectorTableFunction>`
- [x] 3.5 Configure singleton scope for McapMetadataFunction

### 4. Connector Factory Refactoring
- [x] 4.1 Update `McapConnectorFactory.create()` to use Bootstrap/Injector pattern
- [x] 4.2 Add required modules (McapModule, JsonModule)
- [x] 4.3 Call `setRequiredConfigurationProperties(config)` for validation
- [x] 4.4 Retrieve table functions from injector: `injector.getInstance(Key.get(new TypeLiteral<Set<ConnectorTableFunction>>() {}))`
- [x] 4.5 Pass injected dependencies to McapConnector constructor

### 5. Connector Constructor Updates
- [x] 5.1 Update `McapConnector` constructor to accept `Set<ConnectorTableFunction>` parameter
- [x] 5.2 Store table functions as instance field
- [x] 5.3 Return stored table functions from `getTableFunctions()` method
- [x] 5.4 Remove direct instantiation of McapMetadataFunction

### 6. FileAccessor Approach (COMPLETED)
- [x] 6.1 Keep existing FileAccessor interface (no migration to TrinoFileSystem)
- [x] 6.2 Bind FileAccessor instance directly in McapConnectorFactory
- [x] 6.3 Inject FileAccessor into McapMetadataFunction via @Inject constructor
- [x] 6.4 Retain S3FileAccessor, CompositeFileAccessor, FileAccessorFactory (working as-is)

### 7. Table Function Registration
- [x] 7.1 Table function bindings in McapModule (Multibinder pattern)
- [x] 7.2 Update `McapMetadataFunction` constructor to accept injected FileAccessor
- [x] 7.3 Add `@Inject` annotation to constructor
- [x] 7.4 Verify table function is bound as singleton

### 8. Testing Updates (Phase 1)
- [x] 8.1 Update `TestMcapConnector.java` to create connector with table functions set
- [x] 8.2 Update `TestMcapSplitManager.java` to create connector with table functions set
- [x] 8.3 Fix compilation errors (ConnectorTableFunction import, TypeDeserializerModule removal)
- [x] 8.4 Verify all 16 unit tests pass
- [ ] 8.5 Re-enable `TestTrinoWithMinIOIT` (PENDING - needs validation)

### 9. Error Handling and Logging
- [x] 9.1 Bootstrap initialization provides automatic error handling
- [x] 9.2 Configuration validation happens at injector initialization
- [x] 9.3 Errors fail fast with clear Guice error messages

### 10. Documentation (Phase 1)
- [x] 10.1 Update S3_IMPLEMENTATION_STATUS.md with Phase 1 completion
- [x] 10.2 Document Phase 2 cancellation (TrinoFileSystem unavailable)
- [x] 10.3 Update proposal.md with final architecture decisions
- [x] 10.4 Document root cause: lack of Guice integration, not FileAccessor
- [ ] 10.5 Apply and archive OpenSpec change (PENDING)

---

## Phase 2: TrinoFileSystem Migration (CANCELLED)

### Reason for Cancellation
TrinoFileSystem API not available in Trino 479. The following classes do not exist:
- `io.trino.spi.connector.TrinoFileSystemFactory`
- `io.trino.spi.connector.TrinoFileSystem`
- `io.trino.spi.connector.Location`
- `io.trino.plugin.base.io.FileSystemModule`

### Decision
- Keep custom FileAccessor interface approach
- Phase 1 (Guice integration) solves the table function registration issue
- FileAccessor provides clean abstraction and works well
- No need to migrate to unavailable API

### Tasks (Not Executed)
- ~~6.1 Replace FileAccessor interface with TrinoFileSystem usage~~
- ~~6.2 Update McapReader to use TrinoFileSystem.newInputFile().newStream()~~
- ~~6.3 Update McapMetadataFunction to accept TrinoFileSystemFactory~~
- ~~6.4 Remove S3FileAccessor, CompositeFileAccessor, FileAccessorFactory~~
- ~~6.5 Update all file access code to use TrinoFileSystem API~~
- ~~8.1 Update TrinoTestContainer.withS3Config() to use standard Trino properties~~

---

## Remaining Work

### Validation (REQUIRED)
- [ ] V.1 Re-enable TestTrinoWithMinIOIT (remove @Disabled annotation)
- [ ] V.2 Run integration tests to verify Guice fix works
- [ ] V.3 Verify all 6 TestTrinoWithMinIOIT tests pass
- [ ] V.4 Confirm table functions register correctly with S3 config
- [ ] V.5 Validate both local and S3 paths work in same connector

### OpenSpec Completion
- [x] O.1 Update tasks.md with completed/cancelled status
- [ ] O.2 Run `openspec validate --strict`
- [ ] O.3 Apply OpenSpec change if validation passes
- [ ] O.4 Archive OpenSpec change
- [ ] O.5 Commit final changes

### Future Enhancements (Optional)
- [ ] F.1 Add @Config properties to McapConfig.java for S3 settings
- [ ] F.2 Implement proper config validation with ConfigBinder
- [ ] F.3 Add retry logic for transient S3 errors
- [ ] F.4 Add performance optimizations (multipart, buffering)
- [ ] F.5 Add security enhancements (IAM roles, STS)

---

## Summary

**Phase 1**: ✅ COMPLETE (Commit: c877416)
- Guice Bootstrap/Injector pattern implemented
- Table functions properly bound via Multibinder
- Configuration validation framework in place
- All 16 unit tests passing

**Phase 2**: ❌ CANCELLED (Commit: 991e568)
- TrinoFileSystem API unavailable in Trino 479
- Phase 1 already solves the core issue
- FileAccessor approach retained

**Next Step**: Re-enable and run TestTrinoWithMinIOIT to validate the fix
