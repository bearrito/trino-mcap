# Architecture

## Purpose and layout

trino-mcap is a Trino connector that exposes one table function, `system.mcap_metadata(PATH => ...)`.
It reads the summary of one [MCAP](https://mcap.dev/spec) file (channels, schemas, statistics and
metadata records) and returns it as a single row. It never reads or decodes message data, and the
connector has no tables of its own.

All classes are in `io.trino.plugin.mcap`:

| Class | Role |
|---|---|
| `McapPlugin` | Plugin entry point; registers the connector factory |
| `McapConnectorFactory` | Bootstraps a catalog with Guice: JMX, Trino's `FileSystemModule` and `McapModule` |
| `McapModule` | Binds the connector and `McapLocationResolver` |
| `McapConnector` | Provides the table function, the split manager and the function provider |
| `McapMetadataFunction` | Analyzes the `PATH` argument and defines the output schema |
| `McapMetadataFunctionHandle`, `McapMetadataFunctionSplit` | Records carrying the path from the coordinator to the worker as JSON |
| `McapMetadataFunctionProcessor` | Opens the file on the worker, runs the reader and builds the one-row page |
| `McapLocationResolver` | Turns the `PATH` argument into a Trino `Location`, confining local paths |
| `McapReader` | Parses the parts of the MCAP file it needs, treating the file as untrusted |
| `McapMetadata`, `Channel` | What the reader returns |
| `McapErrorCode`, `McapException` | Error codes and the exception that carries them |
| `McapTransactionHandle` | The single, stateless transaction handle |

## Request path

1. **Analysis (coordinator).** `McapMetadataFunction.analyze` takes the `PATH` argument, rejects
   NULL with `INVALID_FUNCTION_ARGUMENT`, and returns a `McapMetadataFunctionHandle(path)` with the
   fixed seven-column descriptor. The path is not resolved or opened here.
2. **Splits (coordinator).** The split manager returns a `FixedSplitSource` holding a single
   `McapMetadataFunctionSplit(path)`. The split reports `getRetainedSizeInBytes()` for Trino's memory
   accounting.
3. **Processing (worker).** The function provider checks the handle type and returns a processor
   provider, which checks the split type and creates a `McapMetadataFunctionProcessor` with a
   filesystem for the session. On its first `process()` call the processor resolves the path,
   opens the file, runs `McapReader.readMetadata()` and produces one page; the next call reports
   that it has finished.

The output columns are `file_path`, `file_size_bytes`, `message_count`, `start_time_ns`,
`end_time_ns`, `channels ARRAY(ROW(channel_id, topic, message_encoding, schema_id, schema_name, metadata MAP(VARCHAR, VARCHAR)))`
and `metadata MAP(VARCHAR, MAP(VARCHAR, VARCHAR))`. `McapMetadataFunction` defines them once, as
static constants, and the processor builds its blocks from the same list.

**Class loaders.** Trino calls into the plugin from threads whose context class loader is the
engine's. Libraries that load classes lazily, such as the AWS SDK, need the plugin's class
loader, so every entry point is wrapped with a `ClassLoaderSafe*` class from the plugin toolkit:
`ClassLoaderSafeConnectorTableFunction`, `ClassLoaderSafeConnectorSplitManager`,
`ClassLoaderSafeTableFunctionProcessorProvider` and `ClassLoaderSafeTableFunctionSplitProcessor`.
The factory also bootstraps Guice inside a `ThreadContextClassLoader`.

## Storage

Files are read through Trino's filesystem library (`trino-filesystem`, `trino-filesystem-manager`),
so a catalog uses Trino's standard properties: `fs.native-local.enabled` and `local.location`,
`fs.native-s3.enabled` and `s3.*`, and likewise for Azure and GCS. Nothing is enabled by default.
Bootstrap is strict, so an unknown property, including the removed `mcap.s3.*` ones, stops the
catalog from loading.

`McapLocationResolver` maps the `PATH` argument to a `Location`:

- A plain absolute path, or a `file:` URI, names a file on the Trino server. It must be under
  `local.location`, through either its own spelling or its real path, and is rewritten to
  `local:///<path relative to local.location>`. This is needed because Trino's local filesystem
  treats every path as relative to `local.location`.
- A `local:` URI is already relative to `local.location`; it may not be absolute or climb out
  with `..`.
- `file:` and `local:` URIs with a host, the `local.location` directory itself, and paths the JDK
  cannot represent (for example ones containing NUL) are rejected as `MCAP_INVALID_PATH`.
- Any other scheme, such as `s3://` or `gs://`, passes through unchanged. If no filesystem is
  enabled for it, the processor reports `MCAP_FILESYSTEM_NOT_ENABLED` with a hint naming the
  property for that scheme, such as `fs.native-gcs.enabled=true`.
- **Symbolic links.** For local paths that exist, the resolver resolves the real path and
  requires it to stay under the real `local.location`. It returns that resolved path, so a link
  swapped in after the check does not redirect the read. Checking and opening are still separate
  steps, so `local.location` must not be writable by untrusted users.

## Read strategy

`McapReader` follows the layout the MCAP spec defines instead of scanning the file, so on object
storage a read is a handful of ranged requests whatever the file's size:

1. Check the opening magic, then read the footer and closing magic from the tail of the file.
   The footer gives `summary_start` and `summary_offset_start`.
2. **With summary offsets**, read the offset records, then only the schema, channel, statistics
   and metadata index groups. The chunk and attachment indexes, which make up most of a large
   summary, are never read.
3. **Without summary offsets**, read the summary in one request if it is at most 1 MiB; otherwise
   stream it and buffer only the records listed in step 2.
4. Read each metadata record through its metadata index, checking that the index points at exactly
   one metadata record. Indexes repeated at the same offset are read once.
5. **Fallback scan.** If the file has no summary, or the summary lists fewer channels or metadata
   indexes than the statistics count (or, without statistics, lacks either), the reader scans the
   data section and skips everything except schema, channel, metadata and statistics records.
   Chunks are never decompressed, so a file with chunks but no summary, or with chunks and a
   summary missing channels, is reported as `MCAP_UNSUPPORTED_FILE` rather than returning an
   incomplete channel list.

Schema names are joined to channels by schema ID, with an empty string when the schema is absent.
Metadata records with the same name are merged.

## Reliability guarantees

- **Bounds-checked parsing.** Every length and offset read from the file is checked against the
  bytes that actually exist (the record, the section or the file) before anything is allocated or
  skipped. Comparisons avoid overflow, and invalid UTF-8 is rejected. A malformed file fails with
  `MCAP_CORRUPT_FILE` instead of exhausting memory.
- **Per-read cap.** No single buffered read (a record, a summary group or a summary) may exceed
  `MAX_RECORD_BYTES` (64 MiB).
- **Retained-bytes budget.** The channel, schema-name and metadata text kept for one file is
  limited to `DEFAULT_MAX_RETAINED_BYTES` (64 MiB, approximately, counted in characters). A larger
  file fails with `MCAP_UNSUPPORTED_FILE`.
- **Error codes.** `McapErrorCode` classifies problems with the request as `USER_ERROR`:
  `MCAP_FILE_NOT_FOUND`, `MCAP_INVALID_PATH`, `MCAP_FILESYSTEM_NOT_ENABLED`, `MCAP_CORRUPT_FILE` and
  `MCAP_UNSUPPORTED_FILE`. Storage failures, meaning other `IOException`s, are `EXTERNAL`
  (`MCAP_FILESYSTEM_ERROR`). Messages name the path.
- **Statistics.** `message_count`, `start_time_ns` and `end_time_ns` are NULL when the file has no
  statistics record, and also when a value is 2^63 or more, which does not fit in a BIGINT.
- Inputs and streams are closed whether a read succeeds or fails.

## Testing

`make test-unit` runs the tests that need no Docker; `make test-integration` builds the plugin and
runs the `*IT` classes, which start containers.

- **Unit tests.** `TestMcapReader` reads the fixture files in `src/test/resources/mcap` (generated
  by `scripts/generate_test_mcap_files.py`) and checks that they are read from the summary without a
  scan. `TestMcapReaderMalformedInput` covers corrupt and unusual files. `TestMcapLocationResolver`
  covers path rules and symbolic links. `TestMcapMetadataFunctionProcessor`, `TestMcapConnector`,
  `TestMcapSplitManager`, `TestMcapPlugin`, `TestMcapMetadataFunction` and
  `TestMcapJsonSerialization` cover error mapping, class-loader wrapping, catalog configuration and
  JSON round trips of the handle and split.
- **Crafted files.** `McapFileBuilder` writes MCAP files byte by byte, including malformed ones,
  and serves them from memory. `TrackingInputFile` records which reads a test makes and that
  everything opened is closed.
- **Integration.** `TestMcapQueriesIT` starts one `trinodb/trino:479` container with the packaged
  plugin, one S3Mock container and one fake-gcs-server container. Trino has two catalogs: `mcap`
  (local files, S3 and GCS) and `mcap_local` (local files only). The tests run SQL over JDBC to
  check fixture values read from local files, S3 and GCS, `file:` URIs, missing files and
  buckets, paths outside `local.location`, invalid
  files, the hint for a filesystem that is not enabled, and function resolution in the `system`
  schema.
