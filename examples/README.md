# Trino MCAP Connector Examples

This directory contains example SQL queries demonstrating how to use the Trino MCAP connector to query MCAP files.

## Prerequisites

### 1. Docker (Required)

Docker is required to run Trino. Install Docker Desktop:
- **macOS/Windows**: [Docker Desktop](https://www.docker.com/products/docker-desktop)
- **Linux**: [Docker Engine](https://docs.docker.com/engine/install/)

### 2. Trino with MCAP Connector

You have two options to run Trino with the MCAP connector:

#### Option A: Using Docker Compose (Recommended)

Create a `docker-compose.yml` file:

```yaml
version: '3.8'
services:
  trino:
    image: trinodb/trino:479
    ports:
      - "8080:8080"
    volumes:
      # Mount the connector plugin
      - ./target/trino-mcap-plugin:/usr/lib/trino/plugin/mcap
      # Mount catalog configuration
      - ./examples/config/mcap.properties:/etc/trino/catalog/mcap.properties
      # Mount your MCAP data files
      - ./examples/data:/data/mcap:ro
```

Create `examples/config/mcap.properties`:
```properties
connector.name=mcap
fs.native-local.enabled=true
local.location=/data/mcap
```

Start Trino:
```bash
docker-compose up -d
```

#### Option B: Manual Docker Run

```bash
# Build the connector
make clean package

# Run Trino with mounted connector
docker run -d \
  --name trino-mcap \
  -p 8080:8080 \
  -v $(pwd)/target/trino-mcap-plugin:/usr/lib/trino/plugin/mcap \
  -v $(pwd)/examples/config/mcap.properties:/etc/trino/catalog/mcap.properties \
  -v $(pwd)/examples/data:/data/mcap:ro \
  trinodb/trino:479
```

### 3. Trino CLI (Optional)

Download the Trino CLI for interactive queries:

```bash
curl -o trino-cli https://repo1.maven.org/maven2/io/trino/trino-cli/479/trino-cli-479-executable.jar
chmod +x trino-cli
```

Connect to Trino:
```bash
./trino-cli --server localhost:8080 --catalog mcap --schema system
```

### 4. JDBC Client (Alternative)

You can also use any JDBC client (DBeaver, DataGrip, etc.) with these connection settings:
- **JDBC URL**: `jdbc:trino://localhost:8080/mcap/system`
- **Driver**: `io.trino.jdbc.TrinoDriver`
- **Username**: Any value (authentication disabled by default)

## Sample Data

The `examples/data/` directory contains a sample MCAP file:
- `sample.mcap` - Multi-channel MCAP file with various message types

You can add your own MCAP files to this directory to query them.

## Example Queries

All example queries are in the `queries/` subdirectory. Each file demonstrates a specific use case:

### 1. Basic Metadata Query (`01-basic-metadata.sql`)

**Purpose**: Retrieve basic information about an MCAP file.

**What it demonstrates**:
- Querying file-level metadata
- Accessing simple columns (file_path, file_size_bytes, message_count)
- Calculating derived values (duration)

**Run it**:
```bash
./trino-cli --server localhost:8080 --catalog mcap --schema system --file examples/queries/01-basic-metadata.sql
```

**Expected output**: Single row with file path, size, message count, timestamps, and duration.

### 2. Channel Analysis (`02-channel-analysis.sql`)

**Purpose**: Extract and analyze all channels (topics) from an MCAP file.

**What it demonstrates**:
- Working with ARRAY types
- Using UNNEST to convert arrays to rows
- CROSS JOIN patterns
- Accessing nested ROW fields

**Use cases**:
- List all topics in a recording
- Understand what data streams are available
- Identify message types and encodings

**Run it**:
```bash
./trino-cli --server localhost:8080 --catalog mcap --schema system --file examples/queries/02-channel-analysis.sql
```

**Expected output**: One row per channel with channel_id, topic name, encoding, and schema.

### 3. Metadata Extraction (`03-metadata-extraction.sql`)

**Purpose**: Extract custom metadata from MCAP files.

**What it demonstrates**:
- Working with nested MAP types (MAP<VARCHAR, MAP<VARCHAR, VARCHAR>>)
- Using UNNEST on maps
- Accessing nested map values with element_at()
- Filtering metadata records

**Use cases**:
- Extract recording metadata (robot ID, operator, location)
- Document recording conditions
- Search recordings by metadata attributes

**Run it**:
```bash
./trino-cli --server localhost:8080 --catalog mcap --schema system --file examples/queries/03-metadata-extraction.sql
```

**Expected output**: Metadata records with names and their key-value pairs.

### 4. Time Range Analysis (`04-time-range-analysis.sql`)

**Purpose**: Analyze recording times and durations across multiple files.

**What it demonstrates**:
- Converting nanosecond timestamps to human-readable format
- Using UNION ALL to combine multiple files
- Calculating message rates
- Time-based filtering and sorting

**Use cases**:
- Find recordings from specific time periods
- Calculate recording durations
- Identify longest or shortest recordings
- Analyze message throughput

**Run it**:
```bash
./trino-cli --server localhost:8080 --catalog mcap --schema system --file examples/queries/04-time-range-analysis.sql
```

**Expected output**: Time ranges, durations, and message counts for each file.

## Query Pattern Reference

### Basic Query Structure

```sql
SELECT <columns>
FROM TABLE(system.mcap_metadata(PATH => '<file_path>'))
[WHERE <conditions>]
[ORDER BY <columns>];
```

### File Path Formats

The connector supports various path formats:

```sql
-- Local absolute path (must be under local.location)
PATH => '/data/mcap/file.mcap'

-- Local file:// URI (same file)
PATH => 'file:///data/mcap/file.mcap'

-- Relative to local.location (same file)
PATH => 'local:///file.mcap'

-- S3 (needs fs.native-s3.enabled=true, see the main README)
PATH => 's3://bucket-name/path/to/file.mcap'

-- Google Cloud Storage (needs fs.native-gcs.enabled=true, see the main README)
PATH => 'gs://bucket-name/path/to/file.mcap'
```

### Working with Arrays (Channels)

```sql
-- Extract channels as separate rows
SELECT c.*
FROM TABLE(system.mcap_metadata(PATH => '/data/mcap/file.mcap'))
CROSS JOIN UNNEST(channels) AS c(channel_id, topic, message_encoding, schema_id, schema_name, channel_metadata);

-- Filter specific channels
SELECT c.topic, c.schema_name
FROM TABLE(system.mcap_metadata(PATH => '/data/mcap/file.mcap'))
CROSS JOIN UNNEST(channels) AS c(channel_id, topic, message_encoding, schema_id, schema_name, channel_metadata)
WHERE c.topic LIKE '/camera/%';

-- Count channels
SELECT cardinality(channels) AS channel_count
FROM TABLE(system.mcap_metadata(PATH => '/data/mcap/file.mcap'));
```

### Working with Nested Maps (Metadata)

```sql
-- Extract all metadata records
SELECT m_key, m_value
FROM TABLE(system.mcap_metadata(PATH => '/data/mcap/file.mcap'))
CROSS JOIN UNNEST(metadata) AS m(m_key, m_value);

-- Access specific nested values
SELECT 
    element_at(m_value, 'robot_id') AS robot_id,
    element_at(m_value, 'location') AS location
FROM TABLE(system.mcap_metadata(PATH => '/data/mcap/file.mcap'))
CROSS JOIN UNNEST(metadata) AS m(m_key, m_value)
WHERE m_key = 'robot_info';

-- Check if metadata key exists
SELECT contains(map_keys(metadata), 'robot_info') AS has_robot_info
FROM TABLE(system.mcap_metadata(PATH => '/data/mcap/file.mcap'));
```

### Querying Multiple Files

```sql
-- Combine results from multiple files
SELECT file_path, message_count
FROM TABLE(system.mcap_metadata(PATH => '/data/mcap/file1.mcap'))
UNION ALL
SELECT file_path, message_count
FROM TABLE(system.mcap_metadata(PATH => '/data/mcap/file2.mcap'));

-- Future: Use glob patterns (not yet implemented)
-- SELECT * FROM mcap_files('/data/*.mcap');
```

## Output Schema

The `mcap_metadata()` table function returns the following columns:

| Column | Type | Description |
|--------|------|-------------|
| `file_path` | VARCHAR | Full path to the MCAP file |
| `file_size_bytes` | BIGINT | Size of the file in bytes |
| `message_count` | BIGINT | Total number of messages |
| `start_time_ns` | BIGINT | Earliest message timestamp (nanoseconds since epoch) |
| `end_time_ns` | BIGINT | Latest message timestamp (nanoseconds since epoch) |
| `channels` | ARRAY(ROW(...)) | Array of channel information |
| `metadata` | MAP(VARCHAR, MAP(VARCHAR, VARCHAR)) | Nested metadata maps |

### Channel Row Structure

Each element in the `channels` array has this structure:

| Field | Type | Description |
|-------|------|-------------|
| `channel_id` | BIGINT | Unique channel identifier |
| `topic` | VARCHAR | Topic name (e.g., "/camera/image") |
| `message_encoding` | VARCHAR | Encoding format (e.g., "cdr", "json") |
| `schema_id` | BIGINT | Reference to schema definition |
| `schema_name` | VARCHAR | Schema/message type name |
| `metadata` | MAP(VARCHAR, VARCHAR) | The channel's own key/value metadata |

## Troubleshooting

### Trino Container Not Starting

```bash
# Check container logs
docker logs trino-mcap

# Verify plugin is mounted
docker exec trino-mcap ls -l /usr/lib/trino/plugin/mcap/
```

### Connector Not Found

```bash
# Verify catalog configuration is mounted
docker exec trino-mcap cat /etc/trino/catalog/mcap.properties

# Check Trino logs for plugin loading errors
docker logs trino-mcap | grep -i mcap
```

### File Not Found Errors

- Ensure MCAP files are in the mounted volume
- Use absolute paths as seen inside the container, under `local.location`
- Check file permissions (files must be readable)

```bash
# Verify file is accessible from container
docker exec trino-mcap ls -l /data/mcap/
```

### Query Fails with Type Errors

- Ensure you're using the correct Trino SQL syntax
- Check UNNEST aliases match the number of fields
- Use explicit column names when working with complex types

## Next Steps

After running these examples:

1. **Add your own MCAP files** to `examples/data/`
2. **Modify queries** to work with your data
3. **Explore advanced Trino features**: JOINs, aggregations, window functions
4. **Integrate with BI tools**: Connect Tableau, Grafana, or other tools via JDBC
5. **Build dashboards**: Use SQL to create analytics on your robotics data

## Current Limitations

- **No message deserialization**: This connector reads metadata only, not message contents
- **Single file per query**: Each table function call processes one file
- **No filtering pushdown**: WHERE clauses are evaluated after reading metadata

## Future Enhancements

- Message deserialization and querying
- Glob pattern support for multiple files
- Partition pruning and filtering optimizations
- Schema registry integration

## Getting Help

- **Issues**: [GitHub Issues](https://github.com/yourusername/trino-mcap/issues)
- **Documentation**: See project README.md and ARCHITECTURE.md
- **Trino Docs**: [Trino Documentation](https://trino.io/docs/current/)
- **MCAP Spec**: [MCAP Format Specification](https://mcap.dev/spec)
