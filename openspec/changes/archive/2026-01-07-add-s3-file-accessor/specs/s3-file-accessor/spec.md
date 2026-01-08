# s3-file-accessor Specification

## Purpose

Enable the MCAP connector to read MCAP files from S3-compatible object storage (AWS S3, MinIO) in addition to local filesystem.

## ADDED Requirements

### Requirement: S3 URI Scheme Support

The system SHALL support reading MCAP files using the `s3://` URI scheme.

#### Scenario: Query S3-stored MCAP file

- **WHEN** a user executes `SELECT * FROM TABLE(system.mcap_metadata('s3://bucket/path/to/file.mcap'))`
- **THEN** the connector SHALL retrieve the file from S3-compatible storage
- **AND** SHALL return metadata with `file_path` matching the S3 URI

#### Scenario: Mixed local and S3 queries

- **WHEN** S3 is configured in the catalog
- **AND** a user queries a local file path (e.g., `/path/to/file.mcap`)
- **THEN** the connector SHALL read from local filesystem
- **AND** S3 configuration SHALL NOT affect local file access

---

### Requirement: S3 Configuration Properties

The connector SHALL accept S3 configuration via catalog properties.

#### Scenario: Configure S3 endpoint

- **WHEN** catalog properties include `mcap.s3.endpoint`
- **THEN** the connector SHALL use the specified endpoint for S3 operations
- **AND** SHALL support HTTP and HTTPS endpoints

#### Scenario: Configure S3 credentials

- **WHEN** catalog properties include `mcap.s3.access-key` and `mcap.s3.secret-key`
- **THEN** the connector SHALL use static credentials for authentication

#### Scenario: Default credential chain

- **WHEN** catalog properties do NOT include explicit credentials
- **THEN** the connector SHALL use AWS default credential chain
- **AND** SHALL support IAM roles, environment variables, and credential files

#### Scenario: Configure path-style access

- **WHEN** catalog properties include `mcap.s3.path-style-access=true`
- **THEN** the connector SHALL use path-style S3 URLs (required for MinIO)

---

### Requirement: S3 Error Handling

The connector SHALL provide clear error messages for S3-related failures.

#### Scenario: S3 file not found

- **WHEN** a user queries a non-existent S3 file
- **THEN** the connector SHALL raise an error
- **AND** the error message SHALL contain the S3 URI
- **AND** the error message SHALL indicate "not found" or "NoSuchKey"

#### Scenario: S3 not configured

- **WHEN** S3 is not configured in the catalog
- **AND** a user queries an `s3://` URI
- **THEN** the connector SHALL raise an error
- **AND** the error message SHALL indicate S3 is not configured

#### Scenario: Invalid S3 credentials

- **WHEN** S3 credentials are invalid
- **AND** a user queries an S3 file
- **THEN** the connector SHALL raise an error
- **AND** the error message SHALL indicate authentication failure

---

### Requirement: S3 URI Parsing

The connector SHALL correctly parse S3 URIs to extract bucket and key.

#### Scenario: Standard S3 URI

- **WHEN** the URI is `s3://my-bucket/path/to/file.mcap`
- **THEN** bucket SHALL be `my-bucket`
- **AND** key SHALL be `path/to/file.mcap`

#### Scenario: S3 URI with special characters

- **WHEN** the URI contains URL-encoded characters
- **THEN** the connector SHALL decode them correctly

#### Scenario: Invalid S3 URI

- **WHEN** the URI is `s3://` without bucket or key
- **THEN** the connector SHALL raise an error with descriptive message

---

### Requirement: MinIO Compatibility

The connector SHALL be compatible with MinIO S3-compatible storage.

#### Scenario: MinIO endpoint configuration

- **WHEN** `mcap.s3.endpoint` is set to a MinIO server (e.g., `http://minio:9000`)
- **AND** `mcap.s3.path-style-access=true`
- **THEN** the connector SHALL successfully read files from MinIO

#### Scenario: MinIO API operations

- **WHEN** connected to MinIO
- **THEN** `GetObject` operation SHALL work for `openFile()`
- **AND** `HeadObject` operation SHALL work for `getFileSize()` and `exists()`

---

### Requirement: Integration Test Coverage

The S3 implementation SHALL be tested with real MinIO containers.

#### Scenario: MinIO TestContainer integration

- **WHEN** integration tests run
- **THEN** a MinIO container SHALL be started
- **AND** test MCAP files SHALL be uploaded to MinIO
- **AND** queries against S3 URIs SHALL succeed

#### Scenario: Multi-container Trino + MinIO tests

- **WHEN** integration tests run
- **THEN** Trino and MinIO containers SHALL share a Docker network
- **AND** Trino SHALL query MCAP files from MinIO using internal hostname
- **AND** both local and S3 file access SHALL work in the same Trino instance
