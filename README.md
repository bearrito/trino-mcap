# Trino MCAP Connector

A Trino connector for querying metadata from MCAP (Modular Container for Arbitrary Protocol) files, the default bag format for ROS 2 robotics sensor logs.

## Overview

This connector enables SQL-based metadata inspection of MCAP files directly from Trino, allowing users to:
- Discover available channels/topics in MCAP files
- Understand message types and schemas
- Check file statistics before running expensive queries
- Catalog MCAP files across filesystem, S3, or MinIO storage

## Features

- **Table Function**: Query MCAP metadata using `mcap_metadata(path)` function
- **Multiple Storage Backends**: Supports local filesystem, S3, and MinIO/S3-compatible storage
- **Metadata Extraction**: Read file metadata, channel information, and statistics without deserializing messages
- **ROS 2 Compatible**: Works with ROS 2 bag files stored in MCAP format

## Installation

### Prerequisites

- Docker and `make`. The Makefile runs Maven in a JDK 25 container, so you don't need Java or Maven installed
- Trino 479 or compatible version

To build without Docker, install JDK 25 or higher (Trino 479's SPI is compiled for Java 25) and
Maven 3.6 or higher, then add `LOCAL=1` to any `make` command.

### Build

```bash
make clean package
```

This creates a plugin archive in `target/trino-mcap-1.0-SNAPSHOT.jar`.

### Deploy to Trino

1. Copy the JAR to your Trino plugin directory:
```bash
mkdir -p /path/to/trino/plugin/mcap
cp target/trino-mcap-1.0-SNAPSHOT.jar /path/to/trino/plugin/mcap/
```

2. Create a catalog configuration file at `/path/to/trino/etc/catalog/mcap.properties`:
```properties
connector.name=mcap
```

3. Restart Trino

### S3/MinIO Configuration

To enable S3 or MinIO access, add the following properties to your catalog configuration:

```properties
connector.name=mcap

# S3/MinIO endpoint (required for S3 access)
mcap.s3.endpoint=http://minio:9000

# AWS region (default: us-east-1)
mcap.s3.region=us-east-1

# Credentials (optional - uses AWS default credential chain if not specified)
mcap.s3.access-key=your-access-key
mcap.s3.secret-key=your-secret-key

# Path-style access (required for MinIO, default: false)
mcap.s3.path-style-access=true
```

#### AWS S3 Example

```properties
connector.name=mcap
mcap.s3.endpoint=https://s3.amazonaws.com
mcap.s3.region=us-west-2
# Uses IAM role or environment variables for credentials
```

#### MinIO Example

```properties
connector.name=mcap
mcap.s3.endpoint=http://minio.local:9000
mcap.s3.region=us-east-1
mcap.s3.access-key=minioadmin
mcap.s3.secret-key=minioadmin
mcap.s3.path-style-access=true
```

## Usage

### Basic Query

Query metadata from a local MCAP file:

```sql
SELECT * FROM mcap_metadata('/path/to/robot_log.mcap');
```

### Query S3 Files

```sql
SELECT * FROM mcap_metadata('s3://my-bucket/logs/robot_log.mcap');
```

### Query S3/MinIO Files

```sql
-- Query from S3 or MinIO using s3:// URI scheme
SELECT * FROM mcap_metadata('s3://my-bucket/logs/robot_log.mcap');
```

### Result Schema

The `mcap_metadata` function returns the following columns:

| Column | Type | Description |
|--------|------|-------------|
| `file_path` | VARCHAR | Full path to the MCAP file |
| `file_size_bytes` | BIGINT | Size of the file in bytes |
| `message_count` | BIGINT | Total number of messages in the file |
| `start_time_ns` | BIGINT | Earliest message timestamp (nanoseconds) |
| `end_time_ns` | BIGINT | Latest message timestamp (nanoseconds) |
| `channels` | ARRAY(ROW) | Array of channel information |
| `metadata` | MAP(VARCHAR, MAP(VARCHAR, VARCHAR)) | Custom metadata key-value pairs |

### Channel Information

Each channel in the `channels` array contains:

- `channel_id`: Unique channel identifier (BIGINT)
- `topic`: ROS 2 topic name (VARCHAR)
- `message_encoding`: Encoding format, e.g., "cdr", "json" (VARCHAR)
- `schema_id`: Schema identifier (BIGINT)
- `schema_name`: Schema/message type name (VARCHAR)

### Example Queries

#### List all channels in a file

```sql
SELECT 
    file_path,
    channel.topic,
    channel.schema_name,
    channel.message_encoding
FROM mcap_metadata('/data/robot_log.mcap')
CROSS JOIN UNNEST(channels) AS t(channel);
```

#### Get file statistics

```sql
SELECT 
    file_path,
    file_size_bytes / 1024 / 1024 AS size_mb,
    message_count,
    (end_time_ns - start_time_ns) / 1e9 AS duration_seconds
FROM mcap_metadata('s3://bucket/logs/*.mcap');
```

#### Query custom metadata

```sql
SELECT 
    file_path,
    metadata['robot_info']['robot_id'] AS robot_id,
    metadata['session_info']['start_time'] AS session_start
FROM mcap_metadata('/data/robot_log.mcap');
```

## Limitations

Current version focuses on metadata reading only:

- **No Message Deserialization**: Does not read or decode message chunk data
- **Single File**: Each function call processes one file (pattern matching not yet supported)
- **No Predicate Pushdown**: All filtering happens after metadata is read

## Development

### Project Structure

```
src/
├── main/
│   ├── java/io/trino/plugin/mcap/
│   │   ├── McapPlugin.java                 # Plugin entry point
│   │   ├── McapConnector.java              # Connector implementation
│   │   ├── McapMetadataFunction.java       # Table function
│   │   ├── McapReader.java                 # MCAP file parser
│   │   ├── McapMetadata.java               # Data model
│   │   ├── Channel.java                    # Channel data model
│   │   ├── FileAccessor.java               # File access interface
│   │   ├── LocalFileAccessor.java          # Local filesystem implementation
│   │   ├── S3FileAccessor.java             # S3/MinIO implementation
│   │   ├── S3FileAccessorConfig.java       # S3 configuration
│   │   ├── CompositeFileAccessor.java      # Routes to Local or S3
│   │   └── FileAccessorFactory.java        # Creates accessors from config
│   └── resources/
│       └── META-INF/services/
│           └── io.trino.spi.Plugin
├── test/
│   ├── java/io/trino/plugin/mcap/
│   │   ├── TestMcapReader.java
│   │   └── TestLocalFileAccessor.java
│   └── resources/mcap/
│       ├── minimal.mcap
│       ├── metadata-only.mcap
│       ├── single-channel.mcap
│       └── multi-channel.mcap
└── scripts/
    └── generate_test_mcap_files.py
```

### Running Tests

```bash
make test-unit         # no Docker access needed by the tests themselves
make test-integration  # starts Trino and MinIO containers
make test              # everything
```

The integration targets give the build container access to your Docker socket so that
Testcontainers can start Trino and MinIO. The other targets don't.

### Generating Test MCAP Files

Test files are generated using Python's MCAP library:

```bash
pip install mcap
python scripts/generate_test_mcap_files.py
```

Test files are checked into the repository at `src/test/resources/mcap/`.

## Future Enhancements

Planned features for future versions:

- **Message Deserialization**: Read and query message chunk data
- **ROS 2 Schema Support**: Automatic schema mapping for ROS 2 message types
- **Pattern Matching**: Support for wildcards like `*.mcap`
- **Predicate Pushdown**: Filter files by timestamp/channel before reading
- **Catalog Integration**: Automatic MCAP file discovery

## Contributing

Contributions are welcome! Please follow the OpenSpec methodology documented in `openspec/`.

To propose a new feature:

1. Review `openspec/project.md` for project conventions
2. Create a change proposal in `openspec/changes/`
3. Follow the validation workflow with `openspec validate --strict`

## License

[Specify your license here]

## Related Projects

- **Trino**: https://trino.io/
- **MCAP**: https://mcap.dev/
- **ROS 2**: https://docs.ros.org/
- **Foxglove**: https://foxglove.dev/

## References

- [Trino Connector Development Guide](https://trino.io/docs/current/develop/connectors.html)
- [MCAP Format Specification](https://mcap.dev/spec)
- [ROS 2 Documentation](https://docs.ros.org/en/rolling/)
