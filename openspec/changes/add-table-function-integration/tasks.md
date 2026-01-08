# Tasks: Add Table Function Integration

## Implementation Tasks

### 1. Research Trino 479 Table Function API
- [ ] Read Trino 479 table function documentation
- [ ] Study `AbstractConnectorTableFunction` in Trino source
- [ ] Review example implementations (ExampleHttpConnector, query pass-through functions)
- [ ] Understand `TableFunctionSplitProcessor` vs `TableFunctionDataProcessor`
- [ ] Document API requirements and method signatures

### 2. Implement Table Function Core
- [ ] Create `McapMetadataFunction` class extending `AbstractConnectorTableFunction`
  - [ ] Define constructor with schema name "system"
  - [ ] Define function name "mcap_metadata"
  - [ ] Define argument specification (PATH as VARCHAR)
  - [ ] Specify return type as GENERIC_TABLE
- [ ] Implement `analyze()` method
  - [ ] Extract path argument from arguments map
  - [ ] Build output Descriptor with column definitions
  - [ ] Create and return `TableFunctionAnalysis`
- [ ] Create `McapMetadataFunctionHandle` class
  - [ ] Implement as `ConnectorTableFunctionHandle`
  - [ ] Store file path
  - [ ] Add JSON serialization annotations

### 3. Implement Table Function Processor
- [ ] Create `McapMetadataFunctionProcessor` implementing `TableFunctionSplitProcessor`
- [ ] Implement `process()` method
  - [ ] Retrieve file path from handle
  - [ ] Open file using `FileAccessor`
  - [ ] Create `McapReader` and read metadata
  - [ ] Convert `McapMetadata` to Trino `Page`
  - [ ] Return `TableFunctionProcessorState`
- [ ] Handle processor lifecycle (finished state)

### 4. Type Mapping Implementation
- [ ] Create type definitions for output schema
  - [ ] Simple types: VARCHAR, BIGINT
  - [ ] Channel ROW type with 5 fields
  - [ ] Channels ARRAY type
  - [ ] Nested MAP type for metadata
- [ ] Implement data conversion methods
  - [ ] Convert String to Slice (VARCHAR)
  - [ ] Convert long to BIGINT
  - [ ] Convert List<Channel> to ARRAY(ROW(...))
  - [ ] Convert Map<String, Map<String, String>> to nested MAP

### 5. Page Building Implementation
- [ ] Create `PageBuilder` with correct output types
- [ ] Implement column builders
  - [ ] Build VARCHAR columns (file_path)
  - [ ] Build BIGINT columns (sizes, counts, timestamps)
  - [ ] Build ARRAY column (channels)
    - [ ] Build ROW elements for each channel
    - [ ] Set all 5 fields per channel
  - [ ] Build nested MAP column (metadata)
- [ ] Handle null values correctly
- [ ] Declare position and build final Page

### 6. Connector Integration
- [ ] Update `McapConnector.getTableFunctions()`
  - [ ] Return set containing `McapMetadataFunction`
  - [ ] Pass `FileAccessor` to function constructor
- [ ] Ensure proper dependency injection
- [ ] Verify connector lifecycle

### 7. Integration Tests Setup
- [ ] Create `TestMcapTableFunction` class
- [ ] Implement `createQueryRunner()` method
  - [ ] Create `DistributedQueryRunner` with 3 nodes
  - [ ] Install `McapPlugin`
  - [ ] Create MCAP catalog
  - [ ] Return configured runner
- [ ] Set up test lifecycle (@BeforeAll, @AfterAll)

### 8. Integration Tests - Basic Queries
- [ ] Test function registration
  - [ ] Verify function appears in SHOW FUNCTIONS
- [ ] Test minimal.mcap query
  - [ ] Verify query executes
  - [ ] Validate file_path column
  - [ ] Validate file_size_bytes
  - [ ] Verify empty channels array
- [ ] Test metadata-only.mcap query
  - [ ] Verify metadata map structure
  - [ ] Validate nested map access
- [ ] Test metadata-multiple.mcap query
  - [ ] Verify multiple metadata entries

### 9. Integration Tests - Channels
- [ ] Test single-channel.mcap query
  - [ ] Verify channels array has 1 element
  - [ ] Validate channel fields (id, topic, encoding, schema_id, schema_name)
  - [ ] Verify message count and timestamps
- [ ] Test multi-channel.mcap query
  - [ ] Verify channels array has 3 elements
  - [ ] Validate all channel data
- [ ] Test UNNEST operation
  - [ ] Query with CROSS JOIN UNNEST
  - [ ] Verify one row per channel
  - [ ] Validate unnested column access

### 10. Integration Tests - Advanced SQL
- [ ] Test column selection
  - [ ] SELECT specific columns
  - [ ] Verify correct values returned
- [ ] Test WHERE clauses
  - [ ] Filter by message_count
  - [ ] Filter by file_size_bytes
- [ ] Test map access
  - [ ] Access nested metadata maps
  - [ ] Handle missing keys (NULL)
- [ ] Test array operations
  - [ ] CARDINALITY on channels
  - [ ] Array subscript access

### 11. Integration Tests - Error Handling
- [ ] Test file not found
  - [ ] Call function with non-existent path
  - [ ] Verify error message
- [ ] Test invalid MCAP file
  - [ ] Query invalid-magic.mcap
  - [ ] Verify appropriate error
- [ ] Test invalid path formats
  - [ ] Test with NULL path
  - [ ] Test with empty string

### 12. Documentation and Cleanup
- [ ] Update README.md with SQL examples
- [ ] Add JavaDoc to table function classes
- [ ] Document type mapping decisions
- [ ] Add troubleshooting section
- [ ] Update IMPLEMENTATION_SUMMARY.md

### 13. Validation
- [ ] Run all unit tests (should still pass)
- [ ] Run all integration tests
- [ ] Verify no compilation warnings
- [ ] Run `openspec validate add-table-function-integration --strict`
- [ ] Build final package

## Verification Steps

After implementation:
1. Compile: `mvn clean compile` (no errors)
2. Unit tests: `mvn test -Dtest=TestMcapReader,TestLocalFileAccessor` (pass)
3. Integration tests: `mvn test -Dtest=TestMcapTableFunction` (pass)
4. Full build: `mvn clean package` (success)
5. Manual verification queries (in test)

## Dependencies Between Tasks

**Sequential:**
- Task 1 → Task 2 (need API understanding)
- Task 2 → Task 3 (function before processor)
- Task 4 → Task 5 (types before page building)
- Tasks 2, 3, 4, 5 → Task 6 (integration)
- Task 6 → Task 7 (connector before tests)

**Parallelizable:**
- Tasks 4 and 5 can be done together
- Tasks 8, 9, 10, 11 (test scenarios) can be written in any order after Task 7

## Estimated Complexity

**Small tasks:** 1, 6, 12, 13
**Medium tasks:** 2, 3, 4, 7, 8
**Large tasks:** 5, 9, 10, 11 (page building and comprehensive testing)

**Total estimated effort:** 1-2 days focused work

**Lines of code estimate:** 300-400 new LOC + 200-300 test LOC
