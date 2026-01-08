-- Channel Analysis Query
-- This query extracts and displays all channels (topics) from an MCAP file.
-- Channels represent different data streams within the recording (e.g., camera feeds, sensor data).

SELECT
    c.channel_id,
    c.topic,
    c.message_encoding,
    c.schema_name
FROM TABLE(system.mcap_metadata(PATH => 'file:///path/to/data.mcap'))
CROSS JOIN UNNEST(channels) AS c(channel_id, topic, message_encoding, schema_id, schema_name)
ORDER BY c.channel_id;

-- Explanation:
-- - UNNEST(channels) converts the ARRAY of channel ROWs into individual rows
-- - Each channel represents a ROS 2 topic or similar message stream
-- - The CROSS JOIN allows us to work with each channel separately

-- Expected columns:
-- - channel_id: Unique identifier for the channel (BIGINT)
-- - topic: Topic name, typically in ROS format like "/camera/image" (VARCHAR)
-- - message_encoding: Encoding format like "ros2", "cdr", "json" (VARCHAR)
-- - schema_name: Message type like "sensor_msgs/Image" (VARCHAR)

-- Example result:
-- channel_id | topic                | message_encoding | schema_name
-- -----------|----------------------|------------------|-------------------
-- 0          | /camera/image        | ros2             | sensor_msgs/Image
-- 1          | /lidar/points        | cdr              | sensor_msgs/PointCloud2
-- 2          | /imu/data            | ros2             | sensor_msgs/Imu

-- Advanced: Count messages per topic (requires message deserialization feature)
-- SELECT
--     c.topic,
--     COUNT(*) as message_count
-- FROM mcap_messages('file:///path/to/data.mcap')
-- JOIN channels c ON message.channel_id = c.channel_id
-- GROUP BY c.topic;
