# Proposal: Fix ConnectorSplitManager for Table Functions

## Change ID
`fix-connector-split-manager`

## Type
Bug Fix

## Status
Proposed

## Problem Statement

Integration tests are failing because queries against the `mcap_metadata` table function throw `UnsupportedOperationException` in `ConnectorSplitManager.getSplits()`. The split manager is being called by Trino's table function execution framework, but our implementation doesn't correctly handle table function splits according to Trino 479's architecture.

**Current Error:**
```
java.lang.UnsupportedOperationException
  at io.trino.spi.connector.ConnectorSplitManager.getSplits(ConnectorSplitManager.java:35)
  at io.trino.split.SplitManager.getSplits(SplitManager.java:123)
  at io.trino.sql.planner.SplitSourceFactory$Visitor.visitTableFunctionProcessor(SplitSourceFactory.java:326)
```

## Impact

**Current State:**
- ✅ TestContainers integration working
- ✅ Plugin loads successfully  
- ✅ Trino starts and accepts connections
- ❌ ALL queries fail with UnsupportedOperationException
- ❌ Cannot test or use MCAP connector functionality

**Affected Users:**
- Developers: Cannot test connector functionality
- End Users: Cannot query MCAP files

**Urgency:** High - Blocks all connector functionality

## Proposed Solution

Fix the split manager to properly handle Trino 479's table function architecture. The key insight is that for table functions, splits should NOT be managed by `ConnectorSplitManager.getSplits()` - instead, they're handled through the table function's own split processor.

**Changes:**
1. Update `McapSplitManager.getSplits()` to throw clear error (we don't support regular tables)
2. Verify table function infrastructure is correctly implemented
3. Ensure `getTableFunctionSplitProcessor()` properly wires split processing

## Alternatives Considered

1. **Implement regular table support** - Rejected: Table functions are the right pattern for file connectors
2. **Support both tables and functions** - Rejected: Unnecessary complexity

## Dependencies

**Blocking:**
- None

**Blocked By:**
- TestContainers integration (✅ Complete)

## Estimated Effort

**Time Estimate:** 2-4 hours
- Investigation: 1 hour (understand Trino 479 table function architecture)
- Implementation: 1 hour (update split manager, verify table function impl)
- Testing: 1 hour (run integration tests, manual verification)
- Documentation: 30 minutes (update comments, verify docs)

**Complexity:** Medium
- Requires understanding Trino's table function SPI
- Need to verify multiple components work together correctly
- Testing requires running full integration suite

## Success Criteria

1. ✅ All integration tests pass
2. ✅ Queries execute successfully and return MCAP metadata
3. ✅ Clear error messages for unsupported operations
4. ✅ No performance degradation

## Risks

**Low Risk:**
- Well-defined problem with clear solution
- TestContainers infrastructure already working
- Changes isolated to split management logic

**Mitigation:**
- Thorough testing with integration test suite
- Manual verification with multiple MCAP files
- Code review before merge

## Testing Plan

### Unit Tests
- Verify `McapSplitManager.getSplits()` throws appropriate error
- Test split processor creation logic

### Integration Tests  
- Run all existing `TestMcapIntegration` tests
- All 12+ test scenarios should pass

### Manual Testing
```sql
SELECT * FROM TABLE(system.mcap_metadata(PATH => '/test/mcap/minimal.mcap'));
SELECT * FROM TABLE(system.mcap_metadata(PATH => '/test/mcap/multi-channel.mcap'));
```

## Migration Plan

**No migration needed** - This is a bug fix that makes the connector functional for the first time.

## Documentation Updates

- Update inline comments in `McapConnector.java` to explain split manager role
- Verify architecture documentation reflects table function approach

## Approval

**Requires Approval From:**
- Code review (self-review acceptable for personal project)

**Decision:** Pending

## Timeline

**Proposed Start:** Immediately after approval
**Estimated Completion:** Same day

## Related Work

- ✅ Completed: TestContainers integration
- ✅ Completed: Table function implementation  
- 🔄 In Progress: This fix
- 📋 Next: Complete integration test suite
