# Spec: MCAP Table Function

## Overview

This spec defines the table function that exposes MCAP metadata querying capability through Trino SQL.

## ADDED Requirements

### Requirement: Table Function SQL Interface

The system SHALL provide a table function `mcap_metadata` accessible via SQL.

#### Scenario: Function is callable from SQL

WHEN a user executes `SELECT * FROM mcap_metadata('/path/to/file.mcap')`
THEN the function SHALL execute successfully
AND SHALL return a result set with metadata from the specified file

#### Scenario: Function accepts file path parameter

WHEN the function is called with a VARCHAR path argument
THEN the system SHALL accept absolute paths
AND SHALL accept `file://` protocol paths
AND SHALL reject invalid path formats with clear error messages

---

### Requirement: Result Set Schema

The table function SHALL return a consistent schema with defined columns and types.

#### Scenario: All required columns are present

WHEN querying any MCAP file
THEN the result SHALL include column `file_path` of type VARCHAR
AND SHALL include column `file_size_bytes` of type BIGINT
AND SHALL include column `message_count` of type BIGINT
AND SHALL include column `start_time_ns` of type BIGINT
AND SHALL include column `end_time_ns` of type BIGINT
AND SHALL include column `channels` of type ARRAY(ROW(...))
AND SHALL include column `metadata` of type MAP(VARCHAR, MAP(VARCHAR, VARCHAR))

#### Scenario: Channel array structure is correct

WHEN accessing the `channels` column
THEN each array element SHALL be a ROW type
AND each ROW SHALL contain field `channel_id` of type BIGINT
AND each ROW SHALL contain field `topic` of type VARCHAR
AND each ROW SHALL contain field `message_encoding` of type VARCHAR
AND each ROW SHALL contain field `schema_id` of type BIGINT
AND each ROW SHALL contain field `schema_name` of type VARCHAR

---

### Requirement: Data Accuracy

The function SHALL return accurate data from MCAP files.

#### Scenario: File metadata is correct

WHEN querying a valid MCAP file
THEN `file_path` SHALL match the input path
AND `file_size_bytes` SHALL match actual file size
AND `message_count` SHALL match the count from Statistics record
AND `start_time_ns` SHALL match earliest message timestamp
AND `end_time_ns` SHALL match latest message timestamp

#### Scenario: Channels are accurately represented

WHEN an MCAP file contains N channels
THEN the `channels` array SHALL contain exactly N elements
AND each channel SHALL have correct `channel_id` from MCAP
AND each channel SHALL have correct `topic` name
AND each channel SHALL have correct `schema_name` from linked schema

#### Scenario: Metadata maps are correctly nested

WHEN an MCAP file contains metadata records
THEN the `metadata` column SHALL be a map where keys are metadata names
AND each value SHALL be a map of string key-value pairs
AND all metadata from the file SHALL be present

---

### Requirement: SQL Operations Support

The function SHALL support standard SQL operations on returned data.

#### Scenario: UNNEST works on channels

WHEN a user executes:
```sql
SELECT c.topic, c.schema_name 
FROM mcap_metadata('file.mcap')
CROSS JOIN UNNEST(channels) AS t(c)
```
THEN the query SHALL return one row per channel
AND each row SHALL have correct topic and schema_name values

#### Scenario: Map access works on metadata

WHEN a user executes:
```sql
SELECT metadata['robot_info']['robot_id']
FROM mcap_metadata('file.mcap')
```
THEN the query SHALL return the correct nested value
AND SHALL return NULL if key does not exist

---

### Requirement: Integration with Connector

The table function SHALL be properly registered and discoverable.

#### Scenario: Function is registered in system schema

WHEN Trino starts with the MCAP plugin loaded
THEN the function SHALL be available in the `system` schema
AND SHALL be discoverable via `SHOW FUNCTIONS`

#### Scenario: Function works with connector lifecycle

WHEN the connector is created
THEN the table function SHALL be registered automatically
AND SHALL have access to the FileAccessor for reading files

---

### Requirement: Error Handling

The function SHALL handle errors gracefully with clear messages.

#### Scenario: File not found error

WHEN the function is called with a non-existent file path
THEN the system SHALL raise an error
AND the error message SHALL contain "File not found"
AND SHALL include the attempted file path

#### Scenario: Invalid MCAP file error

WHEN the function is called with a non-MCAP file
THEN the system SHALL raise an error
AND the error message SHALL contain "Invalid MCAP file"

#### Scenario: Access denied error

WHEN the function is called with a file lacking read permissions
THEN the system SHALL raise an error  
AND the error message SHALL contain "Access denied"

---

### Requirement: Test Coverage

The implementation SHALL be tested using Trino's test framework.

#### Scenario: DistributedQueryRunner tests execute

WHEN integration tests run
THEN a DistributedQueryRunner SHALL be created with the MCAP plugin
AND the test SHALL be able to execute SQL queries
AND the test SHALL validate result sets

#### Scenario: All test MCAP files are queryable

WHEN tests execute against the 6 test MCAP files
THEN queries SHALL succeed for `minimal.mcap`
AND SHALL succeed for `metadata-only.mcap`
AND SHALL succeed for `metadata-multiple.mcap`
AND SHALL succeed for `single-channel.mcap`
AND SHALL succeed for `multi-channel.mcap`
AND SHALL handle `invalid-magic.mcap` with appropriate error

---

## Implementation Notes

**Type Mapping Strategy:**
- Use Trino's type builders (`ArrayType`, `RowType`, `MapType`)
- Leverage `PageBuilder` for constructing result pages
- Follow patterns from existing connectors (e.g., `ExampleHttpConnector`)

**Page Building:**
- Create one `Page` with one row per file (initial implementation)
- Use `BlockBuilder` for each column
- Handle nested types carefully (arrays and maps within ROWs)

**Testing Approach:**
- Extend Trino's `BaseConnectorTest` or use `QueryAssertions`
- Use `DistributedQueryRunner` for realistic SQL execution
- Test with actual MCAP files from `src/test/resources/mcap/`
- Validate both structure and data values
