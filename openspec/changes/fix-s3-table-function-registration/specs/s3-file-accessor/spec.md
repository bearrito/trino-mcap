# s3-file-accessor Specification Changes

## MODIFIED Requirements

### Requirement: S3 Configuration Properties

The connector SHALL accept S3 configuration via standard Trino filesystem properties.

#### Scenario: Configure S3 endpoint using standard properties

- **WHEN** catalog properties include `s3.endpoint=http://minio:9000`
- **AND** catalog properties include `fs.native-s3.enabled=true`
- **THEN** the connector SHALL use the specified endpoint for S3 operations
- **AND** SHALL support HTTP and HTTPS endpoints

#### Scenario: Configure S3 credentials using standard properties

- **WHEN** catalog properties include `s3.aws-access-key` and `s3.aws-secret-key`
- **THEN** the connector SHALL use static credentials for authentication

#### Scenario: Default credential chain

- **WHEN** catalog properties do NOT include explicit credentials
- **THEN** the connector SHALL use AWS default credential chain via Trino's credential providers
- **AND** SHALL support IAM roles, environment variables, and credential files

#### Scenario: Configure path-style access using standard properties

- **WHEN** catalog properties include `s3.path-style-access=true`
- **THEN** the connector SHALL use path-style S3 URLs (required for MinIO)

#### Scenario: Configuration validation

- **WHEN** catalog properties contain invalid S3 configuration
- **THEN** the connector SHALL fail fast during initialization
- **AND** SHALL raise an exception with clear error message indicating which property is invalid
- **AND** table functions SHALL NOT be registered with invalid configuration

---

### Requirement: S3 Error Handling

The connector SHALL provide clear error messages for S3-related failures during initialization and query execution.

#### Scenario: S3 file not found

- **WHEN** a user queries a non-existent S3 file
- **THEN** the connector SHALL raise an error
- **AND** the error message SHALL contain the S3 URI
- **AND** the error message SHALL indicate "not found" or "NoSuchKey"

#### Scenario: S3 not configured

- **WHEN** S3 is not configured in the catalog (fs.native-s3.enabled=false or not set)
- **AND** a user queries an `s3://` URI
- **THEN** the connector SHALL raise an error
- **AND** the error message SHALL indicate S3 filesystem is not enabled

#### Scenario: Invalid S3 credentials

- **WHEN** S3 credentials are invalid
- **AND** a user queries an S3 file
- **THEN** the connector SHALL raise an error
- **AND** the error message SHALL indicate authentication failure

#### Scenario: Configuration error during initialization

- **WHEN** S3 configuration is invalid (e.g., malformed endpoint URL)
- **THEN** the connector factory SHALL throw an exception during `create()`
- **AND** the connector SHALL NOT be added to the catalog
- **AND** the error message SHALL clearly identify the invalid property

---

## ADDED Requirements

### Requirement: Guice-Based Initialization

The connector SHALL use Trino's standard Guice Bootstrap/Injector pattern for dependency injection and configuration validation.

#### Scenario: Bootstrap initialization

- **WHEN** `McapConnectorFactory.create()` is called
- **THEN** a Guice `Bootstrap` SHALL be created with required modules
- **AND** `setRequiredConfigurationProperties(config)` SHALL be called to validate configuration
- **AND** `initialize()` SHALL create the injector
- **AND** any configuration errors SHALL throw exceptions before connector is created

#### Scenario: Table function registration via Guice

- **WHEN** the Guice injector is initialized
- **THEN** table functions SHALL be bound via `Multibinder<ConnectorTableFunction>`
- **AND** table functions SHALL be retrieved from injector after initialization
- **AND** table functions SHALL be passed to connector constructor

#### Scenario: Configuration validation with Airlift

- **WHEN** connector configuration contains properties with `@Config` annotations
- **THEN** Airlift's configuration binding SHALL validate property types
- **AND** SHALL convert string values to appropriate types (boolean, integer, etc.)
- **AND** SHALL throw descriptive exceptions for invalid values

---

### Requirement: TrinoFileSystem Integration

The connector SHALL use Trino's standard `TrinoFileSystem` abstraction for file access instead of custom interfaces.

#### Scenario: FileSystemModule integration

- **WHEN** the connector is initialized
- **THEN** `FileSystemModule` SHALL be added to the Guice bootstrap
- **AND** SHALL register S3 filesystem support when `fs.native-s3.enabled=true`
- **AND** SHALL provide `TrinoFileSystemFactory` for creating filesystem instances

#### Scenario: File access via TrinoFileSystem

- **WHEN** reading an MCAP file
- **THEN** the connector SHALL use `TrinoFileSystem.newInputFile(location).newStream()`
- **AND** SHALL support both local paths and S3 URIs transparently
- **AND** Trino's filesystem layer SHALL handle URI scheme routing

#### Scenario: S3 credentials through Trino providers

- **WHEN** S3 filesystem is enabled
- **THEN** Trino's credential providers SHALL be used for authentication
- **AND** SHALL support standard Trino security configurations
- **AND** SHALL integrate with Trino's secrets management

---

### Requirement: Configuration Migration Support

The connector SHALL provide clear migration guidance from deprecated custom properties to standard Trino properties.

#### Scenario: Deprecated property warning

- **WHEN** catalog contains deprecated `mcap.s3.*` properties
- **THEN** the connector SHOULD log a warning indicating deprecation
- **AND** the warning SHOULD include the equivalent standard property name

#### Scenario: Migration documentation

- **WHEN** users consult documentation
- **THEN** a migration table SHALL map old properties to new properties
- **AND** SHALL provide example catalog configurations for S3 and MinIO
- **AND** SHALL explain breaking changes clearly

---

## REMOVED Requirements

### Requirement: S3 URI Scheme Support (content moved to modified TrinoFileSystem Integration requirement)

**Reason**: The S3 URI scheme support is now implicit in TrinoFileSystem - Trino's filesystem layer handles URI routing automatically. No need for explicit requirement about s3:// scheme when using standard filesystem abstraction.

**Migration**: Users should continue using `s3://` URIs as before. The change is internal (from custom FileAccessor to TrinoFileSystem) and doesn't affect user-facing API.

---

### Requirement: S3 URI Parsing (handled by Trino's filesystem layer)

**Reason**: With TrinoFileSystem integration, S3 URI parsing is handled by Trino's built-in filesystem layer. The connector no longer needs custom URI parsing logic.

**Migration**: No user impact. URI parsing continues to work through Trino's standard filesystem implementation.

---

### Requirement: MinIO Compatibility (implicitly covered by standard S3 support)

**Reason**: MinIO compatibility is achieved through standard S3 API support. With Trino's FileSystemModule and standard S3 properties (especially `s3.path-style-access=true`), MinIO works automatically. No need for separate requirement.

**Migration**: MinIO configuration now uses standard properties:
- `s3.endpoint=http://minio:9000`
- `s3.path-style-access=true`
- `fs.native-s3.enabled=true`

---

## RENAMED Requirements

None - requirements were either modified in place or removed/consolidated.
