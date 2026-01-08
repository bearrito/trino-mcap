# Proposal: Add MCAP Metadata Reader

## Why

Robotics engineers and data analysts need to inspect MCAP files to understand their contents before querying message data. MCAP files contain rich metadata including:
- Summary information (message counts, duration, compression)
- Channel/topic listings with schemas
- Statistics for each channel
- Custom metadata attachments

Currently, there is no way to query this metadata from Trino. Users must use separate MCAP CLI tools or libraries to inspect files before analyzing data, breaking the unified SQL workflow.

This change enables SQL-based metadata inspection directly from Trino using a table function, allowing users to:
- Discover available channels/topics in MCAP files
- Understand message types and schemas
- Check file statistics before running expensive queries
- Catalog MCAP files across filesystem, S3, or MinIO storage

## What

Add a Trino table function `mcap_metadata(path)` that reads MCAP file headers and metadata without deserializing message chunks. The function will:

1. Accept file paths from local filesystem, S3, or MinIO
2. Parse MCAP file structure up to metadata/statistics records
3. Return a result set with metadata fields as columns
4. Support multiple files via pattern matching or explicit paths

Example usage:
```sql
SELECT * FROM mcap_metadata('file:///data/robot_log.mcap');
SELECT * FROM mcap_metadata('s3://bucket/logs/*.mcap');
SELECT * FROM mcap_metadata('http://minio:9000/bucket/robot_log.mcap');
```

Result set columns will include:
- File path/location
- File size
- Message count
- Start/end timestamps
- Channel information (topic name, schema, message type)
- Compression details
- Custom metadata key-value pairs

## Scope

**In Scope:**
- Trino table function implementation for metadata reading
- MCAP file parsing (header, footer, metadata records only)
- Support for local filesystem paths
- Support for S3 paths
- Support for MinIO/S3-compatible storage
- Basic error handling for invalid files
- Unit tests with generated test MCAP files

**Out of Scope:**
- Message chunk deserialization (future change)
- Schema registry integration (future change)
- Writing/modifying MCAP files
- Advanced filtering/predicate pushdown (can be added later)
- Catalog integration (files accessed directly by path)
- Full integration tests with TestContainers (deferred to Phase 2)

**Deferred Decisions:**
- Exact column schema for result set (will refine during implementation)
- Whether to return one row per file or one row per channel (will clarify in spec)
- Handling of very large metadata sections (initial version loads metadata into memory)
- Choice of MCAP parsing library (Kaitai Struct vs custom implementation vs JNI bindings)

## Testing Strategy

### Phase 1: Unit Tests (This Change)

**MCAP Test File Generation:**
- Use Python MCAP library to generate small test files (< 100KB each)
- Check test files into repository at `src/test/resources/mcap/`
- Test file scenarios:
  - `minimal.mcap` - Header and footer only, no data
  - `metadata-only.mcap` - Single metadata record
  - `metadata-multiple.mcap` - Multiple metadata records with various key-value pairs
  - `single-channel.mcap` - One channel definition with schema
  - `multi-channel.mcap` - Multiple channels (simulating ROS 2 topics)
  - `invalid-magic.mcap` - Corrupted file for error handling tests

**Testing Framework:**
- JUnit 5 as testing framework
- `QueryAssertions` from Trino for lightweight SQL query testing
- AssertJ for fluent assertions
- No full cluster required for unit tests

**Test Coverage:**
1. MCAP parsing logic (separate from Trino integration)
   - Valid file structure parsing
   - Metadata record extraction
   - Channel information parsing
   - Error handling for invalid files
2. Table function registration and metadata
3. Query execution with local test files
4. File access layer (filesystem only, S3 mocked)

**Example Test Structure:**
```java
@TestInstance(PER_CLASS)
class TestMcapMetadataFunction {
    private final QueryAssertions assertions = new QueryAssertions();
    
    @AfterAll
    void teardown() {
        assertions.close();
    }
    
    @Test
    void testMinimalFile() {
        assertThat(assertions.query(
            "SELECT * FROM mcap_metadata('classpath:/mcap/minimal.mcap')"
        )).matches("...");
    }
    
    @Test
    void testMetadataExtraction() {
        // Test metadata key-value parsing
    }
}
```

### Phase 2: Integration Tests (Future Change)

Deferred to a future change after basic functionality is working:
- Full `BaseConnectorTest` implementation with 3-node cluster
- TestContainers for MinIO/S3 testing
- Real ROS 2 MCAP files (multi-GB files)
- Performance testing with large files
- Concurrent access patterns

### MCAP Library Decision

**Options Evaluated:**
1. **Kaitai Struct Java Parser** - Auto-generated from MCAP spec, read-only
2. **Custom Java Implementation** - Write minimal reader for our use case
3. **JNI Bindings** - Wrap C++/Rust/Go libraries

**Initial Approach:**
- Start with Kaitai Struct or custom implementation for metadata-only reading
- Keeps dependencies minimal
- Can switch to JNI bindings later if needed for message deserialization

## Risks & Considerations

1. **No Official Java MCAP Library**: Foxglove doesn't provide native Java support. Mitigation: Use Kaitai Struct parser or implement minimal reader (MCAP spec is well-documented).

2. **File Access Patterns**: Opening many files for metadata reading could be slow. Mitigation: Start with simple implementation, optimize if needed.

3. **S3/MinIO Authentication**: Need to handle credentials properly. Mitigation: Leverage Trino's existing S3 configuration and credential providers.

4. **Large Metadata Sections**: Some MCAP files may have extensive metadata. Mitigation: Initial version acceptable to load metadata into memory since it's typically much smaller than message data (metadata is usually < 1MB even for large files).

5. **Testing Without Official Library**: Need to generate test files externally. Mitigation: Use Python MCAP library to create test files, check into repository.

## Dependencies

**Runtime:**
- Trino SPI for table functions
- S3 filesystem support (Hadoop/AWS SDK integration for Trino)
- MCAP parsing library (Kaitai Struct or custom implementation)

**Build & Test:**
- JUnit 5 (testing framework)
- AssertJ (fluent assertions)
- Python MCAP library (for generating test files, not a runtime dependency)
- Trino testing infrastructure (`QueryAssertions`)

**Test File Generation (Build-time only):**
- Python 3.8+ with `mcap` package
- Script to generate test MCAP files (checked into repository)

## Success Criteria

The change is successful when:
1. Users can execute `SELECT * FROM mcap_metadata('path')` in Trino
2. Metadata is correctly parsed and returned for local files
3. Metadata is correctly parsed and returned for S3/MinIO files
4. Invalid files return clear error messages
5. Unit tests pass for all test file scenarios
6. Code review approved
7. Documentation updated with usage examples

## Future Enhancements

After this change is complete, future changes will add:
- Message chunk deserialization and querying
- Integration tests with TestContainers
- Performance optimization for large files
- Predicate pushdown for filtering
- Catalog integration for automatic file discovery
