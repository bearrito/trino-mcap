-- Metadata Extraction Query
-- This query extracts custom metadata key-value pairs from an MCAP file.
-- MCAP files can contain arbitrary metadata for documentation and context.

SELECT
    m_key AS metadata_name,
    m_value AS metadata_content
FROM TABLE(system.mcap_metadata(PATH => 'file:///path/to/data.mcap'))
CROSS JOIN UNNEST(metadata) AS m(m_key, m_value);

-- Explanation:
-- - metadata is a MAP(VARCHAR, MAP(VARCHAR, VARCHAR))
-- - The outer map keys are metadata record names
-- - The outer map values are inner maps containing key-value pairs
-- - UNNEST converts each metadata record into a separate row

-- Expected columns:
-- - metadata_name: Name of the metadata record (VARCHAR)
-- - metadata_content: The nested map of key-value pairs (MAP(VARCHAR, VARCHAR))

-- Example result:
-- metadata_name    | metadata_content
-- -----------------|--------------------------------------------------
-- robot_info       | {robot_id=R2D2, version=1.0.0, location=warehouse}
-- recording_info   | {operator=Alice, date=2024-01-15, purpose=testing}

-- To extract specific nested values:
SELECT
    m_key AS metadata_name,
    element_at(m_value, 'robot_id') AS robot_id,
    element_at(m_value, 'version') AS version,
    element_at(m_value, 'location') AS location
FROM TABLE(system.mcap_metadata(PATH => 'file:///path/to/data.mcap'))
CROSS JOIN UNNEST(metadata) AS m(m_key, m_value)
WHERE m_key = 'robot_info';

-- Example result for specific extraction:
-- metadata_name | robot_id | version | location
-- --------------|----------|---------|----------
-- robot_info    | R2D2     | 1.0.0   | warehouse
