# Tasks: Add Integration Tests with TestContainers

## Phase 1: Setup (Dependencies and Configuration)

### Task 1: Add TestContainers Dependencies
- [ ] Add `testcontainers` dependency to pom.xml (latest stable version)
- [ ] Add `testcontainers-junit-jupiter` for JUnit 5 integration
- [ ] Verify Trino JDBC driver is already in dependencies (should exist)
- [ ] Add scope=test for all test dependencies
- [ ] Run `mvn dependency:tree` to verify no conflicts

**Estimated complexity:** Simple
**Files modified:** `pom.xml`

### Task 2: Create Test Catalog Configuration
- [ ] Create `src/test/resources/catalog/mcap.properties`
- [ ] Configure connector.name=mcap
- [ ] Verify test MCAP files already exist in `src/test/resources/mcap/`
- [ ] Plan volume mounts for Docker container

**Estimated complexity:** Simple
**Files created:** `src/test/resources/catalog/mcap.properties`

## Phase 2: TestContainers Infrastructure

### Task 3: Create Trino TestContainer Utility
- [ ] Create `TrinoTestContainer.java` helper class
- [ ] Configure official Trino Docker image (trinodb/trino:latest or specific version)
- [ ] Set up volume mounts:
  - Connector plugin JAR
  - Catalog configuration
  - Test MCAP files
- [ ] Configure JDBC port exposure
- [ ] Add methods: `getJdbcUrl()`, `getConnection()`
- [ ] Add proper container lifecycle management

**Estimated complexity:** Medium
**Files created:** `src/test/java/io/trino/plugin/mcap/TrinoTestContainer.java`

### Task 4: Create Integration Test Base Class
- [ ] Create `TestMcapIntegration.java` with JUnit 5 annotations
- [ ] Set up `@Container` with Trino container
- [ ] Implement `@BeforeAll` for container startup
- [ ] Implement `@AfterAll` for cleanup
- [ ] Create helper methods:
  - `executeQuery(String sql)` returns ResultSet
  - `queryToList(String sql)` returns List<Map<String, Object>>
  - `assertRowCount(ResultSet, int expected)`
- [ ] Add JDBC connection management

**Estimated complexity:** Medium
**Files created:** `src/test/java/io/trino/plugin/mcap/TestMcapIntegration.java`

## Phase 3: Test Implementation

### Task 5: Implement Basic Query Tests
- [ ] Test: `testBasicMetadataQuery()`
  - Query minimal.mcap
  - Assert 1 row returned
  - Validate file_path, file_size_bytes, message_count
- [ ] Test: `testMetadataOnlyFile()`
  - Query metadata-only.mcap
  - Validate metadata field structure
- [ ] Test: `testSingleChannelFile()`
  - Query single-channel.mcap
  - Validate channels array has 1 element

**Estimated complexity:** Medium
**Files modified:** `src/test/java/io/trino/plugin/mcap/TestMcapIntegration.java`

### Task 6: Implement Complex Type Tests
- [ ] Test: `testChannelsArrayStructure()`
  - Query multi-channel.mcap
  - Validate channels is ARRAY type
  - Assert correct number of channels
- [ ] Test: `testChannelUnnest()`
  - Query with `CROSS JOIN UNNEST(channels) AS c`
  - Validate each channel row structure
  - Assert channel_id, topic, schema_name present
- [ ] Test: `testNestedMetadataMap()`
  - Query metadata column
  - Validate MAP<VARCHAR, MAP<VARCHAR, VARCHAR>> structure
  - Test unnesting nested maps

**Estimated complexity:** Complex
**Files modified:** `src/test/java/io/trino/plugin/mcap/TestMcapIntegration.java`

### Task 7: Implement Error Handling Tests
- [ ] Test: `testFileNotFound()`
  - Query non-existent file
  - Assert query fails with appropriate error
- [ ] Test: `testInvalidMcapFile()`
  - Query invalid-magic.mcap
  - Assert parse error is thrown
- [ ] Test: `testContainerStability()`
  - Verify container doesn't crash on errors
  - Run multiple error queries in sequence

**Estimated complexity:** Simple
**Files modified:** `src/test/java/io/trino/plugin/mcap/TestMcapIntegration.java`

### Task 8: Implement Advanced Query Tests
- [ ] Test: `testProjection()`
  - Query with specific columns only
  - Validate projection works correctly
- [ ] Test: `testMultipleFilesUnion()`
  - Query multiple MCAP files with UNION ALL
  - Validate combined results
- [ ] Test: `testWhereClause()`
  - Query with WHERE filter on message_count
  - Validate filtering works

**Estimated complexity:** Medium
**Files modified:** `src/test/java/io/trino/plugin/mcap/TestMcapIntegration.java`

## Phase 4: Examples Directory

### Task 9: Create Examples Structure
- [ ] Create `examples/` directory
- [ ] Create `examples/data/` subdirectory
- [ ] Create `examples/queries/` subdirectory
- [ ] Copy a representative MCAP file to `examples/data/sample.mcap`
- [ ] Add .gitignore if needed for large files

**Estimated complexity:** Simple
**Files created:** Directory structure

### Task 10: Create SQL Query Examples
- [ ] Create `examples/queries/01-basic-metadata.sql`
  - Simple SELECT * query
  - Add explanatory comments
- [ ] Create `examples/queries/02-channel-analysis.sql`
  - UNNEST channels query
  - Show channel details extraction
- [ ] Create `examples/queries/03-metadata-extraction.sql`
  - UNNEST metadata query
  - Show nested map handling
- [ ] Create `examples/queries/04-time-range-analysis.sql`
  - Time-based queries
  - UNION ALL multiple files
- [ ] Add inline comments explaining each query

**Estimated complexity:** Simple
**Files created:** `examples/queries/*.sql`

### Task 11: Create Examples Documentation
- [ ] Create `examples/README.md`
  - Explain purpose of examples
  - List prerequisites (Trino installation or Docker)
  - Show how to configure mcap catalog
  - Explain each query file
  - Show expected results
- [ ] Create `examples/data/expected-results.md`
  - Document expected output for each query
  - Include sample result tables
- [ ] Link to main project README

**Estimated complexity:** Medium
**Files created:** `examples/README.md`, `examples/data/expected-results.md`

## Phase 5: Validation and Documentation

### Task 12: Verify Test Execution
- [ ] Run `mvn test` and verify all integration tests pass
- [ ] Measure total test execution time (should be < 60 seconds)
- [ ] Check Docker logs for any errors
- [ ] Verify container cleanup after tests
- [ ] Run tests multiple times to check for flakiness

**Estimated complexity:** Simple
**Testing task**

### Task 13: Update Project Documentation
- [ ] Update main README.md with:
  - Integration tests section
  - Docker requirement
  - How to run integration tests
  - Link to examples/
- [ ] Update ARCHITECTURE.md if needed:
  - Add testing section
  - Document TestContainers setup
- [ ] Verify all documentation is accurate

**Estimated complexity:** Simple
**Files modified:** `README.md`, potentially `ARCHITECTURE.md`

## Summary

**Total Tasks:** 13
**Phases:** 5
- Phase 1 (Setup): 2 tasks
- Phase 2 (Infrastructure): 2 tasks
- Phase 3 (Tests): 4 tasks
- Phase 4 (Examples): 3 tasks
- Phase 5 (Validation): 2 tasks

**Key Dependencies:**
- Docker must be installed and running
- TestContainers will pull Trino image automatically
- Existing test MCAP files will be reused

**Success Metrics:**
- All tests pass consistently
- Test execution under 60 seconds
- Examples are clear and working
- Documentation is comprehensive
