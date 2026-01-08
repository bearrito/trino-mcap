# Tasks: Add S3/MinIO File Accessor Support

## Phase 1: Core S3 Implementation
### Task 1: S3 Configuration
- [ ] 1.1 Create `S3FileAccessorConfig.java` with endpoint, region, access key, secret key, path-style-access properties
- [ ] 1.2 Add configuration validation (region required, credentials optional for default chain)

**Estimated complexity:** Simple
**Files created:** `src/main/java/io/trino/plugin/mcap/S3FileAccessorConfig.java`

### Task 2: S3 File Accessor
- [ ] 2.1 Create `S3FileAccessor.java` implementing FileAccessor interface
- [ ] 2.2 Implement `parseS3Uri()` to extract bucket and key from `s3://bucket/path/to/file.mcap`
- [ ] 2.3 Implement `openFile()` using S3Client.getObject()
- [ ] 2.4 Implement `getFileSize()` using S3Client.headObject()
- [ ] 2.5 Implement `exists()` using headObject with exception handling for NoSuchKeyException
- [ ] 2.6 Support both static credentials and DefaultCredentialsProvider chain

**Estimated complexity:** Medium
**Files created:** `src/main/java/io/trino/plugin/mcap/S3FileAccessor.java`

### Task 3: S3 Unit Tests
- [ ] 3.1 Create `TestS3FileAccessor.java` with mocked S3Client
- [ ] 3.2 Test `parseS3Uri()` with valid and invalid URIs
- [ ] 3.3 Test `openFile()` returns InputStream from S3
- [ ] 3.4 Test `getFileSize()` returns correct content length
- [ ] 3.5 Test `exists()` returns true for existing files, false for NoSuchKeyException
- [ ] 3.6 Verify all existing unit tests still pass

**Estimated complexity:** Medium
**Files created:** `src/test/java/io/trino/plugin/mcap/TestS3FileAccessor.java`

## Phase 2: Composite Accessor Pattern
### Task 4: Composite File Accessor
- [ ] 4.1 Create `CompositeFileAccessor.java` implementing FileAccessor
- [ ] 4.2 Route to S3FileAccessor for `s3://` URIs
- [ ] 4.3 Route to LocalFileAccessor for `file://` and absolute paths
- [ ] 4.4 Throw McapException if S3 not configured but `s3://` URI requested

**Estimated complexity:** Simple
**Files created:** `src/main/java/io/trino/plugin/mcap/CompositeFileAccessor.java`

### Task 5: File Accessor Factory
- [ ] 5.1 Create `FileAccessorFactory.java` to build accessors from config Map
- [ ] 5.2 Parse S3 config properties from catalog configuration
- [ ] 5.3 Create S3FileAccessor only if S3 endpoint is configured
- [ ] 5.4 Always include LocalFileAccessor for local file support

**Estimated complexity:** Simple
**Files created:** `src/main/java/io/trino/plugin/mcap/FileAccessorFactory.java`

### Task 6: Integrate Factory into Connector
- [ ] 6.1 Modify `McapConnectorFactory.java` to use FileAccessorFactory
- [ ] 6.2 Pass catalog config Map to factory
- [ ] 6.3 Create `TestCompositeFileAccessor.java` unit tests
- [ ] 6.4 Verify all existing tests still pass

**Estimated complexity:** Simple
**Files modified:** `src/main/java/io/trino/plugin/mcap/McapConnectorFactory.java`
**Files created:** `src/test/java/io/trino/plugin/mcap/TestCompositeFileAccessor.java`

## Phase 3: MinIO TestContainer
### Task 7: Add Dependencies
- [ ] 7.1 Add `org.testcontainers:minio` dependency to pom.xml
- [ ] 7.2 Add `io.minio:minio` client dependency to pom.xml (version 8.5.7)
- [ ] 7.3 Verify dependencies resolve correctly

**Estimated complexity:** Simple
**Files modified:** `pom.xml`

### Task 8: MinIO Test Container
- [ ] 8.1 Create `MinIOTestContainer.java` extending MinIOContainer
- [ ] 8.2 Add `uploadTestFiles()` method to upload MCAP files from test resources
- [ ] 8.3 Add helper methods for getting S3 URL, credentials
- [ ] 8.4 Test container starts and accepts uploads

**Estimated complexity:** Medium
**Files created:** `src/test/java/io/trino/plugin/mcap/MinIOTestContainer.java`

### Task 9: S3 Integration Tests
- [ ] 9.1 Create `TestS3FileAccessorIT.java` integration test
- [ ] 9.2 Test `openFile()` against real MinIO container
- [ ] 9.3 Test `getFileSize()` against real MinIO container
- [ ] 9.4 Test `exists()` against real MinIO container
- [ ] 9.5 Test reading MCAP metadata from S3-stored file

**Estimated complexity:** Medium
**Files created:** `src/test/java/io/trino/plugin/mcap/TestS3FileAccessorIT.java`

## Phase 4: Multi-Container Integration
### Task 10: Trino Container Network Support
- [ ] 10.1 Add `withSharedNetwork(Network)` method to TrinoTestContainer
- [ ] 10.2 Add `withS3Config(endpoint, accessKey, secretKey)` method
- [ ] 10.3 Generate dynamic catalog config with S3 properties
- [ ] 10.4 Test Trino can start with S3-enabled catalog

**Estimated complexity:** Medium
**Files modified:** `src/test/java/io/trino/plugin/mcap/TrinoTestContainer.java`

### Task 11: Full Integration Tests
- [ ] 11.1 Create `TestTrinoWithMinIOIT.java` with shared Docker network
- [ ] 11.2 Test SQL query against S3-stored MCAP file: `SELECT * FROM TABLE(system.mcap_metadata('s3://bucket/file.mcap'))`
- [ ] 11.3 Test local file queries still work when S3 is configured
- [ ] 11.4 Test error handling for non-existent S3 files
- [ ] 11.5 Verify all tests pass (unit + integration)

**Estimated complexity:** Complex
**Files created:** `src/test/java/io/trino/plugin/mcap/TestTrinoWithMinIOIT.java`

## Phase 5: Documentation
### Task 12: Update Documentation
- [ ] 12.1 Update README.md with S3 configuration examples
- [ ] 12.2 Update ARCHITECTURE.md with S3FileAccessor component diagram
- [ ] 12.3 Add example catalog configuration for MinIO
- [ ] 12.4 Add example catalog configuration for AWS S3

**Estimated complexity:** Simple
**Files modified:** `README.md`, `ARCHITECTURE.md`

## Verification Checklist
- [ ] All existing unit tests pass (no regressions)
- [ ] S3FileAccessor unit tests pass with mocked S3Client
- [ ] MinIO integration tests pass with real container
- [ ] Trino + MinIO integration tests pass
- [ ] Local filesystem queries still work when S3 is configured
- [ ] Error handling for missing S3 config when using s3:// URIs
- [ ] Error handling for invalid S3 credentials
- [ ] Error handling for non-existent S3 files
