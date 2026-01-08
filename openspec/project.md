# Project Context

## Purpose
This project implements a Trino connector for MCAP files, enabling SQL-based queries on robot sensor logs stored in ROS 2 bag format. The connector allows data engineers and robotics developers to use familiar SQL tools to analyze robotics telemetry data without specialized ROS 2 knowledge.

### Goals
- Enable SQL queries on MCAP files through Trino
- Support ROS 2 message types and schemas
- Provide efficient data access for robotics log analysis
- Integrate robotics data with standard data engineering workflows

## Tech Stack
- **Language**: Java (for Trino connector implementation)
- **Query Engine**: Trino (distributed SQL query engine)
- **Data Format**: MCAP (multimodal log container format)
- **Target Domain**: ROS 2 robotics sensor logs
- **Build Tool**: Maven or Gradle (TBD based on first spec)
- **MCAP Library**: Java MCAP library (https://github.com/foxglove/mcap)

## Project Conventions

### Code Style
- Follow standard Java conventions and best practices
- Use Java naming conventions:
  - Classes: `PascalCase`
  - Methods/variables: `camelCase`
  - Constants: `UPPER_SNAKE_CASE`
  - Packages: `lowercase.dot.separated`
- Code formatting: Use standard Java formatter (specific tool TBD - likely google-java-format or similar)
- Line length: 100-120 characters
- Organize imports alphabetically, separate standard library from third-party

### Architecture Patterns
- **Trino Connector Pattern**: Follow Trino's standard connector architecture
  - Implement `ConnectorFactory`, `Connector`, `ConnectorMetadata`, `ConnectorSplitManager`, `ConnectorRecordSetProvider`
  - Use Trino's SPI (Service Provider Interface) for plugin integration
- **Separation of Concerns**: 
  - MCAP file parsing logic separate from Trino integration
  - Schema mapping layer between ROS 2 message types and Trino types
- **Simplicity First**: Default to single-file implementations until complexity requires splitting
- **Immutable Data Structures**: Prefer immutable objects where possible
- **Dependency Injection**: Use Guice (Trino's standard DI framework) for component wiring

### Testing Strategy
- **Phase 1 (Current)**: Unit tests for core functionality
  - Test MCAP file parsing logic
  - Test schema mapping between ROS 2 and Trino types
  - Test connector metadata operations
  - Use JUnit 5 as testing framework
  - Mock external dependencies
- **Phase 2 (Future)**: Integration tests
  - Test with actual MCAP files containing ROS 2 data
  - Test end-to-end queries through Trino
  - Details to be provided when reaching integration testing phase

### Git Workflow
- **Branching Strategy**: Feature branches
  - Main branch: `main` (production-ready code)
  - Feature branches: `feature/<descriptive-name>` or `<openspec-change-id>`
  - Bug fixes: `fix/<issue-description>`
  - Merge to main via pull requests
- **Commit Conventions**: 
  - Use clear, descriptive commit messages
  - Start with a verb in present tense (Add, Update, Fix, Remove, Refactor)
  - Reference OpenSpec change IDs when applicable
  - Example: "Add MCAP file reader connector (add-mcap-reader)"

## Domain Context

### Trino Connector Architecture
Trino connectors enable querying external data sources using SQL. Key concepts:
- **Connector**: Entry point that creates metadata and split managers
- **Metadata**: Provides schema information (databases, tables, columns)
- **Split**: Represents a chunk of data that can be read independently
- **RecordSet**: Reads actual data from splits and returns rows

### MCAP File Format
MCAP is a container format for multimodal log data:
- Stores time-series messages with schemas
- Supports chunking for efficient random access
- Contains metadata about channels (topics), schemas, and statistics
- Binary format optimized for robotics use cases

### ROS 2 Integration
- ROS 2 uses MCAP as the default bag format for recording sensor data
- Messages are serialized using CDR (Common Data Representation)
- Each channel (topic) has an associated message type with a schema
- Need to map ROS 2 primitive types to Trino SQL types

### Type Mapping Challenges
Key challenge is mapping ROS 2 message types to Trino SQL types:
- ROS 2 primitives → Trino primitives (int32 → INTEGER, float64 → DOUBLE, etc.)
- ROS 2 arrays → Trino ARRAY types
- ROS 2 nested messages → Trino ROW types
- ROS 2 variable-length arrays require special handling

## Important Constraints

### Technical Constraints
- Must implement Trino SPI (Service Provider Interface) correctly
- Must handle large MCAP files efficiently (multi-GB robotics logs)
- Should support parallel reading via Trino's split mechanism
- Must correctly deserialize ROS 2 CDR-encoded messages
- Java version compatibility with Trino (typically Java 17+)

### Performance Considerations
- MCAP files can be very large (10GB+ for long robot runs)
- Should leverage MCAP's chunk index for efficient seeking
- Avoid loading entire files into memory
- Consider predicate pushdown for filtering by timestamp/channel

### Data Model Constraints
- MCAP files may contain heterogeneous data (multiple message types)
- Need to handle schema evolution (message types changing over time)
- Timestamp handling must preserve nanosecond precision from ROS 2

## External Dependencies

### Trino
- **Version**: TBD (likely latest stable, 400+ series)
- **Repository**: https://github.com/trinodb/trino
- **Documentation**: https://trino.io/docs/current/
- **SPI**: Core dependency for connector implementation

### MCAP Java Library
- **Repository**: https://github.com/foxglove/mcap/tree/main/java
- **Purpose**: Reading and parsing MCAP files
- **License**: MIT

### ROS 2 / CDR
- **Message Serialization**: CDR (Common Data Representation)
- **Schema Format**: ROS 2 message definition format (.msg files)
- **May need**: CDR deserialization library for Java

### Build & Test Dependencies
- **JUnit 5**: Testing framework
- **Guice**: Dependency injection (used by Trino)
- **Maven/Gradle**: Build tool (TBD)
- **AssertJ** or similar: Fluent assertions for tests

### Development Tools
- Java IDE (IntelliJ IDEA, Eclipse, VS Code)
- Docker (for running Trino locally during development/testing)

## OpenSpec Workflow
This project follows OpenSpec methodology for change management. See `openspec/AGENTS.md` for detailed instructions on creating proposals, implementing changes, and archiving completed work.
