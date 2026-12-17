# Trino MCAP Connector

A Trino connector for querying metadata from MCAP (Modular Container for Arbitrary Protocol) files, the default bag format for ROS 2 robotics sensor logs.

## Overview

This connector enables SQL-based metadata inspection of MCAP files directly from Trino, allowing users to:
- Discover available channels/topics in MCAP files
- Understand message types and schemas
- Check file statistics before running expensive queries
- Catalog MCAP files across local, S3 and Google Cloud Storage

## Features

- **Table Function**: Query MCAP metadata with the `system.mcap_metadata(PATH => ...)` table function
- **Multiple Storage Backends**: Supports local files, S3, S3-compatible storage and Google Cloud Storage through Trino's filesystem layer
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

This creates the plugin directory `target/trino-mcap-plugin/`, containing the connector and its dependencies.

### Deploy to Trino

1. Copy the plugin directory into your Trino installation, on every node:
```bash
cp -r target/trino-mcap-plugin /path/to/trino/plugin/mcap
```

2. Create a catalog configuration file at `/path/to/trino/etc/catalog/mcap.properties`, enabling the
   storage you want to read from (see below):
```properties
connector.name=mcap
fs.native-local.enabled=true
local.location=/data/mcap
```

3. Restart Trino

### Storage Configuration

The connector reads files through Trino's own filesystem support, so it uses the same properties as
Trino's other connectors. No storage is enabled by default.

#### Local files

```properties
connector.name=mcap
fs.native-local.enabled=true
local.location=/data/mcap
```

Only files under `local.location` can be read, and they must be available on every Trino node. Symbolic
links inside it are followed only if they lead to somewhere else inside it. That check happens before the
file is opened, so `local.location` must not be writable by untrusted users. Set `local.location=/` to
allow any file the Trino process can read.

#### S3

```properties
connector.name=mcap
fs.native-s3.enabled=true
s3.region=us-west-2
# Uses the AWS default credential chain unless you set these:
# s3.aws-access-key=...
# s3.aws-secret-key=...
```

For other S3-compatible storage, also set the endpoint and, usually, path-style access:

```properties
s3.endpoint=http://storage.example.com:9000
s3.path-style-access=true
```

See Trino's [S3 documentation](https://trino.io/docs/current/object-storage/file-system-s3.html) for
all properties.

#### Google Cloud Storage

With a service account key:

```properties
connector.name=mcap
fs.native-gcs.enabled=true
gcs.json-key-file-path=/etc/trino/gcs-key.json
```

`SERVICE_ACCOUNT` is the default `gcs.auth-type` and needs `gcs.json-key-file-path` or
`gcs.json-key`. To use Application Default Credentials instead (for example Workload Identity on GKE),
set `gcs.auth-type=APPLICATION_DEFAULT`. If Trino finds no credentials that way, it sends requests
without credentials, which only works for public buckets. See Trino's
[GCS documentation](https://trino.io/docs/current/object-storage/file-system-gcs.html) for all
properties.

Azure (`fs.native-azure.enabled`) is available the same way, but isn't covered by this project's tests.

#### Upgrading from `mcap.s3.*`

The `mcap.s3.*` properties were removed, and a catalog that still has them won't load. Local files
also need to be enabled now.

| Old | New |
|---|---|
| (none) | `fs.native-s3.enabled=true` |
| `mcap.s3.endpoint` | `s3.endpoint` (leave out for AWS) |
| `mcap.s3.region` | `s3.region` |
| `mcap.s3.access-key` | `s3.aws-access-key` |
| `mcap.s3.secret-key` | `s3.aws-secret-key` |
| `mcap.s3.path-style-access` | `s3.path-style-access` |
| (local files always readable) | `fs.native-local.enabled=true` and `local.location` |

## Usage

### Basic Query

Query metadata from a local MCAP file, with `mcap` as the session's catalog:

```sql
SELECT * FROM TABLE(system.mcap_metadata(PATH => '/data/mcap/robot_log.mcap'));
```

From another catalog, qualify the function: `TABLE(mcap.system.mcap_metadata(PATH => '...'))`.

### Query S3 or GCS Files

```sql
SELECT * FROM TABLE(system.mcap_metadata(PATH => 's3://my-bucket/logs/robot_log.mcap'));
SELECT * FROM TABLE(system.mcap_metadata(PATH => 'gs://my-bucket/logs/robot_log.mcap'));
```

### Paths

| Path | Reads |
|---|---|
| `/data/mcap/x.mcap` or `file:///data/mcap/x.mcap` | That file on the Trino server. It must be under `local.location` |
| `local:///x.mcap` | `x.mcap` inside `local.location` |
| `s3://bucket/x.mcap` | An S3 object |
| `gs://bucket/x.mcap` | A GCS object |

Relative paths are not supported.

### Result Schema

The `mcap_metadata` function returns the following columns:

| Column | Type | Description |
|--------|------|-------------|
| `file_path` | VARCHAR | Full path to the MCAP file |
| `file_size_bytes` | BIGINT | Size of the file in bytes |
| `message_count` | BIGINT | Total number of messages in the file, or NULL if the file has no statistics |
| `start_time_ns` | BIGINT | Earliest message timestamp (nanoseconds), or NULL if the file has no statistics |
| `end_time_ns` | BIGINT | Latest message timestamp (nanoseconds), or NULL if the file has no statistics |
| `channels` | ARRAY(ROW) | Array of channel information |
| `metadata` | MAP(VARCHAR, MAP(VARCHAR, VARCHAR)) | Custom metadata key-value pairs |

### Channel Information

Each channel in the `channels` array contains:

- `channel_id`: Unique channel identifier (BIGINT)
- `topic`: ROS 2 topic name (VARCHAR)
- `message_encoding`: Encoding format, e.g., "cdr", "json" (VARCHAR)
- `schema_id`: Schema identifier (BIGINT)
- `schema_name`: Schema/message type name (VARCHAR)
- `metadata`: The channel's own key/value metadata (MAP(VARCHAR, VARCHAR))

### Example Queries

#### List all channels in a file

```sql
SELECT
    file_path,
    c.topic,
    c.schema_name,
    c.message_encoding
FROM TABLE(system.mcap_metadata(PATH => '/data/mcap/robot_log.mcap'))
CROSS JOIN UNNEST(channels) AS c(channel_id, topic, message_encoding, schema_id, schema_name, channel_metadata);
```

#### Get file statistics

```sql
SELECT
    file_path,
    file_size_bytes / 1024 / 1024 AS size_mb,
    message_count,
    (end_time_ns - start_time_ns) / 1e9 AS duration_seconds
FROM TABLE(system.mcap_metadata(PATH => 's3://bucket/logs/robot_log.mcap'));
```

#### Query custom metadata

```sql
SELECT
    file_path,
    element_at(element_at(metadata, 'robot_info'), 'robot_id') AS robot_id,
    element_at(element_at(metadata, 'session_info'), 'start_time') AS session_start
FROM TABLE(system.mcap_metadata(PATH => '/data/mcap/robot_log.mcap'));
```

`element_at` returns NULL for a missing key, where `metadata['robot_info']` would fail the query.

## Limitations

Current version focuses on metadata reading only:

- **No Message Deserialization**: Does not read or decode message chunk data
- **Single File**: Each function call reads one file; wildcards such as `*.mcap` are not supported
- **No Predicate Pushdown**: All filtering happens after metadata is read

## Development

### Project Structure

The connector's classes are in `src/main/java/io/trino/plugin/mcap/`, its tests in
`src/test/java/io/trino/plugin/mcap/`, and the MCAP test fixtures in `src/test/resources/mcap/`.
[ARCHITECTURE.md](ARCHITECTURE.md) describes each class, how a query is executed and how files are read.

### Running Tests

```bash
make test-unit         # no Docker access needed by the tests themselves
make test-integration  # builds the plugin, then runs TestMcapQueriesIT against Trino, S3Mock and fake-gcs-server
make test              # everything
```

The integration targets give the build container access to your Docker socket so that
Testcontainers can start Trino and the storage emulators. The other targets don't. The tests never
use real cloud storage.

### Generating Test MCAP Files

Test files are generated using Python's MCAP library:

```bash
pip install mcap
python scripts/generate_test_mcap_files.py
```

Test files are checked into the repository at `src/test/resources/mcap/`.

## Future Enhancements

Possible next steps include reading message data and selecting several files with a pattern.

## Contributing

Contributions are welcome. Run `make test-unit` and `make test-integration` before sending a change.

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
