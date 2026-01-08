#!/usr/bin/env python3
"""
Generate test MCAP files for unit testing.

Requirements:
    pip install mcap

Usage:
    python scripts/generate_test_mcap_files.py
"""

import json
from pathlib import Path
from time import time_ns

from mcap.writer import Writer


def generate_minimal_mcap(output_path: Path):
    """Generate minimal MCAP file with only header and footer."""
    print(f"Generating {output_path.name}...")
    with open(output_path, "wb") as f:
        writer = Writer(f)
        writer.start()
        writer.finish()


def generate_metadata_only_mcap(output_path: Path):
    """Generate MCAP file with single metadata record."""
    print(f"Generating {output_path.name}...")
    with open(output_path, "wb") as f:
        writer = Writer(f)
        writer.start()

        writer.add_metadata(
            name="robot_info",
            data={
                "robot_id": "R2D2",
                "version": "1.0.0",
                "location": "warehouse_floor_2",
            },
        )

        writer.finish()


def generate_metadata_multiple_mcap(output_path: Path):
    """Generate MCAP file with multiple metadata records."""
    print(f"Generating {output_path.name}...")
    with open(output_path, "wb") as f:
        writer = Writer(f)
        writer.start()

        writer.add_metadata(
            name="robot_info",
            data={
                "robot_id": "C3PO",
                "model": "Protocol_Droid",
                "manufacturer": "Cybot_Galactica",
            },
        )

        writer.add_metadata(
            name="session_info",
            data={
                "session_id": "session_12345",
                "start_time": "2026-01-06T10:00:00Z",
                "duration_seconds": "3600",
            },
        )

        writer.add_metadata(
            name="hardware_config",
            data={
                "sensor_count": "5",
                "camera_resolution": "1920x1080",
                "lidar_model": "VLP-16",
            },
        )

        writer.finish()


def generate_single_channel_mcap(output_path: Path):
    """Generate MCAP file with one channel and schema."""
    print(f"Generating {output_path.name}...")
    with open(output_path, "wb") as f:
        writer = Writer(f)
        writer.start()

        # Define schema for temperature sensor
        schema = {
            "type": "object",
            "properties": {
                "temperature": {"type": "number"},
                "timestamp": {"type": "integer"},
            },
        }

        schema_id = writer.register_schema(
            name="sensor_msgs/Temperature",
            encoding="jsonschema",
            data=json.dumps(schema).encode(),
        )

        # Register channel
        channel_id = writer.register_channel(
            schema_id=schema_id,
            topic="/sensors/temperature",
            message_encoding="json",
            metadata={"sensor_id": "temp_01"},
        )

        # Add a few messages
        base_time = 1704537600000000000  # 2024-01-06 10:00:00 UTC in nanoseconds
        for i in range(5):
            timestamp = base_time + (i * 1000000000)  # 1 second apart
            message_data = {"temperature": 20.0 + i * 0.5, "timestamp": timestamp}
            writer.add_message(
                channel_id=channel_id,
                log_time=timestamp,
                data=json.dumps(message_data).encode(),
                publish_time=timestamp,
            )

        writer.finish()


def generate_multi_channel_mcap(output_path: Path):
    """Generate MCAP file with multiple channels (ROS 2 style)."""
    print(f"Generating {output_path.name}...")
    with open(output_path, "wb") as f:
        writer = Writer(f)
        writer.start()

        base_time = 1704537600000000000  # 2024-01-06 10:00:00 UTC in nanoseconds

        # Channel 1: Temperature sensor
        temp_schema = {
            "type": "object",
            "properties": {
                "temperature": {"type": "number"},
                "unit": {"type": "string"},
            },
        }
        temp_schema_id = writer.register_schema(
            name="sensor_msgs/Temperature",
            encoding="jsonschema",
            data=json.dumps(temp_schema).encode(),
        )
        temp_channel = writer.register_channel(
            schema_id=temp_schema_id,
            topic="/sensors/temperature",
            message_encoding="json",
        )

        # Channel 2: Position sensor
        pos_schema = {
            "type": "object",
            "properties": {
                "x": {"type": "number"},
                "y": {"type": "number"},
                "z": {"type": "number"},
            },
        }
        pos_schema_id = writer.register_schema(
            name="geometry_msgs/Point",
            encoding="jsonschema",
            data=json.dumps(pos_schema).encode(),
        )
        pos_channel = writer.register_channel(
            schema_id=pos_schema_id, topic="/robot/position", message_encoding="json"
        )

        # Channel 3: Status messages
        status_schema = {
            "type": "object",
            "properties": {
                "status": {"type": "string"},
                "battery_level": {"type": "number"},
            },
        }
        status_schema_id = writer.register_schema(
            name="std_msgs/Status",
            encoding="jsonschema",
            data=json.dumps(status_schema).encode(),
        )
        status_channel = writer.register_channel(
            schema_id=status_schema_id, topic="/robot/status", message_encoding="json"
        )

        # Add messages to channels
        for i in range(10):
            timestamp = base_time + (i * 100000000)  # 100ms apart

            # Temperature message every iteration
            writer.add_message(
                channel_id=temp_channel,
                log_time=timestamp,
                data=json.dumps(
                    {"temperature": 22.0 + i * 0.1, "unit": "celsius"}
                ).encode(),
                publish_time=timestamp,
            )

            # Position message every iteration
            writer.add_message(
                channel_id=pos_channel,
                log_time=timestamp,
                data=json.dumps({"x": i * 0.5, "y": i * 0.3, "z": 0.0}).encode(),
                publish_time=timestamp,
            )

            # Status message every 5 iterations
            if i % 5 == 0:
                writer.add_message(
                    channel_id=status_channel,
                    log_time=timestamp,
                    data=json.dumps(
                        {"status": "running", "battery_level": 100.0 - i * 2}
                    ).encode(),
                    publish_time=timestamp,
                )

        # Add metadata
        writer.add_metadata(
            name="recording_info",
            data={
                "robot_id": "BB8",
                "mission": "warehouse_patrol",
                "channel_count": "3",
            },
        )

        writer.finish()


def generate_invalid_magic_mcap(output_path: Path):
    """Generate invalid MCAP file with wrong magic bytes."""
    print(f"Generating {output_path.name}...")
    with open(output_path, "wb") as f:
        # Write invalid magic bytes
        f.write(b"INVALID_MAGIC_BYTES")
        f.write(b"\x00" * 100)


def main():
    """Generate all test MCAP files."""
    # Determine output directory
    script_dir = Path(__file__).parent
    project_root = script_dir.parent
    output_dir = project_root / "src" / "test" / "resources" / "mcap"

    # Create output directory if it doesn't exist
    output_dir.mkdir(parents=True, exist_ok=True)

    print(f"Generating test MCAP files to: {output_dir}")
    print("-" * 60)

    # Generate all test files
    generate_minimal_mcap(output_dir / "minimal.mcap")
    generate_metadata_only_mcap(output_dir / "metadata-only.mcap")
    generate_metadata_multiple_mcap(output_dir / "metadata-multiple.mcap")
    generate_single_channel_mcap(output_dir / "single-channel.mcap")
    generate_multi_channel_mcap(output_dir / "multi-channel.mcap")
    generate_invalid_magic_mcap(output_dir / "invalid-magic.mcap")

    print("-" * 60)
    print("✓ All test MCAP files generated successfully!")
    print(f"\nGenerated files:")
    for file in sorted(output_dir.glob("*.mcap")):
        size = file.stat().st_size
        print(f"  - {file.name} ({size:,} bytes)")


if __name__ == "__main__":
    main()
