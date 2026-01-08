# Spec: Fix ConnectorSplitManager for Table Functions

## Overview

Fix the `ConnectorSplitManager` implementation to properly handle table function splits in Trino 479. Currently, queries fail with `UnsupportedOperationException` because the split manager's `getSplits` method is not correctly integrated with Trino's table function infrastructure.

## Problem Statement

When executing queries against the `mcap_metadata` table function, Trino calls `ConnectorSplitManager.getSplits()` which invokes the default implementation that throws `UnsupportedOperationException`. The error trace shows:

```
java.lang.UnsupportedOperationException
  at io.trino.spi.connector.ConnectorSplitManager.getSplits(ConnectorSplitManager.java:35)
  at io.trino.split.SplitManager.getSplits(SplitManager.java:123)
  at io.trino.sql.planner.SplitSourceFactory$Visitor.visitTableFunctionProcessor(SplitSourceFactory.java:326)
```

**Current State:**
- ✅ Plugin loads successfully
- ✅ Table function is registered
- ✅ Container and Trino start correctly
- ❌ Queries fail when Trino tries to get splits for table function execution

## Technical Analysis

### Root Cause

Trino 479 uses a different split management approach for table functions compared to regular tables. The `ConnectorSplitManager.getSplits()` method receives a `ConnectorTableHandle`, but for table functions, it should delegate to the connector's `getTableFunctionSplitProcessor()` method instead.

The issue is in `McapConnector.java`:
1. `McapSplitManager.getSplits()` tries to handle table function handles directly
2. But Trino's table function framework expects splits to be handled through `Connector.getTableFunctionSplitProcessor()`
3. The split manager should not be involved in table function execution

### Architecture in Trino 479

For table functions in Trino 479:
- **Split generation**: Handled by the table function itself via `ConnectorTableFunction.getSplitProcessor()`
- **Split processing**: Handled by `TableFunctionSplitProcessor` returned from connector
- **ConnectorSplitManager**: Only handles regular table splits, NOT table function splits

## Proposed Solution

### Approach

Remove table function handling from `McapSplitManager` and ensure the connector properly implements the table function split processor pattern.

**Key Changes:**

1. **McapSplitManager**: Remove table function handling logic, keep only for regular tables (if we add them later)
2. **McapMetadataFunction**: Ensure it returns proper `TableFunctionProcessorProvider`
3. **McapConnector**: Verify `getTableFunctionSplitProcessor()` is correctly implemented
4. **Split Source**: Ensure splits are created by the table function, not the split manager

### Implementation Steps

1. Update `McapSplitManager.getSplits()` to throw informative error since we only support table functions
2. Verify `McapMetadataFunction` properly implements the table function SPI
3. Ensure `McapConnector.getTableFunctionSplitProcessor()` is correctly wired
4. Add proper split processor implementation that reads MCAP files

## Detailed Design

### McapSplitManager Changes

```java
private static class McapSplitManager implements ConnectorSplitManager
{
    @Override
    public ConnectorSplitSource getSplits(
            ConnectorTransactionHandle transaction,
            ConnectorSession session,
            ConnectorTableHandle table,
            DynamicFilter dynamicFilter,
            Constraint constraint)
    {
        // This connector only supports table functions, not regular tables
        throw new UnsupportedOperationException(
            "MCAP connector does not support regular tables. " +
            "Use the mcap_metadata() table function instead.");
    }
}
```

### McapMetadataFunction Verification

Ensure the table function properly implements:
- `getName()` - returns "mcap_metadata"
- `getSchema()` - returns proper output schema
- `getArguments()` - returns PATH argument descriptor
- `getProcessorProvider()` - returns processor provider

### Table Function Split Processor

The split processor should:
1. Take the file path from function arguments
2. Create a single split (since MCAP metadata reading is fast)
3. Read MCAP file and extract metadata
4. Return rows matching the output schema

## Files to Modify

### Primary Changes

**`src/main/java/io/trino/plugin/mcap/McapConnector.java`**
- Update `McapSplitManager.getSplits()` to throw clear error
- Verify `getTableFunctionSplitProcessor()` implementation
- Ensure proper wiring of table function infrastructure

**`src/main/java/io/trino/plugin/mcap/McapMetadataFunction.java`**
- Verify table function SPI implementation
- Ensure processor provider is correctly implemented
- Check that argument handling is correct

**`src/main/java/io/trino/plugin/mcap/McapMetadataFunctionProcessor.java`**
- Verify split processor implementation
- Ensure it properly reads MCAP files
- Check error handling

### Testing Changes

**`src/test/java/io/trino/plugin/mcap/TestMcapIntegration.java`**
- All existing tests should pass after fix
- Tests should execute queries successfully
- No new tests needed for this fix

## Success Criteria

### Functional Requirements

1. ✅ Query `SELECT * FROM TABLE(system.mcap_metadata(PATH => '/test/mcap/minimal.mcap'))` succeeds
2. ✅ All integration tests pass
3. ✅ Queries return correct MCAP metadata
4. ✅ Error messages are clear for unsupported operations

### Non-Functional Requirements

1. ✅ No performance degradation
2. ✅ Clean error messages when split manager is called incorrectly
3. ✅ Follows Trino 479 table function patterns

## Testing Strategy

### Unit Tests

- Test that `McapSplitManager.getSplits()` throws appropriate exception
- Mock tests for split processor creation

### Integration Tests

- Run all existing `TestMcapIntegration` tests
- Verify queries complete successfully
- Check that MCAP metadata is correctly extracted

### Manual Testing

```sql
-- Test basic metadata query
SELECT * FROM TABLE(system.mcap_metadata(PATH => '/test/mcap/minimal.mcap'));

-- Test with channel unnesting
SELECT file_path, c.channel_id, c.topic 
FROM TABLE(system.mcap_metadata(PATH => '/test/mcap/multi-channel.mcap'))
CROSS JOIN UNNEST(channels) AS c;

-- Test with metadata extraction
SELECT file_path, m.key, m.value
FROM TABLE(system.mcap_metadata(PATH => '/test/mcap/metadata-only.mcap'))
CROSS JOIN UNNEST(metadata) AS m;
```

## Migration Notes

### Breaking Changes

None - this is a bug fix, not a feature change.

### Compatibility

- Works with Trino 479
- No changes to query syntax
- No changes to output schema

## Alternative Approaches Considered

### Alternative 1: Implement Regular Table Support

**Description:** Make MCAP connector support regular tables instead of table functions.

**Pros:**
- More familiar SQL syntax (no TABLE() wrapper)
- Standard connector pattern

**Cons:**
- Requires catalog/schema structure
- Less flexible than table functions for file paths
- More complex implementation
- Not aligned with file-based connector patterns

**Decision:** Rejected - Table functions are the right pattern for file-based connectors

### Alternative 2: Dual Support (Tables + Functions)

**Description:** Support both regular tables and table functions.

**Pros:**
- Maximum flexibility
- Different use cases covered

**Cons:**
- More complex codebase
- Unclear which to use when
- Maintenance burden

**Decision:** Rejected - Keep it simple, table functions only

## References

- [Trino Table Functions Documentation](https://trino.io/docs/current/functions/table.html)
- [Trino Connector SPI](https://trino.io/docs/current/develop/spi-overview.html)
- Trino source: `ConnectorSplitManager.java`
- Trino source: `ConnectorTableFunction.java`

## Implementation Checklist

- [ ] Update `McapSplitManager.getSplits()` to throw clear error
- [ ] Verify `McapMetadataFunction` table function implementation
- [ ] Verify `McapConnector.getTableFunctionSplitProcessor()` wiring
- [ ] Check `McapMetadataFunctionProcessor` implementation
- [ ] Run all integration tests
- [ ] Manual testing with various MCAP files
- [ ] Update documentation if needed
- [ ] Code review
- [ ] Commit changes
