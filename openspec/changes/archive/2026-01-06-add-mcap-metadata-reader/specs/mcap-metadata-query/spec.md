# Spec: MCAP Metadata Query

## Overview

This spec defines the capability to query metadata from MCAP files using a Trino table function. Users can execute SQL queries against MCAP file metadata without deserializing message chunks.

## ADDED Requirements

### Requirement: Table Function Registration

The system SHALL provide a table function named `mcap_metadata` that accepts a file path parameter.

#### Scenario: Function is available in system namespace

WHEN a user queries the system functions catalog
THEN the `mcap_metadata` function SHALL be listed
AND it SHALL be in the `system` schema
AND it SHALL accept one argument of type VARCHAR (file path)

#### Scenario: Function accepts valid file paths

WHEN a user calls `mcap_metadata('file:///path/to/file.mcap')`
THEN the function SHALL accept the path
AND SHALL attempt to read the file

WHEN a user calls `mcap_metadata('s3://bucket/path/file.mcap')`
THEN the function SHALL accept the path
AND SHALL attempt to read from S3

WHEN a user calls `mcap_metadata('http://minio:9000/bucket/file.mcap')`
THEN the function SHALL accept the path
AND SHALL attempt to read from the HTTP endpoint

---

### Requirement: MCAP File Parsing

The system SHALL parse MCAP file structure to extract header, footer, and metadata records.

#### Scenario: Valid MCAP file is parsed successfully

WHEN a valid MCAP file is provided
THEN the system SHALL verify the magic bytes at file start and end
AND SHALL read the header record
AND SHALL read the footer record
AND SHALL extract all metadata records
AND SHALL extract all channel definitions
AND SHALL NOT read or deserialize message chunks

#### Scenario: Invalid file format is rejected

WHEN a file with incorrect magic bytes is provided
THEN the system SHALL raise an error with message containing "Invalid MCAP file"
AND SHALL NOT attempt to read further records

WHEN a file is truncated or corrupted
THEN the system SHALL raise an error with message containing "Corrupted MCAP file"

---

### Requirement: Metadata Extraction

The system SHALL extract and return metadata from MCAP files as queryable columns.

#### Scenario: File-level metadata is returned

WHEN querying an MCAP file
THEN the result set SHALL include a column `file_path` with the full file path
AND SHALL include a column `file_size_bytes` with the file size
AND SHALL include a column `message_count` with the total number of messages
AND SHALL include a column `start_time_ns` with the earliest message timestamp (nanoseconds)
AND SHALL include a column `end_time_ns` with the latest message timestamp (nanoseconds)

#### Scenario: Channel metadata is returned

WHEN querying an MCAP file with channels
THEN each channel SHALL be represented as a separate row OR as an array column
AND each channel SHALL include `channel_id`
AND each channel SHALL include `channel_topic` (the ROS 2 topic name)
AND each channel SHALL include `message_type` (the ROS 2 message type)
AND each channel SHALL include `message_encoding` (e.g., "cdr", "ros2")
AND each channel SHALL include `schema_name`

#### Scenario: Custom metadata is returned

WHEN an MCAP file contains custom metadata records
THEN the system SHALL extract all metadata name-value pairs
AND SHALL return them in a `metadata` column of type MAP(VARCHAR, VARCHAR)
OR as separate rows with `metadata_name` and `metadata_value` columns

---

### Requirement: Multiple File Support

The system SHALL support querying multiple MCAP files in a single query.

#### Scenario: Multiple explicit paths are provided

WHEN a user provides multiple file paths (future enhancement)
THEN the system SHALL return metadata for all files
AND SHALL include results from each file
AND SHALL preserve the `file_path` column to identify the source

#### Scenario: Single file path is provided (initial implementation)

WHEN a user provides a single file path
THEN the system SHALL return metadata for that file only

---

### Requirement: Storage Backend Support

The system SHALL support reading MCAP files from local filesystem, S3, and MinIO.

#### Scenario: Local filesystem access

WHEN a file path starts with `file://` or is an absolute path
THEN the system SHALL read from the local filesystem
AND SHALL use standard Java file I/O

#### Scenario: S3 access

WHEN a file path starts with `s3://`
THEN the system SHALL use Trino's S3 filesystem support
AND SHALL authenticate using configured AWS credentials
AND SHALL support standard S3 bucket and key syntax

#### Scenario: MinIO/S3-compatible access

WHEN a file path is an HTTP/HTTPS URL
THEN the system SHALL treat it as S3-compatible storage
AND SHALL use configured endpoint and credentials

---

### Requirement: Error Handling

The system SHALL provide clear error messages for common failure scenarios.

#### Scenario: File not found

WHEN a specified file does not exist
THEN the system SHALL raise an error with message "File not found: <path>"
AND SHALL NOT return partial results

#### Scenario: Access denied

WHEN the system lacks permissions to read a file
THEN the system SHALL raise an error with message "Access denied: <path>"
AND SHALL include details about the permission failure

#### Scenario: Unsupported file format

WHEN a file is not in MCAP format
THEN the system SHALL raise an error with message "Invalid MCAP file: <path>"
AND SHALL indicate the specific validation failure (e.g., "Invalid magic bytes")

---

### Requirement: Result Set Schema

The system SHALL return a consistent result set schema with defined column types.

#### Scenario: Column types are correct

WHEN querying any MCAP file
THEN the `file_path` column SHALL be type VARCHAR
AND the `file_size_bytes` column SHALL be type BIGINT
AND the `message_count` column SHALL be type BIGINT
AND the `start_time_ns` column SHALL be type BIGINT
AND the `end_time_ns` column SHALL be type BIGINT
AND timestamp columns SHALL preserve nanosecond precision

#### Scenario: Schema is discoverable

WHEN a user executes `DESCRIBE mcap_metadata('dummy.mcap')`
THEN the system SHALL return the column schema
AND SHALL not require the file to exist for schema discovery

---

## Implementation Notes

**Design Decision Required**: The spec currently allows flexibility in how channels and metadata are represented (rows vs. arrays/maps). The implementation should choose the approach that best fits Trino's capabilities and user experience.

**Option A - One row per file**:
- `channels` column as ARRAY(ROW(channel_id, topic, message_type, ...))
- `metadata` column as MAP(VARCHAR, VARCHAR)

**Option B - One row per channel**:
- Each channel gets its own row
- File-level metadata repeated across rows or in a separate query

**Recommendation**: Start with Option A (one row per file) for simplicity. Can add Option B in a future enhancement if users need it.

**Deferred**: Pattern matching (e.g., `*.mcap`) is mentioned but not required in initial implementation. This can be added as an enhancement.
