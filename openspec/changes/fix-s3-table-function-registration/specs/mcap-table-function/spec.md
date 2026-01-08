# mcap-table-function Specification Changes

## MODIFIED Requirements

### Requirement: Integration with Connector

The table function SHALL be properly registered via Guice dependency injection and be discoverable in all catalog configurations.

#### Scenario: Function is registered in system schema

- **WHEN** Trino starts with the MCAP plugin loaded
- **THEN** the function SHALL be available in the `system` schema
- **AND** SHALL be discoverable via `SHOW FUNCTIONS`

#### Scenario: Function works with connector lifecycle via Guice

- **WHEN** the connector factory creates a connector
- **THEN** table functions SHALL be bound in a Guice module using `Multibinder<ConnectorTableFunction>`
- **AND** SHALL be retrieved from the injector after initialization
- **AND** SHALL be passed to the connector constructor
- **AND** SHALL be returned from `getTableFunctions()` method

#### Scenario: Function registration with S3 configuration

- **WHEN** the catalog is configured with S3 properties (fs.native-s3.enabled=true)
- **AND** the connector is initialized
- **THEN** table functions SHALL be registered successfully
- **AND** SHALL be accessible via SQL queries
- **AND** configuration validation errors SHALL prevent connector creation before table function registration

#### Scenario: Function has access to injected dependencies

- **WHEN** the table function is instantiated by Guice
- **THEN** it SHALL receive dependencies via constructor injection
- **AND** SHALL have access to `TrinoFileSystemFactory` for file access
- **AND** SHALL NOT use direct FileAccessor instantiation

---

### Requirement: Error Handling

The function SHALL handle errors gracefully with clear messages, and configuration errors SHALL fail fast during connector initialization.

#### Scenario: File not found error

- **WHEN** the function is called with a non-existent file path
- **THEN** the system SHALL raise an error
- **AND** the error message SHALL contain "File not found"
- **AND** SHALL include the attempted file path

#### Scenario: Invalid MCAP file error

- **WHEN** the function is called with a non-MCAP file
- **THEN** the system SHALL raise an error
- **AND** the error message SHALL contain "Invalid MCAP file"

#### Scenario: Access denied error

- **WHEN** the function is called with a file lacking read permissions
- **THEN** the system SHALL raise an error
- **AND** the error message SHALL contain "Access denied"

#### Scenario: Configuration validation error

- **WHEN** the connector is initialized with invalid S3 configuration
- **THEN** the connector factory SHALL throw an exception during `create()`
- **AND** the table function SHALL NOT be registered
- **AND** the catalog SHALL NOT be added to Trino
- **AND** the error message SHALL clearly identify the invalid configuration property

---

## ADDED Requirements

### Requirement: Guice Module Binding

Table functions SHALL be bound through Guice modules following Trino's standard connector patterns.

#### Scenario: Table function multibinder registration

- **WHEN** the MCAP Guice module is configured
- **THEN** a `Multibinder<ConnectorTableFunction>` SHALL be created
- **AND** `McapMetadataFunction` SHALL be bound to the multibinder
- **AND** SHALL be scoped as singleton or appropriate scope

#### Scenario: Dependency injection into table function

- **WHEN** Guice instantiates `McapMetadataFunction`
- **THEN** dependencies SHALL be injected via constructor
- **AND** SHALL NOT use `@JsonCreator` annotation
- **AND** SHALL receive `TrinoFileSystemFactory` or equivalent filesystem accessor

#### Scenario: Table function retrieval from injector

- **WHEN** `McapConnectorFactory.create()` initializes the injector
- **THEN** table functions SHALL be retrieved using `injector.getInstance(new Key<Set<ConnectorTableFunction>>() {})`
- **AND** SHALL be passed to the connector constructor
- **AND** connector SHALL store and return them from `getTableFunctions()`

---

### Requirement: Configuration-Aware Initialization

Table function registration SHALL be resilient to configuration changes and fail fast on invalid configuration.

#### Scenario: Valid configuration with S3

- **WHEN** catalog properties include valid S3 configuration
- **AND** `fs.native-s3.enabled=true`
- **THEN** the Guice injector SHALL initialize successfully
- **AND** table functions SHALL be registered
- **AND** SHALL be able to query both local and S3 files

#### Scenario: Valid configuration without S3

- **WHEN** catalog properties do NOT enable S3 (fs.native-s3.enabled=false or absent)
- **THEN** the Guice injector SHALL initialize successfully
- **AND** table functions SHALL be registered
- **AND** SHALL be able to query local files only

#### Scenario: Invalid S3 configuration fails fast

- **WHEN** catalog properties include malformed S3 configuration (e.g., invalid endpoint URL)
- **THEN** the Bootstrap `initialize()` call SHALL throw an exception
- **AND** the connector SHALL NOT be created
- **AND** table functions SHALL NOT be partially registered
- **AND** Trino SHALL log a clear error message with the invalid property name

---

## No REMOVED or RENAMED Requirements

All existing requirements remain valid. The changes above extend and clarify the integration requirements to explicitly document the Guice-based initialization pattern.
