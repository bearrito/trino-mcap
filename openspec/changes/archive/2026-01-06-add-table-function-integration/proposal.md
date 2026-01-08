# Proposal: Add Table Function Integration

## Why

The MCAP metadata reader foundation is complete (parser, data model, file access), but users cannot yet query MCAP files from Trino SQL. The missing piece is the table function that exposes the `mcap_metadata(path)` SQL function.

Without this integration:
- Users cannot run `SELECT * FROM mcap_metadata('file.mcap')` queries
- The implemented parser and data model remain unused from SQL
- The original feature goal (SQL-based MCAP metadata inspection) is incomplete

This change completes the original feature by implementing the Trino table function integration, allowing users to query MCAP metadata using standard SQL.

## What Changes

Add the table function implementation that integrates the existing MCAP parser with Trino's SQL query interface.

**Key Components:**
1. `McapMetadataFunction` - Table function that accepts file path parameter
2. `McapMetadataFunctionHandle` - Handle for function execution context
3. `TableFunctionSplitProcessor` - Processes file and returns data as Trino pages
4. Type mapping layer - Converts Java objects to Trino SQL types
5. Integration tests using `DistributedQueryRunner`

**SQL Interface:**
```sql
SELECT * FROM mcap_metadata('/path/to/file.mcap');
SELECT * FROM mcap_metadata('file:///absolute/path/file.mcap');
```

**Result Schema:**
- `file_path` (VARCHAR)
- `file_size_bytes` (BIGINT)
- `message_count` (BIGINT)
- `start_time_ns` (BIGINT)
- `end_time_ns` (BIGINT)
- `channels` (ARRAY(ROW(...)))
- `metadata` (MAP(VARCHAR, MAP(VARCHAR, VARCHAR)))

## Scope

**In Scope:**
- Table function implementation (`AbstractConnectorTableFunction`)
- Function handle and processor
- Type mapping (Java → Trino types)
- Page building from `McapMetadata`
- Registration in connector
- Integration tests with `DistributedQueryRunner`
- End-to-end SQL query validation

**Out of Scope:**
- S3/MinIO support (existing code already handles local files)
- Pattern matching for multiple files
- Predicate pushdown optimizations
- Real Trino cluster deployment (using test framework)
- Performance optimization (initial working version)

## Risks & Considerations

1. **Trino API Version Compatibility**: Trino 479 API may have subtle differences from docs. Mitigation: Reference existing connector implementations.

2. **Complex Type Mapping**: Nested types (ARRAY of ROW, nested MAPs) can be tricky. Mitigation: Start simple, test incrementally.

3. **Test Framework Reliability**: `DistributedQueryRunner` should work but may have quirks. Mitigation: Follow patterns from official Trino connector tests.

4. **Page Building**: Converting data to Trino Pages requires careful buffer management. Mitigation: Use Trino's builders, follow examples from similar connectors.

## Dependencies

- Existing MCAP parser (`McapReader`) ✅
- Existing data model (`McapMetadata`, `Channel`) ✅  
- Existing connector structure (`McapConnector`, `McapPlugin`) ✅
- Trino testing infrastructure (`trino-testing` dependency) ✅

## Success Criteria

The change is successful when:
1. `SELECT * FROM mcap_metadata('test.mcap')` executes without errors
2. All columns return correct data types and values
3. Channels are properly represented as ARRAY(ROW(...))
4. Metadata maps are correctly nested
5. Integration tests pass with `DistributedQueryRunner`
6. Error handling works (file not found, invalid MCAP)
7. All existing unit tests still pass

## Testing Strategy

**Use Trino's Test Framework (Option B):**
- `DistributedQueryRunner` - 3-node in-process cluster
- `QueryAssertions` - SQL query validation
- No separate Trino installation required
- Same approach used by official connectors

**Test Coverage:**
- Table function registration and discovery
- SQL queries against all 6 test MCAP files
- Column type validation
- Nested structure extraction (channels, metadata)
- Error scenarios (missing files, invalid files)
- UNNEST operations on channels array
- Map access operations on metadata
