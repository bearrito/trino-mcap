# Tasks: Fix ConnectorSplitManager for Table Functions

## Phase 1: Investigation and Analysis

### Task 1: Research Trino 479 Table Function Architecture
- [ ] Read Trino documentation on table functions
- [ ] Examine Trino SPI for `ConnectorTableFunction` interface
- [ ] Understand split processor vs split manager responsibilities
- [ ] Review how other file-based connectors handle table functions
- [ ] Document findings in implementation notes

**Estimated complexity:** Medium (1 hour)
**Files referenced:** Trino documentation, source code

### Task 2: Analyze Current Implementation
- [ ] Review `McapConnector.java` table function setup
- [ ] Examine `McapMetadataFunction.java` implementation
- [ ] Check `McapMetadataFunctionProcessor.java` split processing
- [ ] Verify `McapMetadataFunctionSplitSource.java` is correct
- [ ] Document what's working vs what's broken

**Estimated complexity:** Simple (30 minutes)
**Files reviewed:** 
- `src/main/java/io/trino/plugin/mcap/McapConnector.java`
- `src/main/java/io/trino/plugin/mcap/McapMetadataFunction.java`
- `src/main/java/io/trino/plugin/mcap/McapMetadataFunctionProcessor.java`
- `src/main/java/io/trino/plugin/mcap/McapMetadataFunctionSplitSource.java`

## Phase 2: Implementation

### Task 3: Update McapSplitManager
- [ ] Modify `McapSplitManager.getSplits()` implementation
- [ ] Remove table function handle logic (currently checking instanceof)
- [ ] Throw `UnsupportedOperationException` with clear message
- [ ] Message should say: "MCAP connector only supports table functions, not regular tables"
- [ ] Add comment explaining split manager role

**Estimated complexity:** Simple (15 minutes)
**Files modified:** `src/main/java/io/trino/plugin/mcap/McapConnector.java`

### Task 4: Verify Table Function Implementation
- [ ] Check `McapMetadataFunction.getName()` returns "mcap_metadata"
- [ ] Verify `getSchema()` returns correct output columns
- [ ] Check `getArguments()` defines PATH parameter correctly
- [ ] Ensure `getProcessorProvider()` is implemented
- [ ] Verify return types match Trino expectations

**Estimated complexity:** Simple (15 minutes)
**Files reviewed:** `src/main/java/io/trino/plugin/mcap/McapMetadataFunction.java`

### Task 5: Verify Split Processor Wiring
- [ ] Check `McapConnector.getTableFunctionSplitProcessor()` exists
- [ ] Verify it takes correct parameters (session, functionHandle, split, outputTypes)
- [ ] Ensure it returns `McapMetadataFunctionProcessor` instance
- [ ] Check processor is initialized with correct parameters
- [ ] Verify file accessor is passed correctly

**Estimated complexity:** Simple (15 minutes)
**Files reviewed:** `src/main/java/io/trino/plugin/mcap/McapConnector.java`

### Task 6: Review Split Source Implementation
- [ ] Check `McapMetadataFunctionSplitSource.getNextBatch()` implementation
- [ ] Verify it returns single split with file path
- [ ] Ensure `isFinished()` correctly tracks completion
- [ ] Check split is properly constructed
- [ ] Verify no memory leaks or resource issues

**Estimated complexity:** Simple (15 minutes)
**Files reviewed:** `src/main/java/io/trino/plugin/mcap/McapMetadataFunctionSplitSource.java`

### Task 7: Review Split Processor Implementation  
- [ ] Check `McapMetadataFunctionProcessor.process()` method
- [ ] Verify it reads MCAP file correctly
- [ ] Ensure it returns rows matching output schema
- [ ] Check error handling for file not found
- [ ] Verify proper resource cleanup

**Estimated complexity:** Medium (30 minutes)
**Files reviewed:** `src/main/java/io/trino/plugin/mcap/McapMetadataFunctionProcessor.java`

## Phase 3: Testing

### Task 8: Unit Testing
- [ ] Add test for `McapSplitManager.getSplits()` throwing exception
- [ ] Test exception message is clear
- [ ] Verify exception type is correct
- [ ] Mock test for split processor creation
- [ ] Run unit tests: `mvn test -Dtest=TestMcapSplitManager` (if exists)

**Estimated complexity:** Simple (15 minutes)
**Files modified:** Test files (if needed)

### Task 9: Integration Testing - Basic Queries
- [ ] Run `mvn test -Dtest=TestMcapIntegration#testBasicMetadataQuery`
- [ ] Verify query succeeds and returns 1 row
- [ ] Check file_path, file_size_bytes, message_count values
- [ ] Test with minimal.mcap file
- [ ] Document results

**Estimated complexity:** Simple (15 minutes)
**Testing task**

### Task 10: Integration Testing - Complex Types
- [ ] Run `mvn test -Dtest=TestMcapIntegration#testChannelUnnest`
- [ ] Verify UNNEST(channels) works correctly
- [ ] Run `mvn test -Dtest=TestMcapIntegration#testMetadataUnnest`
- [ ] Verify nested map handling works
- [ ] Check array and row types are correct

**Estimated complexity:** Simple (15 minutes)
**Testing task**

### Task 11: Integration Testing - Full Suite
- [ ] Run `mvn test -Dtest=TestMcapIntegration`
- [ ] Verify all 12+ tests pass
- [ ] Check no flaky tests
- [ ] Verify test execution time < 60 seconds
- [ ] Review any warnings or errors

**Estimated complexity:** Simple (30 minutes)
**Testing task**

### Task 12: Manual Testing
- [ ] Start test container manually
- [ ] Connect with JDBC client or `trino-cli`
- [ ] Run basic metadata query
- [ ] Run channel unnesting query
- [ ] Run metadata extraction query
- [ ] Test with multiple MCAP files
- [ ] Verify error messages for invalid files

**Estimated complexity:** Medium (30 minutes)
**Testing task**

## Phase 4: Documentation and Cleanup

### Task 13: Update Code Comments
- [ ] Add/update comments in `McapSplitManager` explaining its limited role
- [ ] Document table function architecture in `McapConnector`
- [ ] Add comments explaining split processor flow
- [ ] Update any outdated comments
- [ ] Ensure code is self-documenting

**Estimated complexity:** Simple (15 minutes)
**Files modified:** Multiple Java files with comment updates

### Task 14: Verify Documentation
- [ ] Check `ARCHITECTURE.md` accurately describes table function approach
- [ ] Verify `README.md` has correct query examples
- [ ] Ensure integration test documentation is up to date
- [ ] Update any diagrams if needed
- [ ] Check that error messages are documented

**Estimated complexity:** Simple (15 minutes)
**Files reviewed:** `ARCHITECTURE.md`, `README.md`

### Task 15: Code Review and Commit
- [ ] Self-review all changes
- [ ] Check code style and formatting
- [ ] Verify no debug code left in
- [ ] Run `mvn clean package` successfully
- [ ] Commit with clear message referencing this spec
- [ ] Push to repository

**Estimated complexity:** Simple (15 minutes)
**Completion task**

## Summary

**Total Tasks:** 15
**Phases:** 4
- Phase 1 (Investigation): 2 tasks (~1.5 hours)
- Phase 2 (Implementation): 5 tasks (~1.5 hours)
- Phase 3 (Testing): 5 tasks (~2 hours)
- Phase 4 (Documentation): 3 tasks (~45 minutes)

**Total Estimated Time:** 5-6 hours

**Key Dependencies:**
- TestContainers integration must be working (✅ Complete)
- Docker must be running for integration tests
- MCAP test files must exist in src/test/resources/mcap/

**Success Metrics:**
- All integration tests pass
- Queries execute successfully
- Clear error messages
- No performance issues

**Risk Level:** Low
- Changes isolated to split management
- Clear understanding of problem and solution
- Comprehensive test coverage exists
