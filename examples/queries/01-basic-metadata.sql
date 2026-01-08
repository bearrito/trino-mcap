-- Basic Metadata Query
-- This query retrieves basic information about an MCAP file including
-- file path, size, message count, and time range.

SELECT
    file_path,
    file_size_bytes,
    message_count,
    start_time_ns,
    end_time_ns,
    -- Calculate duration in seconds
    (end_time_ns - start_time_ns) / 1e9 AS duration_seconds
FROM TABLE(system.mcap_metadata(PATH => 'file:///path/to/data.mcap'));

-- Expected columns:
-- - file_path: Full path to the MCAP file (VARCHAR)
-- - file_size_bytes: Size of the file in bytes (BIGINT)
-- - message_count: Total number of messages in the file (BIGINT)
-- - start_time_ns: Earliest message timestamp in nanoseconds since epoch (BIGINT)
-- - end_time_ns: Latest message timestamp in nanoseconds since epoch (BIGINT)
-- - duration_seconds: Calculated duration in seconds (DOUBLE)

-- Example result:
-- file_path                  | file_size_bytes | message_count | start_time_ns      | end_time_ns        | duration_seconds
-- ---------------------------|-----------------|---------------|--------------------|--------------------|-----------------
-- /path/to/data.mcap        | 1048576         | 1000          | 1609459200000000000| 1609459260000000000| 60.0
