# Integration Tests with TestContainers

This document describes the integration test setup for the Trino MCAP connector.

## Overview

The integration tests use TestContainers to spin up a real Trino instance with the MCAP connector installed. Tests execute actual SQL queries and validate results.

## Test Structure

- **TestContainer**: `TrinoTestContainer.java` - Sets up and manages the Trino container
- **Integration Tests**: `TestMcapIntegration.java` - Contains 13 test scenarios
- **Test Resources**:
  - `src/test/resources/catalog/mcap.properties` - Catalog configuration
  - `src/test/resources/mcap/` - Test MCAP files (reused from unit tests)

## Prerequisites

### 1. Docker

Docker must be installed and running. TestContainers will automatically pull the Trino image.

- **macOS/Windows**: [Docker Desktop](https://www.docker.com/products/docker-desktop)
- **Linux**: [Docker Engine](https://docs.docker.com/engine/install/)

Verify Docker is running:
```bash
docker ps
```

### 2. Build the Plugin JAR

Integration tests mount the connector plugin JAR into the Trino container:

```bash
mvn clean package -DskipTests
```

This creates `target/trino-mcap-1.0-SNAPSHOT.jar` which TestContainers will mount.

## Running Tests

### Run All Integration Tests

```bash
mvn test -Dtest=TestMcapIntegration
```

### Run Individual Tests

```bash
# Basic metadata query
mvn test -Dtest=TestMcapIntegration#testBasicMetadataQuery

# Channel unnesting
mvn test -Dtest=TestMcapIntegration#testChannelUnnest

# Error handling
mvn test -Dtest=TestMcapIntegration#testFileNotFound
```

### Run All Tests (Including Unit Tests)

```bash
mvn test
```

## Test Scenarios

The integration test suite includes:

1. **testBasicMetadataQuery** - Query minimal.mcap and validate columns
2. **testMetadataOnlyFile** - Query file with only metadata records
3. **testSingleChannelFile** - Query file with one channel
4. **testMultiChannelFile** - Query file with multiple channels
5. **testChannelUnnest** - UNNEST channels array and validate structure
6. **testMetadataUnnest** - UNNEST nested metadata maps
7. **testProjection** - Column projection (SELECT specific columns)
8. **testUnionAllMultipleFiles** - Combine results from multiple files
9. **testWhereClause** - Filtering with WHERE clause
10. **testFileNotFound** - Error when file doesn't exist
11. **testInvalidMcapFile** - Error for invalid MCAP format
12. **testContainerStability** - Container survives multiple error scenarios

## Troubleshooting

### Docker Not Found

**Error**: `Could not find a valid Docker environment`

**Solutions**:

1. **Verify Docker is running**:
   ```bash
   docker ps
   ```

2. **macOS Docker Desktop**: Create `src/test/resources/testcontainers.properties`:
   ```properties
   docker.client.strategy=org.testcontainers.dockerclient.UnixSocketClientProviderStrategy
   docker.host=unix:///Users/YOUR_USERNAME/.docker/run/docker.sock
   ```
   Replace `YOUR_USERNAME` with your actual username.

3. **Set DOCKER_HOST environment variable**:
   ```bash
   # macOS Docker Desktop
   export DOCKER_HOST=unix://$HOME/.docker/run/docker.sock
   
   # Linux
   export DOCKER_HOST=unix:///var/run/docker.sock
   
   # Then run tests
   mvn test -Dtest=TestMcapIntegration
   ```

4. **Alternative: Use system property**:
   ```bash
   mvn test -Dtest=TestMcapIntegration -Ddocker.host=unix:///Users/$USER/.docker/run/docker.sock
   ```

### Logging Conflicts

**Error**: `log4j-slf4j-impl cannot be present with log4j-to-slf4j`

**Solution**: Already handled in pom.xml with exclusions on `trino-testing` and `trino-main` dependencies.

### Docker API Version Mismatch

**Error**: `client version 1.32 is too old. Minimum supported API version is 1.44`

**Solution**: Upgraded to TestContainers 1.20.4 which uses Docker Java API 3.4.0 (already in pom.xml).

### Container Fails to Start

**Check Trino logs**:
```bash
# While test is running
docker logs $(docker ps -q --filter ancestor=trinodb/trino:479)
```

**Common issues**:
- Plugin JAR not found - ensure `mvn package` was run
- Catalog config not mounted - check `src/test/resources/catalog/mcap.properties` exists
- Port conflict - ensure port 8080 is available

### Tests Time Out

Trino container can take 30-60 seconds to start. The test has a 3-minute startup timeout. If tests consistently time out:

1. Check Docker resource limits (CPU/Memory)
2. Verify Docker network connectivity
3. Check if Docker is pulling images (first run downloads ~500MB)

## Test Container Configuration

The `TrinoTestContainer` class mounts:

1. **Plugin JAR**: `target/trino-mcap-1.0-SNAPSHOT.jar` → `/usr/lib/trino/plugin/mcap/`
2. **Catalog**: `src/test/resources/catalog/mcap.properties` → `/etc/trino/catalog/`
3. **Test Files**: `src/test/resources/mcap/` → `/test/mcap/` (read-only)

Container exposes port 8080 (mapped to random host port) for JDBC connectivity.

## CI/CD Considerations

### GitHub Actions

```yaml
name: Integration Tests

on: [push, pull_request]

jobs:
  integration-test:
    runs-on: ubuntu-latest
    
    steps:
      - uses: actions/checkout@v3
      
      - name: Set up JDK 17
        uses: actions/setup-java@v3
        with:
          java-version: '17'
          distribution: 'temurin'
          
      - name: Build Plugin
        run: mvn clean package -DskipTests
        
      - name: Run Integration Tests
        run: mvn test -Dtest=TestMcapIntegration
```

### Performance

- **First run**: ~2-3 minutes (pulls Trino image)
- **Subsequent runs**: ~60-90 seconds (image cached)
- **Container reuse**: Tests share one container instance per test class

## Development Workflow

1. **Make code changes** to connector
2. **Rebuild JAR**: `mvn clean package -DskipTests`
3. **Run specific test**: `mvn test -Dtest=TestMcapIntegration#testName`
4. **Debug failures**: Check surefire reports in `target/surefire-reports/`

## Limitations

### Current Limitations

- **Single file per query**: Each table function call processes one file
- **No parallelization**: One split per file (entire file read in one go)
- **Local files only**: S3/MinIO support not tested yet
- **Metadata only**: Message deserialization not implemented

### Known Issues

- **macOS Docker Socket**: Requires explicit `testcontainers.properties` configuration
- **Container startup time**: Can be slow on resource-constrained systems
- **Port conflicts**: If port 8080 is in use, container startup fails

## Future Enhancements

- Add performance benchmarks
- Test S3/MinIO file access
- Test message deserialization (when implemented)
- Add stress tests (large files, many channels)
- Test concurrent queries
- Add Docker Compose setup for manual testing

## Additional Resources

- [TestContainers Documentation](https://www.testcontainers.org/)
- [Trino Docker Image](https://hub.docker.com/r/trinodb/trino)
- [Trino Connector Development](https://trino.io/docs/current/develop/connectors.html)
- [MCAP Format Specification](https://mcap.dev/spec)
