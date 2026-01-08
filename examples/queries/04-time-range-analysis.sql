-- Time Range Analysis Query
-- This query analyzes the time ranges of multiple MCAP files and can be used
-- to understand when recordings were made and how long they lasted.

SELECT
    file_path,
    from_unixtime(start_time_ns / 1e9) AS start_time,
    from_unixtime(end_time_ns / 1e9) AS end_time,
    (end_time_ns - start_time_ns) / 1e9 AS duration_seconds,
    message_count,
    message_count / ((end_time_ns - start_time_ns) / 1e9) AS messages_per_second
FROM TABLE(system.mcap_metadata(PATH => 'file:///path/to/file1.mcap'))

UNION ALL

SELECT
    file_path,
    from_unixtime(start_time_ns / 1e9) AS start_time,
    from_unixtime(end_time_ns / 1e9) AS end_time,
    (end_time_ns - start_time_ns) / 1e9 AS duration_seconds,
    message_count,
    message_count / ((end_time_ns - start_time_ns) / 1e9) AS messages_per_second
FROM TABLE(system.mcap_metadata(PATH => 'file:///path/to/file2.mcap'))

ORDER BY start_time;

-- Explanation:
-- - from_unixtime() converts nanosecond timestamps to human-readable TIMESTAMP
-- - UNION ALL combines results from multiple files
-- - Calculates duration and message rate for each recording

-- Expected columns:
-- - file_path: Path to the MCAP file (VARCHAR)
-- - start_time: Recording start time as TIMESTAMP
-- - end_time: Recording end time as TIMESTAMP
-- - duration_seconds: Recording duration in seconds (DOUBLE)
-- - message_count: Total messages in the file (BIGINT)
-- - messages_per_second: Average message rate (DOUBLE)

-- Example result:
-- file_path              | start_time          | end_time            | duration_seconds | message_count | messages_per_second
-- -----------------------|---------------------|---------------------|------------------|---------------|-----------------
-- /data/file1.mcap      | 2024-01-15 10:30:00 | 2024-01-15 10:31:00 | 60.0             | 6000          | 100.0
-- /data/file2.mcap      | 2024-01-15 11:00:00 | 2024-01-15 11:02:30 | 150.0            | 15000         | 100.0

-- Find recordings within a specific time range:
SELECT
    file_path,
    from_unixtime(start_time_ns / 1e9) AS start_time,
    message_count
FROM TABLE(system.mcap_metadata(PATH => 'file:///path/to/data.mcap'))
WHERE from_unixtime(start_time_ns / 1e9) BETWEEN
    TIMESTAMP '2024-01-15 10:00:00' AND TIMESTAMP '2024-01-15 12:00:00';

-- Find longest recordings:
SELECT
    file_path,
    (end_time_ns - start_time_ns) / 1e9 AS duration_seconds,
    message_count
FROM TABLE(system.mcap_metadata(PATH => 'file:///path/to/data.mcap'))
ORDER BY duration_seconds DESC
LIMIT 10;
