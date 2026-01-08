# Proposal: Add Integration Tests with TestContainers

## Why

Currently, the Trino MCAP connector has:
- ✅ Unit tests for `McapReader` parsing logic
- ✅ Unit tests for `LocalFileAccessor` file operations
- ✅ Basic structure tests for table function components
- ❌ No end-to-end integration tests with a running Trino instance

**Problems without integration tests:**
1. **No validation of SQL query execution** - We don't verify that `SELECT * FROM TABLE(mcap_metadata(...))` actually works
2. **No validation of Trino SPI integration** - Plugin loading, connector registration, and query planning are untested
3. **No validation of complex type handling** - ARRAY<ROW> and nested MAP types may not serialize correctly
4. **No confidence in deployment** - Can't verify the connector works in a real Trino environment
5. **No examples for users** - No clear demonstration of how to use the connector

**Why TestContainers?**
- Uses Docker (already available, no host installation required)
- Follows TestContainers best practices for integration testing
- Provides real Trino instances for testing
- Enables reproducible test environments
- Industry-standard approach for connector testing

## What

Implement comprehensive integration tests using TestContainers that:

1. **Spin up a real Trino container** with the MCAP connector installed
2. **Execute actual SQL queries** against MCAP test files
3. **Validate query results** including complex nested types
4. **Test error scenarios** (file not found, invalid MCAP, etc.)
5. **Provide clear examples** in `examples/` directory demonstrating connector usage

### Scope

**In Scope:**
- TestContainers setup with Trino container
- Integration test class with multiple test scenarios
- Test MCAP file catalog configuration
- SQL query execution and result validation
- Examples directory with:
  - Sample MCAP files
  - SQL query examples
  - Expected results documentation
  - README explaining how to use the connector
- CI/CD considerations (test execution time, resource usage)

**Out of Scope:**
- Performance testing (separate concern)
- S3/MinIO integration testing (future enhancement)
- Message deserialization testing (feature doesn't exist yet)
- Multi-node Trino cluster testing (single node sufficient)

## How

### Architecture

```
trino-mcap/
├── src/
│   ├── test/
│   │   ├── java/
│   │   │   └── io/trino/plugin/mcap/
│   │   │       ├── TestMcapIntegration.java        # Main integration test
│   │   │       └── TrinoContainer.java             # TestContainers setup
│   │   └── resources/
│   │       ├── catalog/
│   │       │   └── mcap.properties                 # Test catalog config
│   │       └── mcap/                               # Test MCAP files (reuse existing)
└── examples/
    ├── README.md                                    # Usage guide
    ├── queries/
    │   ├── 01-basic-metadata.sql                   # Simple query
    │   ├── 02-channel-analysis.sql                 # Working with channels
    │   ├── 03-metadata-extraction.sql              # Working with metadata
    │   └── 04-time-range-analysis.sql              # Time-based queries
    └── data/
        ├── sample.mcap                              # Sample MCAP file
        └── expected-results.md                      # Expected output
```

### TestContainers Setup

1. **Add Dependencies:**
   - `testcontainers` - Core TestContainers library
   - `testcontainers-junit-jupiter` - JUnit 5 integration
   - Trino JDBC driver (already present)

2. **Create Trino Container:**
   - Use official Trino Docker image
   - Mount connector plugin JAR
   - Mount catalog configuration
   - Mount test MCAP files
   - Expose JDBC port

3. **Container Lifecycle:**
   - Start container once per test class (@BeforeAll)
   - Execute multiple tests against same instance
   - Clean up on shutdown (@AfterAll)

### Test Scenarios

1. **Test: Basic Metadata Query**
   - Query: `SELECT * FROM TABLE(mcap_metadata(PATH => '/test/minimal.mcap'))`
   - Validates: File path, size, basic metadata

2. **Test: Channel Extraction**
   - Query: `SELECT file_path, channels FROM TABLE(mcap_metadata(PATH => '/test/multi-channel.mcap'))`
   - Validates: ARRAY<ROW<...>> deserialization, channel data accuracy

3. **Test: Nested Metadata Access**
   - Query: `SELECT metadata FROM TABLE(mcap_metadata(PATH => '/test/metadata-only.mcap'))`
   - Validates: MAP<VARCHAR, MAP<VARCHAR, VARCHAR>> deserialization

4. **Test: Cross Join with Unnest**
   - Query: `SELECT c.topic, c.schema_name FROM TABLE(mcap_metadata(...)) CROSS JOIN UNNEST(channels) AS c`
   - Validates: Complex query patterns users will actually use

5. **Test: File Not Found**
   - Query: `SELECT * FROM TABLE(mcap_metadata(PATH => '/nonexistent.mcap'))`
   - Validates: Error handling

6. **Test: Invalid MCAP File**
   - Query: `SELECT * FROM TABLE(mcap_metadata(PATH => '/test/invalid-magic.mcap'))`
   - Validates: Parser error handling

### Examples Directory

Create comprehensive examples showing real-world usage:

```sql
-- examples/queries/01-basic-metadata.sql
-- Get basic metadata from an MCAP file
SELECT 
    file_path,
    file_size_bytes,
    message_count,
    (end_time_ns - start_time_ns) / 1e9 AS duration_seconds
FROM TABLE(mcap_metadata(PATH => 'file:///path/to/data.mcap'));

-- examples/queries/02-channel-analysis.sql
-- Analyze all channels in the MCAP file
SELECT 
    c.channel_id,
    c.topic,
    c.message_encoding,
    c.schema_name
FROM TABLE(mcap_metadata(PATH => 'file:///path/to/data.mcap'))
CROSS JOIN UNNEST(channels) AS c
ORDER BY c.channel_id;

-- examples/queries/03-metadata-extraction.sql
-- Extract specific metadata values
SELECT 
    m.key AS metadata_name,
    m.value AS metadata_values
FROM TABLE(mcap_metadata(PATH => 'file:///path/to/data.mcap'))
CROSS JOIN UNNEST(metadata) AS m(key, value);

-- examples/queries/04-time-range-analysis.sql
-- Compare time ranges across multiple MCAP files
SELECT 
    file_path,
    from_unixtime(start_time_ns / 1e9) AS start_time,
    from_unixtime(end_time_ns / 1e9) AS end_time,
    message_count
FROM TABLE(mcap_metadata(PATH => 'file:///path/to/file1.mcap'))
UNION ALL
SELECT 
    file_path,
    from_unixtime(start_time_ns / 1e9),
    from_unixtime(end_time_ns / 1e9),
    message_count
FROM TABLE(mcap_metadata(PATH => 'file:///path/to/file2.mcap'));
```

## Success Criteria

1. ✅ Integration tests run successfully with TestContainers
2. ✅ All test scenarios pass (basic query, channels, metadata, error cases)
3. ✅ Tests complete in reasonable time (< 60 seconds total)
4. ✅ Examples directory provides clear usage documentation
5. ✅ README explains how to run queries against MCAP files
6. ✅ No manual installation required (Docker only)

## Dependencies

- Docker installed and running (user responsibility)
- TestContainers library (added to pom.xml)
- Official Trino Docker image (pulled automatically)
- Existing test MCAP files (reuse from src/test/resources/mcap/)

## Risks and Mitigations

| Risk | Impact | Mitigation |
|------|--------|------------|
| TestContainers slow in CI | Medium | Use single container for all tests, cache Docker images |
| Docker not available | High | Document Docker requirement, provide skip flag for tests |
| Trino image download large | Low | One-time download, cached by Docker |
| Complex type serialization issues | High | Comprehensive assertions on nested structures |
| Example queries become stale | Medium | Include examples in integration tests to keep them validated |

## Timeline Estimate

- TestContainers setup: 2 tasks
- Integration test implementation: 3 tasks
- Examples creation: 2 tasks
- Documentation: 1 task

Total: ~8 implementation tasks

## Alternatives Considered

1. **Trino's DistributedQueryRunner (in-process)**
   - Pros: No Docker needed, faster
   - Cons: Doesn't test real deployment, complex setup
   - Decision: TestContainers more realistic

2. **Manual Trino instance**
   - Pros: Full control
   - Cons: Not automated, not reproducible, CI/CD complexity
   - Decision: TestContainers is automated

3. **Mock-based testing**
   - Pros: Fast, no dependencies
   - Cons: Doesn't test actual Trino integration
   - Decision: Need real integration tests

## Follow-up Work

After this change:
- Add performance benchmarks (separate feature)
- Add S3/MinIO integration tests (separate feature)
- Add CI/CD pipeline configuration (separate task)
- Add examples for message deserialization (after that feature exists)
