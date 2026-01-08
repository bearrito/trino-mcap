# Trino TrinoFileSystem API Research

## Overview

This document provides a comprehensive guide to migrating from our custom `FileAccessor` interface to Trino's native `TrinoFileSystem` API. This migration will provide better integration with Trino's file system abstraction layer, improved performance, and native support for various storage backends (S3, Azure, GCS, local filesystem).

**Target Version:** Trino 479

## Table of Contents

1. [Current Implementation](#current-implementation)
2. [TrinoFileSystem Architecture](#trinofilesystem-architecture)
3. [Core API Components](#core-api-components)
4. [Migration Guide](#migration-guide)
5. [Code Examples](#code-examples)
6. [Error Handling](#error-handling)
7. [Configuration](#configuration)

---

## Current Implementation

### FileAccessor Interface

Our current custom interface for file access:

```java
public interface FileAccessor {
    InputStream openFile(String path) throws IOException;
    long getFileSize(String path) throws IOException;
    boolean exists(String path);
}
```

**Implementations:**
- `LocalFileAccessor` - Handles local filesystem and `file://` URIs
- `S3FileAccessor` - Handles S3 URIs using AWS SDK v2
- `CompositeFileAccessor` - Routes based on URI scheme

---

## TrinoFileSystem Architecture

Trino's filesystem API was created to decouple from Hadoop and Hive codebases. It provides:

- **Abstraction Layer**: Works with blob storage (S3, Azure) and hierarchical filesystems
- **Native Implementations**: S3, Azure Blob Storage, GCS, HDFS, local filesystem
- **Unified Location API**: Consistent URI handling across all storage types
- **Connection Pooling**: Efficient resource management
- **Security Integration**: Built-in authentication and encryption support

### Key Components

```
TrinoFileSystemFactory (interface)
  ├── create(ConnectorIdentity) → TrinoFileSystem
  └── create(ConnectorSession) → TrinoFileSystem
  
TrinoFileSystem (interface)
  ├── newInputFile(Location) → TrinoInputFile
  ├── newOutputFile(Location) → TrinoOutputFile
  ├── deleteFile(Location)
  ├── listFiles(Location) → FileIterator
  └── directoryExists(Location) → Optional<Boolean>
  
TrinoInputFile (interface)
  ├── newStream() → TrinoInputStream
  ├── length() → long
  ├── exists() → boolean
  ├── lastModified() → Instant
  └── location() → Location
  
TrinoInputStream (abstract class extends InputStream)
  ├── read() methods (inherited from InputStream)
  ├── getPosition() → long
  └── seek(long position)
```

---

## Core API Components

### 1. Location Class

The `Location` class represents file paths in a storage-agnostic way.

**Construction:**
```java
Location location = Location.of("s3://bucket/path/to/file.mcap");
Location localFile = Location.of("file:///data/file.mcap");
Location hdfsFile = Location.of("hdfs://namenode:8020/path/file.mcap");
```

**Key Methods:**
```java
// Get components
Optional<String> scheme = location.scheme();        // "s3"
Optional<String> host = location.host();            // "bucket"
String path = location.path();                      // "/path/to/file.mcap"
String fileName = location.fileName();              // "file.mcap"

// Navigate paths
Location parent = location.parentDirectory();       // "s3://bucket/path/to"
Location sibling = location.sibling("other.mcap"); // "s3://bucket/path/to/other.mcap"
Location appended = location.appendPath("suffix");  // Adds path segment
Location withExt = location.appendSuffix(".tmp");   // Adds suffix to path

// Validation
location.verifyValidFileLocation(); // Throws if invalid (empty, trailing slash)
```

**Supported Formats:**
- URI format: `scheme://[userInfo@]host[:port][/path]`
- Local paths: `/absolute/path` or `file:///absolute/path`
- S3: `s3://bucket/key`
- Azure: `abfs://container@account.dfs.core.windows.net/path`
- GCS: `gs://bucket/path`
- HDFS: `hdfs://namenode:8020/path`

### 2. TrinoFileSystemFactory

Factory interface for creating filesystem instances.

**Interface:**
```java
public interface TrinoFileSystemFactory {
    TrinoFileSystem create(ConnectorIdentity identity);
    
    default TrinoFileSystem create(ConnectorSession session) {
        return create(session.getIdentity());
    }
}
```

**Usage Pattern:**
```java
// Inject factory via Guice
@Inject
public MyComponent(TrinoFileSystemFactory fileSystemFactory) {
    this.fileSystemFactory = fileSystemFactory;
}

// Create filesystem instance (per session)
public void processFile(ConnectorSession session, String path) {
    TrinoFileSystem fileSystem = fileSystemFactory.create(session);
    // Use fileSystem for operations
}
```

### 3. TrinoFileSystem

Main interface for filesystem operations.

**Key Methods:**

```java
// Create input file handles
TrinoInputFile newInputFile(Location location);
TrinoInputFile newInputFile(Location location, long length);
TrinoInputFile newInputFile(Location location, long length, Instant lastModified);

// Create output file handles
TrinoOutputFile newOutputFile(Location location);

// Directory operations
Optional<Boolean> directoryExists(Location location) throws IOException;
void createDirectory(Location location) throws IOException;

// Listing
FileIterator listFiles(Location location) throws IOException;
Set<Location> listDirectories(Location location) throws IOException;

// File operations
void deleteFile(Location location) throws IOException;
void deleteFiles(Collection<Location> locations) throws IOException;
void deleteDirectory(Location location) throws IOException;
void renameFile(Location source, Location target) throws IOException;
```

### 4. TrinoInputFile

Represents a readable file with metadata.

**Interface:**
```java
public interface TrinoInputFile {
    // Open stream for reading
    TrinoInputStream newStream() throws IOException;
    
    // Get file metadata
    long length() throws IOException;
    Instant lastModified() throws IOException;
    boolean exists() throws IOException;
    Location location();
}
```

**Important Notes:**
- Calling `exists()` and `length()` may trigger expensive operations (e.g., S3 HeadObject)
- Opening a stream will throw `FileNotFoundException` if the file doesn't exist
- File state may change between metadata calls and stream opening
- For performance, avoid calling metadata methods if not needed

### 5. TrinoInputStream

Seekable input stream for reading file data.

**Methods:**
```java
// Standard InputStream methods
int read() throws IOException;
int read(byte[] b) throws IOException;
int read(byte[] b, int off, int len) throws IOException;
void close() throws IOException;

// Seekable operations
long getPosition() throws IOException;
void seek(long position) throws IOException; // Throws EOFException if position > file size
```

**Usage:**
```java
try (TrinoInputStream stream = inputFile.newStream()) {
    // Sequential read
    byte[] buffer = new byte[8192];
    int bytesRead = stream.read(buffer);
    
    // Random access
    stream.seek(1024);
    long currentPos = stream.getPosition();
}
```

---

## Migration Guide

### Step 1: Add FileSystemModule to Connector

The `FileSystemModule` provides the `TrinoFileSystemFactory` binding.

**Current Code (McapConnectorFactory.java):**
```java
Bootstrap app = new Bootstrap(
    new JsonModule(),
    new McapModule(),
    binder -> binder.bind(FileAccessor.class).toInstance(fileAccessor)
);
```

**After Migration:**
```java
Bootstrap app = new Bootstrap(
    new JsonModule(),
    new McapModule(),
    // Add FileSystemModule - provides TrinoFileSystemFactory
    new FileSystemModule(catalogName, context)
);
```

### Step 2: Update McapModule Bindings

Remove `FileAccessor` binding and components will use `TrinoFileSystemFactory` instead.

**Current Code (McapModule.java):**
```java
public class McapModule implements Module {
    @Override
    public void configure(Binder binder) {
        Multibinder<ConnectorTableFunction> tableFunctions = 
            newSetBinder(binder, ConnectorTableFunction.class);
        tableFunctions.addBinding().toProvider(McapMetadataFunctionProvider.class).in(Scopes.SINGLETON);
    }
}
```

**No changes needed** - `TrinoFileSystemFactory` is automatically available for injection.

### Step 3: Inject TrinoFileSystemFactory

Update components to use `TrinoFileSystemFactory` instead of `FileAccessor`.

**Current Code (McapMetadataFunction.java):**
```java
@Inject
public McapMetadataFunction(FileAccessor fileAccessor) {
    this.fileAccessor = fileAccessor;
}
```

**After Migration:**
```java
@Inject
public McapMetadataFunction(TrinoFileSystemFactory fileSystemFactory) {
    this.fileSystemFactory = fileSystemFactory;
}
```

### Step 4: Update File Access Code

Replace `FileAccessor` calls with `TrinoFileSystem` API.

**Current Pattern:**
```java
try (InputStream stream = fileAccessor.openFile(path)) {
    // Read file
}

long size = fileAccessor.getFileSize(path);
boolean exists = fileAccessor.exists(path);
```

**New Pattern:**
```java
// Create filesystem instance (once per operation or session)
TrinoFileSystem fileSystem = fileSystemFactory.create(session);

// Create Location
Location location = Location.of(path);

// Get file handle
TrinoInputFile inputFile = fileSystem.newInputFile(location);

// Open stream
try (TrinoInputStream stream = inputFile.newStream()) {
    // Read file
}

// Get metadata (may trigger HEAD request)
long size = inputFile.length();
boolean exists = inputFile.exists();

// Performance tip: Opening stream will throw FileNotFoundException
// if file doesn't exist, so you may not need exists() check
try (TrinoInputStream stream = inputFile.newStream()) {
    // File exists and is readable
} catch (FileNotFoundException e) {
    // File doesn't exist
}
```

---

## Code Examples

### Example 1: Basic File Reading

```java
public class McapReader {
    private final TrinoFileSystemFactory fileSystemFactory;
    
    @Inject
    public McapReader(TrinoFileSystemFactory fileSystemFactory) {
        this.fileSystemFactory = requireNonNull(fileSystemFactory, "fileSystemFactory is null");
    }
    
    public void readFile(ConnectorSession session, String path) throws IOException {
        // Create filesystem for this session
        TrinoFileSystem fileSystem = fileSystemFactory.create(session);
        
        // Create location
        Location location = Location.of(path);
        
        // Get input file
        TrinoInputFile inputFile = fileSystem.newInputFile(location);
        
        // Read file
        try (TrinoInputStream stream = inputFile.newStream()) {
            byte[] buffer = new byte[8192];
            int bytesRead;
            while ((bytesRead = stream.read(buffer)) != -1) {
                // Process data
            }
        }
    }
}
```

### Example 2: Reading with Metadata

```java
public FileInfo getFileInfo(ConnectorSession session, String path) throws IOException {
    TrinoFileSystem fileSystem = fileSystemFactory.create(session);
    Location location = Location.of(path);
    TrinoInputFile inputFile = fileSystem.newInputFile(location);
    
    // Check existence first
    if (!inputFile.exists()) {
        throw new TrinoException(StandardErrorCode.NOT_FOUND, "File not found: " + path);
    }
    
    // Get metadata
    long size = inputFile.length();
    Instant modified = inputFile.lastModified();
    
    return new FileInfo(path, size, modified);
}
```

### Example 3: Handling Both Local and S3 Paths

```java
public void processMultipleSources(ConnectorSession session, List<String> paths) throws IOException {
    TrinoFileSystem fileSystem = fileSystemFactory.create(session);
    
    for (String path : paths) {
        Location location = Location.of(path);
        
        // Location handles different schemes transparently
        // Works with: s3://bucket/key, file:///local/path, hdfs://host/path, etc.
        TrinoInputFile inputFile = fileSystem.newInputFile(location);
        
        try (TrinoInputStream stream = inputFile.newStream()) {
            processStream(stream);
        }
    }
}
```

### Example 4: Seekable Reading (like MCAP random access)

```java
public byte[] readChunk(ConnectorSession session, String path, long offset, int length) 
        throws IOException {
    TrinoFileSystem fileSystem = fileSystemFactory.create(session);
    Location location = Location.of(path);
    TrinoInputFile inputFile = fileSystem.newInputFile(location);
    
    try (TrinoInputStream stream = inputFile.newStream()) {
        // Seek to offset
        stream.seek(offset);
        
        // Read exact number of bytes
        byte[] buffer = new byte[length];
        int totalRead = 0;
        while (totalRead < length) {
            int read = stream.read(buffer, totalRead, length - totalRead);
            if (read == -1) {
                throw new EOFException("Unexpected end of file");
            }
            totalRead += read;
        }
        
        return buffer;
    }
}
```

### Example 5: Directory Listing

```java
public List<String> listMcapFiles(ConnectorSession session, String directoryPath) 
        throws IOException {
    TrinoFileSystem fileSystem = fileSystemFactory.create(session);
    Location directory = Location.of(directoryPath);
    
    List<String> mcapFiles = new ArrayList<>();
    
    try (FileIterator iterator = fileSystem.listFiles(directory)) {
        while (iterator.hasNext()) {
            FileEntry entry = iterator.next();
            Location location = entry.location();
            
            if (location.fileName().endsWith(".mcap")) {
                mcapFiles.add(location.toString());
            }
        }
    }
    
    return mcapFiles;
}
```

### Example 6: Wrapper for Backward Compatibility

If you need to maintain the `FileAccessor` interface temporarily:

```java
public class TrinoFileAccessorAdapter implements FileAccessor {
    private final TrinoFileSystemFactory fileSystemFactory;
    private final ConnectorSession session;
    
    public TrinoFileAccessorAdapter(
            TrinoFileSystemFactory fileSystemFactory,
            ConnectorSession session) {
        this.fileSystemFactory = requireNonNull(fileSystemFactory);
        this.session = requireNonNull(session);
    }
    
    @Override
    public InputStream openFile(String path) throws IOException {
        TrinoFileSystem fileSystem = fileSystemFactory.create(session);
        Location location = Location.of(path);
        TrinoInputFile inputFile = fileSystem.newInputFile(location);
        return inputFile.newStream();
    }
    
    @Override
    public long getFileSize(String path) throws IOException {
        TrinoFileSystem fileSystem = fileSystemFactory.create(session);
        Location location = Location.of(path);
        TrinoInputFile inputFile = fileSystem.newInputFile(location);
        return inputFile.length();
    }
    
    @Override
    public boolean exists(String path) {
        try {
            TrinoFileSystem fileSystem = fileSystemFactory.create(session);
            Location location = Location.of(path);
            TrinoInputFile inputFile = fileSystem.newInputFile(location);
            return inputFile.exists();
        } catch (Exception e) {
            return false;
        }
    }
}
```

---

## Error Handling

### Common Exceptions

1. **FileNotFoundException**
   - Thrown when opening a stream for a non-existent file
   - Consider this instead of calling `exists()` first

2. **EOFException**
   - Thrown by `seek()` if position exceeds file size
   - Indicates attempting to read beyond file bounds

3. **IOException**
   - General I/O errors (network issues, permission denied, etc.)
   - Check underlying cause for specific error types

4. **IllegalArgumentException**
   - Thrown by `Location.of()` for invalid URIs
   - Missing scheme, invalid format, etc.

5. **TrinoFileSystemException**
   - Base exception for filesystem-specific errors
   - Check for `isUnrecoverableException()` to determine retry strategy

### Error Handling Patterns

```java
public void robustFileRead(ConnectorSession session, String path) {
    TrinoFileSystem fileSystem = fileSystemFactory.create(session);
    Location location;
    
    try {
        location = Location.of(path);
    } catch (IllegalArgumentException e) {
        throw new TrinoException(StandardErrorCode.INVALID_FUNCTION_ARGUMENT, 
            "Invalid file path: " + path, e);
    }
    
    TrinoInputFile inputFile = fileSystem.newInputFile(location);
    
    try (TrinoInputStream stream = inputFile.newStream()) {
        // Read file
    } catch (FileNotFoundException e) {
        throw new TrinoException(StandardErrorCode.NOT_FOUND, 
            "File not found: " + path, e);
    } catch (IOException e) {
        if (TrinoFileSystem.isUnrecoverableException(e)) {
            // Don't retry - fail fast
            throw new TrinoException(StandardErrorCode.GENERIC_INTERNAL_ERROR, 
                "Unrecoverable error reading file: " + path, e);
        } else {
            // Potentially retryable error
            throw new TrinoException(StandardErrorCode.GENERIC_USER_ERROR, 
                "Error reading file: " + path, e);
        }
    }
}
```

### "No factory for location" Error

This common error occurs when the filesystem scheme is not enabled in catalog properties.

**Error Message:**
```
IllegalArgumentException: No factory for location: s3://bucket/file
    at io.trino.filesystem.manager.FileSystemModule.lambda$createFileSystemFactory$2
```

**Solution:**
Enable the appropriate filesystem in your catalog properties file:

```properties
# For S3
fs.native-s3.enabled=true

# For Azure
fs.native-azure.enabled=true

# For GCS  
fs.native-gcs.enabled=true

# For local filesystem
fs.native-local.enabled=true

# For HDFS
fs.hadoop.enabled=true
```

---

## Configuration

### Catalog Properties

Add filesystem configuration to your catalog properties file (e.g., `etc/catalog/mcap.properties`):

```properties
connector.name=mcap

# Enable native S3 filesystem
fs.native-s3.enabled=true

# S3 Configuration (optional - uses default credentials if not specified)
s3.region=us-east-1
s3.endpoint=http://localhost:9000
s3.path-style-access=true
s3.aws-access-key=minioadmin
s3.aws-secret-key=minioadmin

# Enable local filesystem support
fs.native-local.enabled=true

# File caching (optional)
fs.cache.enabled=true
fs.cache.max-sizes=10GB
```

### Environment Variables

For AWS credentials, Trino respects standard AWS environment variables:

```bash
export AWS_ACCESS_KEY_ID=your-access-key
export AWS_SECRET_ACCESS_KEY=your-secret-key
export AWS_REGION=us-east-1
```

### Multiple Schemes Support

You can enable multiple filesystem types simultaneously:

```properties
# Enable all filesystem types
fs.native-s3.enabled=true
fs.native-azure.enabled=true
fs.native-gcs.enabled=true
fs.native-local.enabled=true
fs.hadoop.enabled=true
```

Trino will automatically route to the appropriate filesystem based on the URI scheme.

---

## Migration Checklist

- [ ] Add `FileSystemModule` to `McapConnectorFactory`
- [ ] Remove `FileAccessor` binding from connector factory
- [ ] Update `McapMetadataFunction` to inject `TrinoFileSystemFactory`
- [ ] Replace `FileAccessor.openFile()` with `TrinoFileSystem.newInputFile().newStream()`
- [ ] Replace `FileAccessor.getFileSize()` with `TrinoInputFile.length()`
- [ ] Replace `FileAccessor.exists()` with `TrinoInputFile.exists()` or try/catch `FileNotFoundException`
- [ ] Update all string paths to use `Location.of()`
- [ ] Add filesystem configuration to catalog properties
- [ ] Test with local files (`file://` URIs)
- [ ] Test with S3 files (`s3://` URIs)
- [ ] Update error handling to use Trino exceptions
- [ ] Remove `FileAccessor`, `LocalFileAccessor`, `S3FileAccessor`, `CompositeFileAccessor` classes
- [ ] Remove `FileAccessorFactory` class
- [ ] Remove `S3FileAccessorConfig` class
- [ ] Update documentation

---

## Performance Considerations

### 1. Avoid Unnecessary Metadata Calls

**Inefficient:**
```java
if (inputFile.exists()) {
    long size = inputFile.length();
    try (TrinoInputStream stream = inputFile.newStream()) {
        // read
    }
}
```
This makes 3 API calls for S3: HeadObject (exists), HeadObject (length), GetObject (stream)

**Efficient:**
```java
try (TrinoInputStream stream = inputFile.newStream()) {
    // read - will throw FileNotFoundException if doesn't exist
    // size available from stream if needed
}
```
This makes 1 API call: GetObject

### 2. Reuse TrinoFileSystem Instance

Create the filesystem once per session/operation, not per file:

**Good:**
```java
TrinoFileSystem fileSystem = fileSystemFactory.create(session);
for (String path : paths) {
    TrinoInputFile file = fileSystem.newInputFile(Location.of(path));
    // process
}
```

**Bad:**
```java
for (String path : paths) {
    TrinoFileSystem fileSystem = fileSystemFactory.create(session); // Creates new instance each time
    TrinoInputFile file = fileSystem.newInputFile(Location.of(path));
}
```

### 3. Enable File Caching

For frequently accessed files, enable the filesystem cache:

```properties
fs.cache.enabled=true
fs.cache.max-sizes=10GB
```

---

## References

### Official Documentation
- [Trino 479 Documentation](https://trino.io/docs/current/index.html)
- [Object Storage Support](https://trino.io/docs/current/object-storage.html)
- [S3 File System Support](https://trino.io/docs/current/object-storage/file-system-s3.html)
- [Local File System Support](https://trino.io/docs/current/object-storage/file-system-local.html)
- [File System Cache](https://trino.io/docs/current/object-storage/file-system-cache.html)
- [SPI Overview](https://trino.io/docs/current/develop/spi-overview.html)
- [Connectors Development Guide](https://trino.io/docs/current/develop/connectors.html)

### GitHub Issues and Discussions
- [Decouple Trino from Hadoop and Hive codebases #15921](https://github.com/trinodb/trino/issues/15921)
- [Support scheme-less URIs in Local filesystem #25356](https://github.com/trinodb/trino/issues/25356)
- [Disable legacy filesystem implementation by default #23343](https://github.com/trinodb/trino/pull/23343)
- [Reduce FileSystem calls in LinePageSourceFactory #18959](https://github.com/trinodb/trino/pull/18959)

### Source Code Examples
- [IcebergConnectorFactory](https://github.com/trinodb/trino/blob/master/plugin/trino-iceberg/src/main/java/io/trino/plugin/iceberg/IcebergConnectorFactory.java)
- [DefaultIcebergFileSystemFactory](https://github.com/trinodb/trino/blob/master/plugin/trino-iceberg/src/main/java/io/trino/plugin/iceberg/DefaultIcebergFileSystemFactory.java)
- [IcebergFileWriterFactory](https://github.com/trinodb/trino/blob/master/plugin/trino-iceberg/src/main/java/io/trino/plugin/iceberg/IcebergFileWriterFactory.java)

---

## Next Steps

1. **Phase 1: Setup**
   - Add `FileSystemModule` to `McapConnectorFactory`
   - Configure catalog properties with filesystem support

2. **Phase 2: Component Migration**
   - Update `McapMetadataFunction` to use `TrinoFileSystemFactory`
   - Migrate file reading logic to use `TrinoFileSystem` API

3. **Phase 3: Testing**
   - Test with local files
   - Test with S3/MinIO
   - Performance testing and optimization

4. **Phase 4: Cleanup**
   - Remove old `FileAccessor` interfaces and implementations
   - Update documentation
   - Remove S3-specific configuration classes

---

## Conclusion

The migration to Trino's native `TrinoFileSystem` API will provide:

1. **Better Integration**: Native Trino filesystem support with consistent behavior
2. **Simplified Code**: Remove custom S3 client management and configuration
3. **Enhanced Features**: Built-in caching, connection pooling, and monitoring
4. **Improved Security**: Integrated authentication and encryption support
5. **Future Compatibility**: Aligned with Trino's architectural direction

The API is well-designed with clear separation of concerns:
- `TrinoFileSystemFactory` creates filesystem instances per session/identity
- `TrinoFileSystem` provides file operations
- `Location` handles URI parsing and path manipulation
- `TrinoInputFile` represents file handles with metadata
- `TrinoInputStream` provides seekable stream access

This migration is straightforward and follows patterns used by official Trino connectors (Iceberg, Delta Lake, Hive).
