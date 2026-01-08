# Trino MCAP Connector Architecture

This document describes the architecture and components of the Trino MCAP connector, including detailed descriptions of each Java class and their relationships.

## Table of Contents

- [Overview](#overview)
- [Component Architecture](#component-architecture)
- [Core Components](#core-components)
- [Data Model](#data-model)
- [File Access Layer](#file-access-layer)
- [Table Function Implementation](#table-function-implementation)
- [Class Relationships](#class-relationships)

## Overview

The Trino MCAP connector enables querying MCAP (Modular Container for Arbitrary Protocol) files using SQL through Trino's table function interface. The connector provides read-only access to MCAP file metadata including channels, schemas, and embedded metadata without deserializing message payloads.

## Component Architecture

```mermaid
graph TB
    subgraph "Trino SPI"
        Plugin[Plugin Interface]
        ConnectorFactory[ConnectorFactory Interface]
        Connector[Connector Interface]
        TableFunction[AbstractConnectorTableFunction]
    end
    
    subgraph "Plugin Entry Point"
        McapPlugin[McapPlugin]
        McapConnectorFactory[McapConnectorFactory]
    end
    
    subgraph "Connector Core"
        McapConnector[McapConnector]
        McapTransactionHandle[McapTransactionHandle]
    end
    
    subgraph "Table Function"
        McapMetadataFunction[McapMetadataFunction]
        McapMetadataFunctionHandle[McapMetadataFunctionHandle]
        McapMetadataFunctionSplit[McapMetadataFunctionSplit]
        McapMetadataFunctionSplitSource[McapMetadataFunctionSplitSource]
        McapMetadataFunctionProcessor[McapMetadataFunctionProcessor]
    end
    
    subgraph "Data Processing"
        McapReader[McapReader]
        FileAccessor[FileAccessor Interface]
        FileAccessorFactory[FileAccessorFactory]
        CompositeFileAccessor[CompositeFileAccessor]
        LocalFileAccessor[LocalFileAccessor]
        S3FileAccessor[S3FileAccessor]
        S3FileAccessorConfig[S3FileAccessorConfig]
    end
    
    subgraph "Data Model"
        McapMetadata[McapMetadata]
        Channel[Channel]
        McapException[McapException]
    end
    
    Plugin --> McapPlugin
    ConnectorFactory --> McapConnectorFactory
    Connector --> McapConnector
    TableFunction --> McapMetadataFunction
    
    McapPlugin --> McapConnectorFactory
    McapConnectorFactory --> McapConnector
    McapConnectorFactory --> FileAccessorFactory
    
    FileAccessorFactory --> CompositeFileAccessor
    CompositeFileAccessor --> LocalFileAccessor
    CompositeFileAccessor --> S3FileAccessor
    S3FileAccessor --> S3FileAccessorConfig
    
    McapConnector --> McapTransactionHandle
    McapConnector --> McapMetadataFunction
    McapConnector --> McapMetadataFunctionSplitSource
    McapConnector --> McapMetadataFunctionProcessor
    
    McapMetadataFunction --> McapMetadataFunctionHandle
    McapMetadataFunction --> FileAccessor
    
    McapMetadataFunctionSplitSource --> McapMetadataFunctionSplit
    
    McapMetadataFunctionProcessor --> McapReader
    McapMetadataFunctionProcessor --> FileAccessor
    McapMetadataFunctionProcessor --> McapMetadata
    
    McapReader --> FileAccessor
    McapReader --> McapMetadata
    McapReader --> Channel
    
    LocalFileAccessor -.implements.-> FileAccessor
    S3FileAccessor -.implements.-> FileAccessor
    CompositeFileAccessor -.implements.-> FileAccessor
    
    McapReader -.throws.-> McapException
    LocalFileAccessor -.throws.-> McapException
    S3FileAccessor -.throws.-> McapException
    McapMetadataFunctionProcessor -.throws.-> McapException
    
    McapMetadata --> Channel
```

## Core Components

### McapPlugin.java

**Location:** `src/main/java/io/trino/plugin/mcap/McapPlugin.java`

**Purpose:** Entry point for the Trino plugin system. Registers the connector factory with Trino.

**Key Responsibilities:**
- Implements `io.trino.spi.Plugin`
- Returns list of connector factories to Trino
- Loaded via Java ServiceLoader mechanism (META-INF/services)

**Key Methods:**
- `getConnectorFactories()` - Returns `ImmutableList` containing `McapConnectorFactory`

**Dependencies:** 
- Uses: `McapConnectorFactory`

**Usage Pattern:**
```java
// Loaded automatically by Trino via ServiceLoader
// Configuration: META-INF/services/io.trino.spi.Plugin
```

---

### McapConnectorFactory.java

**Location:** `src/main/java/io/trino/plugin/mcap/McapConnectorFactory.java`

**Purpose:** Factory for creating MCAP connector instances. Responsible for instantiating the connector with proper configuration.

**Key Responsibilities:**
- Implements `io.trino.spi.connector.ConnectorFactory`
- Creates `McapConnector` instances
- Initializes file accessor (currently `LocalFileAccessor`)
- Returns connector name "mcap"

**Key Methods:**
- `getName()` - Returns "mcap" as the connector identifier
- `create(String catalogName, Map<String, String> config, ConnectorContext context)` - Creates new connector instance

**Dependencies:**
- Creates: `McapConnector`, `LocalFileAccessor`

**Usage Pattern:**
```java
// Called by Trino when catalog is configured with connector.name=mcap
McapConnector connector = factory.create("mcap", config, context);
```

---

### McapConnector.java

**Location:** `src/main/java/io/trino/plugin/mcap/McapConnector.java`

**Purpose:** Main connector implementation that coordinates all MCAP-specific functionality. Provides metadata, split management, and table functions.

**Key Responsibilities:**
- Implements `io.trino.spi.connector.Connector`
- Manages transactions via `McapTransactionHandle`
- Registers table functions (including `mcap_metadata`)
- Provides split manager for query execution
- Creates table function processors

**Key Methods:**
- `beginTransaction()` - Returns `McapTransactionHandle.INSTANCE`
- `getMetadata()` - Returns empty metadata implementation
- `getSplitManager()` - Returns `McapSplitManager` inner class
- `getTableFunctions()` - Returns set containing `McapMetadataFunction`
- `getTableFunctionSplitProcessor()` - Creates `McapMetadataFunctionProcessor`

**Inner Classes:**
- `McapMetadataImpl` - Empty metadata implementation
- `McapSplitManager` - Handles split generation for table functions

**Dependencies:**
- Uses: `FileAccessor`, `McapTransactionHandle`, `McapMetadataFunction`
- Creates: `McapMetadataFunctionSplitSource`, `McapMetadataFunctionProcessor`

**Usage Pattern:**
```java
// Split manager routes table function handles to split sources
ConnectorSplitSource splits = splitManager.getSplits(transaction, session, functionHandle, ...);

// Connector creates processors for splits
TableFunctionSplitProcessor processor = connector.getTableFunctionSplitProcessor(session, handle, split, types);
```

---

### McapTransactionHandle.java

**Location:** `src/main/java/io/trino/plugin/mcap/McapTransactionHandle.java`

**Purpose:** Simple transaction handle for MCAP connector. Since MCAP files are read-only, this is a stateless singleton.

**Key Responsibilities:**
- Implements `io.trino.spi.connector.ConnectorTransactionHandle`
- Provides singleton instance for all transactions
- No actual transaction state (read-only operations)

**Implementation:**
```java
public enum McapTransactionHandle implements ConnectorTransactionHandle {
    INSTANCE
}
```

**Usage Pattern:**
```java
ConnectorTransactionHandle transaction = connector.beginTransaction(...);
// Always returns McapTransactionHandle.INSTANCE
```

---

## Data Model

### McapMetadata.java

**Location:** `src/main/java/io/trino/plugin/mcap/McapMetadata.java`

**Purpose:** Immutable data class representing parsed MCAP file metadata. Contains all information extracted from an MCAP file.

**Key Fields:**
- `filePath` (String) - Path to the MCAP file
- `fileSizeBytes` (long) - Size of file in bytes
- `messageCount` (long) - Total number of messages in file
- `startTimeNs` (long) - Earliest message timestamp (nanoseconds)
- `endTimeNs` (long) - Latest message timestamp (nanoseconds)
- `channels` (List<Channel>) - List of channels/topics in file
- `metadata` (Map<String, Map<String, String>>) - Nested metadata maps

**Key Methods:**
- Constructor with all fields (validation via `requireNonNull`)
- Getters for all fields
- `equals()`, `hashCode()`, `toString()` overrides

**Dependencies:**
- Contains: List of `Channel` objects

**Usage Pattern:**
```java
McapMetadata metadata = reader.readMetadata(filePath);
System.out.println("Messages: " + metadata.getMessageCount());
for (Channel channel : metadata.getChannels()) {
    System.out.println("Topic: " + channel.getTopic());
}
```

---

### Channel.java

**Location:** `src/main/java/io/trino/plugin/mcap/Channel.java`

**Purpose:** Immutable data class representing an MCAP channel (similar to ROS topic). Channels define message streams within an MCAP file.

**Key Fields:**
- `channelId` (int) - Unique channel identifier
- `topic` (String) - Topic name (e.g., "/camera/image")
- `messageEncoding` (String) - Encoding of messages (e.g., "ros2", "json")
- `schemaId` (int) - Reference to schema definition
- `schemaName` (String) - Name of schema (e.g., "sensor_msgs/Image")
- `metadata` (Map<String, String>) - Channel-specific metadata

**Key Methods:**
- Constructor with validation
- Getters for all fields
- `equals()`, `hashCode()`, `toString()` overrides

**Usage Pattern:**
```java
Channel channel = new Channel(1, "/camera/image", "ros2", 5, "sensor_msgs/Image", metadata);
System.out.println(channel.getTopic() + " uses schema " + channel.getSchemaName());
```

---

### McapException.java

**Location:** `src/main/java/io/trino/plugin/mcap/McapException.java`

**Purpose:** Custom unchecked exception for MCAP-specific errors. Used throughout the connector for error handling.

**Key Constructors:**
- `McapException(String message)` - Simple message
- `McapException(String message, Throwable cause)` - With root cause

**Usage Scenarios:**
- Invalid MCAP file format
- File not found or access denied
- Parsing errors
- Buffer underflow during binary parsing

**Usage Pattern:**
```java
if (!isValidMagic(magic)) {
    throw new McapException("Invalid MCAP file: incorrect magic bytes");
}

try {
    // ... file operations
} catch (IOException e) {
    throw new McapException("Failed to read MCAP file: " + path, e);
}
```

---

## File Access Layer

### FileAccessor.java (Interface)

**Location:** `src/main/java/io/trino/plugin/mcap/FileAccessor.java`

**Purpose:** Abstraction for file I/O operations. Enables testing and future support for remote storage (S3, MinIO).

**Key Methods:**
- `InputStream openFile(String path) throws IOException` - Open file for reading
- `long getFileSize(String path) throws IOException` - Get file size
- `boolean exists(String path)` - Check if file exists

**Design Benefits:**
- Testable with mock implementations
- Extensible for S3, MinIO, HDFS, etc.
- Decouples file access from business logic

**Implementation Strategy:**
```mermaid
classDiagram
    class FileAccessor {
        <<interface>>
        +openFile(String path) InputStream
        +getFileSize(String path) long
        +exists(String path) boolean
    }
    
    class CompositeFileAccessor {
        -localAccessor: LocalFileAccessor
        -s3Accessor: S3FileAccessor
        +openFile(String path) InputStream
        +getFileSize(String path) long
        +exists(String path) boolean
        -getAccessorForPath(String path) FileAccessor
    }
    
    class LocalFileAccessor {
        +openFile(String path) InputStream
        +getFileSize(String path) long
        +exists(String path) boolean
        -normalizePath(String path) Path
    }
    
    class S3FileAccessor {
        -s3Client: S3Client
        +openFile(String path) InputStream
        +getFileSize(String path) long
        +exists(String path) boolean
        +parseS3Uri(String path) S3Location
    }
    
    class S3FileAccessorConfig {
        +endpoint: String
        +region: String
        +accessKey: String
        +secretKey: String
        +pathStyleAccess: boolean
        +fromConfig(Map) Optional~S3FileAccessorConfig~
    }
    
    class FileAccessorFactory {
        +create(Map config) FileAccessor
        +createLocal() FileAccessor
    }
    
    FileAccessor <|.. CompositeFileAccessor
    FileAccessor <|.. LocalFileAccessor
    FileAccessor <|.. S3FileAccessor
    CompositeFileAccessor --> LocalFileAccessor
    CompositeFileAccessor --> S3FileAccessor
    S3FileAccessor --> S3FileAccessorConfig
    FileAccessorFactory --> CompositeFileAccessor
```

---

### FileAccessorFactory.java

**Location:** `src/main/java/io/trino/plugin/mcap/FileAccessorFactory.java`

**Purpose:** Factory for creating FileAccessor instances from catalog configuration.

**Key Methods:**
- `create(Map<String, String> config)` - Creates CompositeFileAccessor with Local and optional S3
- `createLocal()` - Creates LocalFileAccessor only

**Usage Pattern:**
```java
// In McapConnectorFactory
FileAccessor accessor = FileAccessorFactory.create(catalogConfig);
return new McapConnector(accessor);
```

---

### CompositeFileAccessor.java

**Location:** `src/main/java/io/trino/plugin/mcap/CompositeFileAccessor.java`

**Purpose:** Routes file access to Local or S3 based on URI scheme.

**Key Responsibilities:**
- Routes `s3://` URIs to S3FileAccessor
- Routes local paths and `file://` URIs to LocalFileAccessor
- Throws McapException if S3 requested but not configured

**URI Routing:**
- `s3://bucket/key` → S3FileAccessor
- `/path/to/file` → LocalFileAccessor
- `file:///path/to/file` → LocalFileAccessor

**Usage Pattern:**
```java
CompositeFileAccessor accessor = new CompositeFileAccessor(localAccessor, s3Accessor);

// Routes to S3
accessor.openFile("s3://bucket/file.mcap");

// Routes to Local
accessor.openFile("/path/to/file.mcap");
```

---

### LocalFileAccessor.java

**Location:** `src/main/java/io/trino/plugin/mcap/LocalFileAccessor.java`

**Purpose:** Implementation of `FileAccessor` for local filesystem access. Handles file:// URIs and path normalization.

**Key Responsibilities:**
- Opens local files as InputStreams
- Returns file sizes using `Files.size()`
- Validates file existence and readability
- Normalizes paths (removes file:// prefix)

**Key Methods:**
- `openFile(String path)` - Opens FileInputStream with validation
- `getFileSize(String path)` - Returns file size in bytes
- `exists(String path)` - Checks file existence
- `normalizePath(String path)` (private) - Removes file:// prefix

**Error Handling:**
- Throws `McapException` for:
  - File not found
  - Not a regular file
  - Access denied
  - Invalid paths

**Usage Pattern:**
```java
FileAccessor accessor = new LocalFileAccessor();

// Supports multiple path formats
InputStream is1 = accessor.openFile("/path/to/file.mcap");
InputStream is2 = accessor.openFile("file:///path/to/file.mcap");
InputStream is3 = accessor.openFile("file:/path/to/file.mcap");

long size = accessor.getFileSize("/path/to/file.mcap");
```

---

### S3FileAccessor.java

**Location:** `src/main/java/io/trino/plugin/mcap/S3FileAccessor.java`

**Purpose:** Implementation of `FileAccessor` for S3-compatible storage (AWS S3, MinIO).

**Key Responsibilities:**
- Opens S3 objects as InputStreams using GetObject
- Returns object sizes using HeadObject
- Validates object existence using HeadObject
- Parses S3 URIs to extract bucket and key

**Key Methods:**
- `openFile(String path)` - Returns ResponseInputStream from S3
- `getFileSize(String path)` - Returns contentLength from HeadObject
- `exists(String path)` - Returns true if HeadObject succeeds
- `parseS3Uri(String uri)` - Extracts bucket and key from `s3://bucket/key`

**S3 Client Configuration:**
- Supports custom endpoints (for MinIO)
- Supports path-style access (required for MinIO)
- Supports static credentials or default credential chain

**Error Handling:**
- Throws `McapException` for:
  - NoSuchKeyException (file not found)
  - S3Exception (authentication, access denied)
  - Invalid S3 URI format

**Usage Pattern:**
```java
S3FileAccessorConfig config = S3FileAccessorConfig.fromConfig(catalogConfig).orElseThrow();
S3FileAccessor accessor = new S3FileAccessor(config);

InputStream stream = accessor.openFile("s3://my-bucket/path/to/file.mcap");
long size = accessor.getFileSize("s3://my-bucket/path/to/file.mcap");
boolean exists = accessor.exists("s3://my-bucket/path/to/file.mcap");
```

---

### S3FileAccessorConfig.java

**Location:** `src/main/java/io/trino/plugin/mcap/S3FileAccessorConfig.java`

**Purpose:** Configuration holder for S3 connection settings. Parsed from catalog properties.

**Configuration Properties:**
| Property | Description | Default |
|----------|-------------|---------|
| `mcap.s3.endpoint` | S3 endpoint URL | (required) |
| `mcap.s3.region` | AWS region | us-east-1 |
| `mcap.s3.access-key` | Access key ID | (optional) |
| `mcap.s3.secret-key` | Secret access key | (optional) |
| `mcap.s3.path-style-access` | Use path-style URLs | false |

**Key Methods:**
- `fromConfig(Map<String, String>)` - Creates config from catalog properties, returns empty Optional if endpoint not set
- `hasCredentials()` - Returns true if explicit credentials are configured
- Getters for all properties

**Usage Pattern:**
```java
Map<String, String> catalogConfig = Map.of(
    "mcap.s3.endpoint", "http://minio:9000",
    "mcap.s3.access-key", "minioadmin",
    "mcap.s3.secret-key", "minioadmin",
    "mcap.s3.path-style-access", "true"
);

Optional<S3FileAccessorConfig> config = S3FileAccessorConfig.fromConfig(catalogConfig);
```

---

## Table Function Implementation

### McapMetadataFunction.java

**Location:** `src/main/java/io/trino/plugin/mcap/McapMetadataFunction.java`

**Purpose:** Table function that provides SQL access to MCAP metadata via `mcap_metadata(filepath(...))`. Defines the function signature and output schema.

**Key Responsibilities:**
- Extends `AbstractConnectorTableFunction`
- Defines function name: "system.mcap_metadata"
- Declares input argument: PATH (VARCHAR)
- Defines output schema with complex types (ARRAY, ROW, MAP)
- Creates `McapMetadataFunctionHandle` during analysis

**Output Schema:**
```sql
ROW(
  file_path VARCHAR,
  file_size_bytes BIGINT,
  message_count BIGINT,
  start_time_ns BIGINT,
  end_time_ns BIGINT,
  channels ARRAY(ROW(
    channel_id BIGINT,
    topic VARCHAR,
    message_encoding VARCHAR,
    schema_id BIGINT,
    schema_name VARCHAR
  )),
  metadata MAP(VARCHAR, MAP(VARCHAR, VARCHAR))
)
```

**Key Methods:**
- Constructor - Defines function signature with `ScalarArgumentSpecification`
- `analyze()` - Extracts PATH argument, builds output descriptor, creates handle
  - Parameters: `ConnectorSession`, `ConnectorTransactionHandle`, `Map<String, Argument>`, `ConnectorAccessControl`
  - Returns: `TableFunctionAnalysis` with handle and return type

**Type Construction:**
```java
// Complex nested types
RowType channelType = RowType.from(ImmutableList.of(...));
ArrayType channelsType = new ArrayType(channelType);
MapType innerMapType = new MapType(VARCHAR, VARCHAR, typeOperators);
MapType metadataType = new MapType(VARCHAR, innerMapType, typeOperators);
```

**Dependencies:**
- Uses: `FileAccessor`
- Creates: `McapMetadataFunctionHandle`

**Usage Pattern:**
```sql
-- SQL query
SELECT * FROM TABLE(mcap_metadata(PATH => '/path/to/file.mcap'));

-- Results in:
-- 1. analyze() called with PATH argument
-- 2. Returns TableFunctionAnalysis with McapMetadataFunctionHandle
-- 3. Trino creates splits and processors
```

---

### McapMetadataFunctionHandle.java

**Location:** `src/main/java/io/trino/plugin/mcap/McapMetadataFunctionHandle.java`

**Purpose:** Serializable handle carrying state between table function analysis and execution. Contains the file path to process.

**Key Responsibilities:**
- Implements `ConnectorTableFunctionHandle`
- JSON serialization via Jackson annotations
- Immutable state carrier
- Used to create splits and processors

**Key Fields:**
- `path` (String) - File path to read

**Key Methods:**
- Constructor with `@JsonCreator` and `@JsonProperty`
- `getPath()` - Returns file path
- `equals()`, `hashCode()`, `toString()` overrides

**Lifecycle:**
```mermaid
sequenceDiagram
    participant SQL as SQL Query
    participant Function as McapMetadataFunction
    participant Handle as McapMetadataFunctionHandle
    participant Split as McapMetadataFunctionSplit
    participant Processor as McapMetadataFunctionProcessor
    
    SQL->>Function: analyze(PATH => '/file.mcap')
    Function->>Handle: new Handle('/file.mcap')
    Function-->>SQL: TableFunctionAnalysis(handle)
    SQL->>Split: Create split from handle
    Split->>Processor: Process split
    Processor-->>SQL: Result rows
```

**Usage Pattern:**
```java
// Created during analysis
McapMetadataFunctionHandle handle = new McapMetadataFunctionHandle(path);

// Later used to create splits
String path = handle.getPath();
ConnectorSplit split = new McapMetadataFunctionSplit(path);
```

---

### McapMetadataFunctionSplit.java

**Location:** `src/main/java/io/trino/plugin/mcap/McapMetadataFunctionSplit.java`

**Purpose:** Represents a unit of work for the table function. In this implementation, one split per file (no parallelization within a single file).

**Key Responsibilities:**
- Implements `ConnectorSplit`
- JSON serialization support
- Contains file path to process
- Trino uses splits for work distribution

**Key Fields:**
- `path` (String) - File path to read

**Key Methods:**
- Constructor with Jackson annotations
- `getPath()` - Returns file path
- `equals()`, `hashCode()`, `toString()` overrides

**Design Note:**
- Does NOT override `isRemotelyAccessible()` - method removed in Trino 479 (PR #27063)
- Does NOT override `getInfo()` - method doesn't exist in Trino 479
- Splits are not currently parallelized (one split = entire file)

**Usage Pattern:**
```java
// Split source creates splits
ConnectorSplit split = new McapMetadataFunctionSplit(path);

// Split manager distributes to workers
// Processor reads entire file in one split
```

---

### McapMetadataFunctionSplitSource.java

**Location:** `src/main/java/io/trino/plugin/mcap/McapMetadataFunctionSplitSource.java`

**Purpose:** Provides splits for the table function. Currently returns a single split per file path.

**Key Responsibilities:**
- Implements `ConnectorSplitSource`
- Returns one `McapMetadataFunctionSplit` per invocation
- Marks itself finished after returning the split
- Non-blocking implementation using `CompletableFuture`

**Key Fields:**
- `path` (String) - File path to create split for
- `finished` (boolean) - Tracks whether split has been returned

**Key Methods:**
- `getNextBatch(int maxSize)` - Returns split or empty batch if finished
- `isFinished()` - Returns finished status
- `close()` - No resources to clean up

**State Machine:**
```mermaid
stateDiagram-v2
    [*] --> NotFinished: new SplitSource(path)
    NotFinished --> Finished: getNextBatch() returns split
    Finished --> [*]: close()
    
    note right of NotFinished
        finished = false
        Returns 1 split
    end note
    
    note right of Finished
        finished = true
        Returns empty batch
    end note
```

**Usage Pattern:**
```java
SplitSource source = new McapMetadataFunctionSplitSource(path);

// First call returns split
CompletableFuture<ConnectorSplitBatch> batch1 = source.getNextBatch(100);
// batch1 contains [McapMetadataFunctionSplit(path)]

// Second call returns empty
CompletableFuture<ConnectorSplitBatch> batch2 = source.getNextBatch(100);
// batch2 contains []
```

---

### McapMetadataFunctionProcessor.java

**Location:** `src/main/java/io/trino/plugin/mcap/McapMetadataFunctionProcessor.java`

**Purpose:** Processes splits and produces Trino Pages containing query results. This is where MCAP files are read and converted to SQL rows.

**Key Responsibilities:**
- Implements `TableFunctionSplitProcessor`
- Reads MCAP files using `McapReader`
- Converts `McapMetadata` to Trino `Page` objects
- Builds complex nested types (ARRAY<ROW>, MAP<VARCHAR, MAP<VARCHAR, VARCHAR>>)
- Handles errors and converts to `McapException`

**Key Fields:**
- `session` (ConnectorSession) - Query session
- `fileAccessor` (FileAccessor) - File I/O abstraction
- `path` (String) - File path to process
- `outputTypes` (List<Type>) - Expected output column types
- `finished` (boolean) - Tracks processing state

**Key Methods:**
- `process()` - Main processing method
  - Opens file, reads metadata, builds page
  - Returns `TableFunctionProcessorState.Processed.produced(page)` or `FINISHED`
- `buildPage(McapMetadata)` (private) - Converts metadata to Page
- `writeChannelsArray(BlockBuilder, List<Channel>)` (private) - Writes ARRAY<ROW<...>>
- `writeMetadataMap(BlockBuilder, Map)` (private) - Writes MAP<VARCHAR, MAP<VARCHAR, VARCHAR>>

**Processing Flow:**
```mermaid
sequenceDiagram
    participant Trino
    participant Processor as McapMetadataFunctionProcessor
    participant FileAccessor
    participant Reader as McapReader
    participant Metadata as McapMetadata
    
    Trino->>Processor: process()
    Processor->>FileAccessor: getFileSize(path)
    FileAccessor-->>Processor: size
    Processor->>FileAccessor: openFile(path)
    FileAccessor-->>Processor: InputStream
    Processor->>Reader: new McapReader(stream, size)
    Processor->>Reader: readMetadata(path)
    Reader-->>Processor: McapMetadata
    Processor->>Processor: buildPage(metadata)
    Note over Processor: Build 7 columns:<br/>- Simple: VARCHAR, BIGINT<br/>- Complex: ARRAY, MAP
    Processor-->>Trino: Processed.produced(page)
    Trino->>Processor: process()
    Processor-->>Trino: FINISHED
```

**Page Building Details:**

The processor builds a Trino Page with 7 columns:

1. **file_path** (VARCHAR) - Simple string write
2. **file_size_bytes** (BIGINT) - Simple long write
3. **message_count** (BIGINT) - Simple long write
4. **start_time_ns** (BIGINT) - Simple long write
5. **end_time_ns** (BIGINT) - Simple long write
6. **channels** (ARRAY<ROW<...>>) - Complex nested structure
7. **metadata** (MAP<VARCHAR, MAP<VARCHAR, VARCHAR>>) - Nested map

**Complex Type Building:**

```java
// ARRAY<ROW<...>> for channels
((ArrayBlockBuilder) arrayBuilder).buildEntry(elementBuilder -> {
    for (Channel channel : channels) {
        RowBlockBuilder rowBuilder = (RowBlockBuilder) elementBuilder;
        rowBuilder.buildEntry(fieldBuilders -> {
            BIGINT.writeLong(fieldBuilders.get(0), channel.getChannelId());
            VARCHAR.writeSlice(fieldBuilders.get(1), Slices.utf8Slice(channel.getTopic()));
            // ... more fields
        });
    }
});

// MAP<VARCHAR, MAP<VARCHAR, VARCHAR>> for metadata
((MapBlockBuilder) mapBuilder).buildEntry((keyBuilder, valueBuilder) -> {
    for (Map.Entry<String, Map<String, String>> outerEntry : metadata.entrySet()) {
        VARCHAR.writeSlice(keyBuilder, Slices.utf8Slice(outerEntry.getKey()));
        ((MapBlockBuilder) valueBuilder).buildEntry((innerKeyBuilder, innerValueBuilder) -> {
            for (Map.Entry<String, String> innerEntry : outerEntry.getValue().entrySet()) {
                VARCHAR.writeSlice(innerKeyBuilder, Slices.utf8Slice(innerEntry.getKey()));
                VARCHAR.writeSlice(innerValueBuilder, Slices.utf8Slice(innerEntry.getValue()));
            }
        });
    }
});
```

**Dependencies:**
- Uses: `FileAccessor`, `McapReader`, `McapMetadata`, `Channel`
- Creates: Trino `Page`, `BlockBuilder` implementations

---

### McapReader.java

**Location:** `src/main/java/io/trino/plugin/mcap/McapReader.java`

**Purpose:** Custom binary parser for MCAP file format. Extracts metadata, channels, and statistics without deserializing message payloads.

**Key Responsibilities:**
- Parses MCAP binary format (little-endian)
- Validates magic bytes (0x89 'M' 'C' 'A' 'P' '0' '\r' '\n')
- Reads record opcodes and lengths
- Processes schemas, channels, metadata, and statistics
- Handles length-prefixed strings and maps
- Builds `McapMetadata` from parsed data

**MCAP Format Overview:**
```
[Magic: 8 bytes]
[Records...]
  [Opcode: 1 byte]
  [Length: 8 bytes, little-endian]
  [Data: Length bytes]
[Footer: Magic + CRC]
```

**Supported Opcodes:**
- `OP_HEADER` (0x01) - File header
- `OP_SCHEMA` (0x03) - Schema definition
- `OP_CHANNEL` (0x04) - Channel definition
- `OP_METADATA` (0x0C) - Metadata record
- `OP_STATISTICS` (0x0B) - File statistics (message counts, timestamps)
- `OP_DATA_END` (0x0F) - End of data section (continue reading!)
- `OP_FOOTER` (0x02) - File footer

**Key Fields:**
- `inputStream` (InputStream) - File input stream
- `fileSize` (long) - Total file size
- `schemas` (Map<Integer, Schema>) - Schema cache
- `channels` (Map<Integer, Channel>) - Channel cache
- `metadata` (Map<String, Map<String, String>>) - Parsed metadata
- `messageCount`, `startTimeNs`, `endTimeNs` - Statistics

**Key Methods:**
- `readMetadata(String filePath)` - Main entry point, returns `McapMetadata`
- `readRecord()` (private) - Reads opcode + length + data
- `processSchema(byte[] data)` (private) - Parses schema record
- `processChannel(byte[] data)` (private) - Parses channel record
- `processMetadata(byte[] data)` (private) - Parses metadata record
- `processStatistics(byte[] data)` (private) - Parses statistics record
- `readString(ByteBuffer)` (private) - Reads length-prefixed UTF-8 string
- `readMetadataMap(ByteBuffer)` (private) - Reads length-prefixed map

**Critical Implementation Details:**

1. **Magic Byte Validation:**
```java
byte[] magic = new byte[8];
inputStream.read(magic);
if (!isValidMagic(magic)) {
    throw new McapException("Invalid MCAP file: incorrect magic bytes");
}
```

2. **Record Reading:**
```java
// Little-endian format
byte opcode = (byte) inputStream.read();
byte[] lengthBytes = new byte[8];
inputStream.read(lengthBytes);
long recordLength = ByteBuffer.wrap(lengthBytes)
    .order(ByteOrder.LITTLE_ENDIAN)
    .getLong();
```

3. **Length-Prefixed Strings:**
```java
int length = buffer.getInt();  // 4 bytes, little-endian
byte[] bytes = new byte[length];
buffer.get(bytes);
return new String(bytes, StandardCharsets.UTF_8);
```

4. **Length-Prefixed Maps (NOT count-prefixed):**
```java
// CRITICAL: Maps are length-prefixed, not count-prefixed!
int mapLength = buffer.getInt();  // Total bytes, not entry count
int endPosition = startPosition + mapLength;

while (buffer.position() < endPosition) {
    String key = readString(buffer);
    String value = readString(buffer);
    map.put(key, value);
}
```

5. **Summary Section After DATA_END:**
```java
case OP_DATA_END:
    // DO NOT return here! Summary section follows.
    break;  // Continue reading
```

**Parsing Workflow:**
```mermaid
flowchart TD
    Start[Start] --> ValidateMagic{Valid Magic?}
    ValidateMagic -->|No| Error[Throw McapException]
    ValidateMagic -->|Yes| ReadRecord[Read Next Record]
    
    ReadRecord --> CheckOpcode{Opcode?}
    
    CheckOpcode -->|SCHEMA| ProcessSchema[Process Schema<br/>Store in schemas map]
    CheckOpcode -->|CHANNEL| ProcessChannel[Process Channel<br/>Lookup schema name<br/>Store in channels map]
    CheckOpcode -->|METADATA| ProcessMetadata[Process Metadata<br/>Store in metadata map]
    CheckOpcode -->|STATISTICS| ProcessStats[Process Statistics<br/>Extract counts, timestamps]
    CheckOpcode -->|DATA_END| DataEnd[Mark data section end<br/>Continue reading]
    CheckOpcode -->|FOOTER| BuildResult[Build McapMetadata]
    CheckOpcode -->|Other| Skip[Skip record]
    
    ProcessSchema --> ReadRecord
    ProcessChannel --> ReadRecord
    ProcessMetadata --> ReadRecord
    ProcessStats --> ReadRecord
    DataEnd --> ReadRecord
    Skip --> ReadRecord
    
    BuildResult --> Return[Return McapMetadata]
    Return --> End[End]
    
    ReadRecord -->|EOF| BuildResult
```

**Inner Classes:**
- `Record` - Holds opcode + data bytes
- `Schema` - Temporary schema storage (id, name, encoding, data)

**Dependencies:**
- Uses: `FileAccessor` (indirectly via InputStream)
- Creates: `McapMetadata`, `Channel`
- Throws: `McapException` on parsing errors

**Usage Pattern:**
```java
FileAccessor accessor = new LocalFileAccessor();
long fileSize = accessor.getFileSize(path);
InputStream inputStream = accessor.openFile(path);

McapReader reader = new McapReader(inputStream, fileSize);
McapMetadata metadata = reader.readMetadata(path);

System.out.println("Channels: " + metadata.getChannels().size());
System.out.println("Messages: " + metadata.getMessageCount());
```

---

## Class Relationships

### Dependency Graph

```mermaid
graph LR
    subgraph "Layer 1: Entry Point"
        McapPlugin
    end
    
    subgraph "Layer 2: Factory"
        McapConnectorFactory
        LocalFileAccessor
    end
    
    subgraph "Layer 3: Connector Core"
        McapConnector
        McapTransactionHandle
        McapMetadataFunction
    end
    
    subgraph "Layer 4: Execution"
        McapMetadataFunctionHandle
        McapMetadataFunctionSplitSource
        McapMetadataFunctionSplit
        McapMetadataFunctionProcessor
    end
    
    subgraph "Layer 5: Data Processing"
        McapReader
        FileAccessor
    end
    
    subgraph "Layer 6: Data Model"
        McapMetadata
        Channel
        McapException
    end
    
    McapPlugin --> McapConnectorFactory
    McapConnectorFactory --> McapConnector
    McapConnectorFactory --> LocalFileAccessor
    
    McapConnector --> McapTransactionHandle
    McapConnector --> McapMetadataFunction
    McapConnector --> McapMetadataFunctionSplitSource
    McapConnector --> McapMetadataFunctionProcessor
    
    McapMetadataFunction --> McapMetadataFunctionHandle
    McapMetadataFunction --> FileAccessor
    
    McapMetadataFunctionSplitSource --> McapMetadataFunctionSplit
    
    McapMetadataFunctionProcessor --> FileAccessor
    McapMetadataFunctionProcessor --> McapReader
    McapMetadataFunctionProcessor --> McapMetadata
    
    McapReader --> FileAccessor
    McapReader --> McapMetadata
    McapReader --> Channel
    McapReader --> McapException
    
    LocalFileAccessor -.implements.-> FileAccessor
    LocalFileAccessor --> McapException
    
    McapMetadata --> Channel
```

### Query Execution Flow

```mermaid
sequenceDiagram
    participant User as SQL Client
    participant Trino as Trino Engine
    participant Function as McapMetadataFunction
    participant Connector as McapConnector
    participant SplitSource as McapMetadataFunctionSplitSource
    participant Processor as McapMetadataFunctionProcessor
    participant Reader as McapReader
    participant File as Local Filesystem
    
    User->>Trino: SELECT * FROM TABLE(mcap_metadata(PATH => '/file.mcap'))
    
    Note over Trino,Function: Analysis Phase
    Trino->>Function: analyze(session, transaction, arguments, accessControl)
    Function->>Function: Extract PATH argument
    Function->>Function: Define output schema (7 columns)
    Function->>Function: Create McapMetadataFunctionHandle
    Function-->>Trino: TableFunctionAnalysis(handle, returnedType)
    
    Note over Trino,Connector: Split Generation Phase
    Trino->>Connector: getSplitManager()
    Connector-->>Trino: McapSplitManager
    Trino->>Connector: getSplits(transaction, session, handle, ...)
    Connector->>SplitSource: new McapMetadataFunctionSplitSource(path)
    Connector-->>Trino: SplitSource
    Trino->>SplitSource: getNextBatch(maxSize)
    SplitSource->>SplitSource: Create McapMetadataFunctionSplit(path)
    SplitSource-->>Trino: ConnectorSplitBatch([split])
    
    Note over Trino,Processor: Execution Phase
    Trino->>Connector: getTableFunctionSplitProcessor(session, handle, split, outputTypes)
    Connector->>Processor: new McapMetadataFunctionProcessor(session, fileAccessor, path, outputTypes)
    Connector-->>Trino: Processor
    
    Trino->>Processor: process()
    Processor->>File: getFileSize(path)
    File-->>Processor: size
    Processor->>File: openFile(path)
    File-->>Processor: InputStream
    Processor->>Reader: new McapReader(stream, size)
    Processor->>Reader: readMetadata(path)
    
    Note over Reader,File: MCAP Parsing
    Reader->>File: Read magic bytes
    loop For each record
        Reader->>File: Read opcode + length + data
        Reader->>Reader: Process record (schema/channel/metadata/statistics)
    end
    Reader->>Reader: Build McapMetadata
    Reader-->>Processor: McapMetadata
    
    Processor->>Processor: buildPage(metadata)
    Note over Processor: Build 7 columns:<br/>- Simple types (VARCHAR, BIGINT)<br/>- Complex types (ARRAY<ROW>, MAP)
    Processor-->>Trino: Processed.produced(page)
    
    Trino->>Processor: process()
    Processor-->>Trino: FINISHED
    
    Note over Trino,User: Result Rendering
    Trino-->>User: Result rows
```

### Type System Flow

```mermaid
flowchart TD
    subgraph "MCAP File"
        MCAP[MCAP Binary Format]
    end
    
    subgraph "Java Objects"
        McapMetadata[McapMetadata<br/>- filePath: String<br/>- messageCount: long<br/>- channels: List&lt;Channel&gt;<br/>- metadata: Map&lt;String, Map&lt;String, String&gt;&gt;]
        Channel[Channel<br/>- channelId: int<br/>- topic: String<br/>- schemaName: String]
    end
    
    subgraph "Trino Types"
        Descriptor[Descriptor<br/>7 fields with Type objects]
        Types[Types:<br/>- VARCHAR<br/>- BIGINT<br/>- ArrayType&lt;RowType&gt;<br/>- MapType&lt;VARCHAR, MapType&gt;]
    end
    
    subgraph "Trino Blocks"
        Builders[BlockBuilders:<br/>- VarcharBlockBuilder<br/>- LongBlockBuilder<br/>- ArrayBlockBuilder<br/>- MapBlockBuilder]
        Page[Page<br/>7 blocks, 1 row]
    end
    
    subgraph "SQL Result"
        ResultSet[SQL ResultSet<br/>7 columns]
    end
    
    MCAP -->|McapReader| McapMetadata
    McapMetadata -->|contains| Channel
    
    McapMetadata -->|analyzed by| Descriptor
    Descriptor -->|uses| Types
    
    Types -->|create| Builders
    McapMetadata -->|written to| Builders
    Channel -->|written to| Builders
    Builders -->|build| Page
    
    Page -->|rendered as| ResultSet
```

---

## Summary

The Trino MCAP connector follows a clean layered architecture:

1. **Entry Point Layer** - Plugin registration with Trino
2. **Factory Layer** - Connector and accessor instantiation
3. **Connector Core** - Transaction handling, function registration
4. **Execution Layer** - Table function implementation (analyze → split → process)
5. **Data Processing Layer** - Binary parsing and file I/O
6. **Data Model Layer** - Immutable data classes and exceptions

**Key Design Patterns:**

- **Factory Pattern** - `McapConnectorFactory` creates connector instances
- **Strategy Pattern** - `FileAccessor` interface enables multiple storage backends
- **Immutable Data** - All data model classes are immutable
- **Builder Pattern** - Trino's BlockBuilder API for constructing complex types
- **State Machine** - Split source and processor track processing state

**Extension Points:**

1. Add `S3FileAccessor` implements `FileAccessor` for S3 support
2. Add `MinioFileAccessor` implements `FileAccessor` for MinIO support
3. Add message deserialization functions (future enhancement)
4. Add filtering/projection pushdown (future enhancement)
5. Add split parallelization for large files (future enhancement)

**Testing Strategy:**

- Unit tests for `McapReader` with generated test files
- Unit tests for `LocalFileAccessor` with file operations
- Integration tests using Trino's `DistributedQueryRunner` (planned)
- End-to-end SQL query tests (planned)
