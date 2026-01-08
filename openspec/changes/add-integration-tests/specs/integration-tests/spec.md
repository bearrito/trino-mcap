# integration-tests Specification

## Purpose
Add comprehensive integration tests using TestContainers to validate end-to-end functionality of the Trino MCAP connector with a real Trino instance.

## ADDED Requirements

### Requirement: TestContainers Setup

The test suite SHALL use TestContainers to spin up a Trino container with the MCAP connector installed.

#### Scenario: Container starts with MCAP connector

WHEN integration tests are executed
THEN a Trino Docker container SHALL be started
AND the MCAP connector plugin SHALL be loaded
AND the connector SHALL be registered in the catalog
AND JDBC connectivity SHALL be available

#### Scenario: Test MCAP files are accessible

WHEN the Trino container is running
THEN test MCAP files SHALL be mounted and accessible
AND file paths SHALL use the container's filesystem paths
AND queries SHALL be able to read the test files

#### Scenario: Container lifecycle is managed

WHEN the test class initializes
THEN the container SHALL start once
AND SHALL be reused for all tests in the class
AND SHALL shut down cleanly after all tests complete

---

### Requirement: Basic Metadata Query Validation

The test suite SHALL validate that basic metadata queries return correct results.

#### Scenario: Minimal MCAP file query

WHEN executing `SELECT * FROM TABLE(mcap_metadata(PATH => '/test/minimal.mcap'))`
THEN exactly 1 row SHALL be returned
AND the `file_path` column SHALL contain the correct path
AND the `file_size_bytes` column SHALL match the actual file size
AND all 7 columns SHALL be present

#### Scenario: Metadata-only file query

WHEN executing a query against metadata-only.mcap
THEN the query SHALL succeed
AND the metadata column SHALL contain the expected metadata records
AND channels SHALL be an empty array

#### Scenario: Single channel file query

WHEN executing a query against single-channel.mcap
THEN the query SHALL succeed
AND the channels array SHALL contain exactly 1 channel
AND the channel data SHALL match the MCAP file content

---

### Requirement: Complex Type Validation

The test suite SHALL validate that complex Trino types (ARRAY, ROW, MAP) are correctly deserialized.

#### Scenario: Channels ARRAY<ROW> structure

WHEN querying the channels column from multi-channel.mcap
THEN the result SHALL be an ARRAY type
AND each array element SHALL be a ROW type
AND each ROW SHALL have 5 fields (channel_id, topic, message_encoding, schema_id, schema_name)

#### Scenario: Channels UNNEST operation

WHEN executing `SELECT c.* FROM TABLE(mcap_metadata(...)) CROSS JOIN UNNEST(channels) AS c`
THEN each channel SHALL appear as a separate row
AND all channel fields SHALL be accessible
AND the data SHALL match the MCAP file channels

#### Scenario: Nested metadata MAP structure

WHEN querying the metadata column
THEN the result SHALL be a MAP<VARCHAR, MAP<VARCHAR, VARCHAR>> type
AND outer keys SHALL be metadata record names
AND inner maps SHALL contain key-value pairs
AND the structure SHALL be unnestable with SQL

---

### Requirement: Error Handling Validation

The test suite SHALL validate that error scenarios are handled correctly.

#### Scenario: File not found error

WHEN executing a query with a non-existent file path
THEN the query SHALL fail with an error
AND the error message SHALL indicate "File not found"
AND the Trino container SHALL remain stable

#### Scenario: Invalid MCAP file error

WHEN executing a query against invalid-magic.mcap
THEN the query SHALL fail with a parse error
AND the error message SHALL indicate invalid MCAP format
AND subsequent queries SHALL still work

#### Scenario: Container stability after errors

WHEN multiple error scenarios are executed in sequence
THEN the Trino container SHALL NOT crash
AND subsequent valid queries SHALL still succeed

---

### Requirement: Complex Query Pattern Support

The test suite SHALL validate that standard SQL patterns work correctly with MCAP data.

#### Scenario: Column projection

WHEN executing `SELECT file_path, message_count FROM TABLE(mcap_metadata(...))`
THEN only the requested columns SHALL be returned
AND the query SHALL succeed

#### Scenario: UNION ALL across multiple files

WHEN executing queries with UNION ALL on multiple MCAP files
THEN results from all files SHALL be combined
AND each row SHALL have the correct file_path

#### Scenario: WHERE clause filtering

WHEN executing a query with WHERE message_count > 0
THEN only matching rows SHALL be returned
AND filtering SHALL work correctly

---

### Requirement: Examples Directory Structure

The project SHALL include an examples/ directory demonstrating connector usage.

#### Scenario: Examples directory exists

WHEN navigating to the project root
THEN an examples/ directory SHALL exist
AND it SHALL contain subdirectories: data/, queries/
AND it SHALL contain a README.md file

#### Scenario: Sample MCAP files provided

WHEN navigating to examples/data/
THEN at least one sample MCAP file SHALL be present
AND it SHALL be a valid, representative MCAP file

#### Scenario: SQL query examples provided

WHEN navigating to examples/queries/
THEN multiple SQL example files SHALL be present
AND each SHALL have a descriptive filename (e.g., 01-basic-metadata.sql)
AND each SHALL contain inline comments explaining the query

---

### Requirement: Example Query Documentation

The examples SHALL include working SQL queries with clear documentation.

#### Scenario: Basic metadata query example

WHEN viewing examples/queries/01-basic-metadata.sql
THEN it SHALL show a simple SELECT * query
AND SHALL include comments explaining the output columns
AND SHALL show expected result structure

#### Scenario: Channel analysis example

WHEN viewing examples/queries/02-channel-analysis.sql
THEN it SHALL demonstrate UNNEST on channels
AND SHALL show how to extract channel details
AND SHALL include comments explaining the CROSS JOIN pattern

#### Scenario: Metadata extraction example

WHEN viewing examples/queries/03-metadata-extraction.sql
THEN it SHALL demonstrate UNNEST on nested metadata maps
AND SHALL show how to access nested values
AND SHALL explain the MAP structure

#### Scenario: Time range analysis example

WHEN viewing examples/queries/04-time-range-analysis.sql
THEN it SHALL demonstrate time-based queries
AND SHALL show UNION ALL across multiple files
AND SHALL use timestamp conversion functions

---

### Requirement: Examples README Documentation

The examples directory SHALL include comprehensive documentation.

#### Scenario: README explains prerequisites

WHEN viewing examples/README.md
THEN it SHALL list Docker as a requirement
AND SHALL explain how to set up a Trino instance
AND SHALL provide catalog configuration instructions

#### Scenario: README documents each query

WHEN viewing examples/README.md
THEN it SHALL describe each query file
AND SHALL explain what each query demonstrates
AND SHALL show expected output format

#### Scenario: Expected results are documented

WHEN viewing examples documentation
THEN expected query results SHALL be shown or referenced
AND result structure SHALL be explained
AND users SHALL understand what to expect

---

### Requirement: Test Performance

The integration test suite SHALL complete in a reasonable time for CI/CD.

#### Scenario: Total execution time under 60 seconds

WHEN running the complete integration test suite
THEN the total execution time SHALL be under 60 seconds
AND container startup SHALL be optimized
AND no unnecessary container restarts SHALL occur

#### Scenario: Container reuse across tests

WHEN running multiple test methods in the test class
THEN the container SHALL start only once
AND SHALL be reused for all tests
AND SHALL shut down only after all tests complete

---
