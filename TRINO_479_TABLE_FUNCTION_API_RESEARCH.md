# Trino 479 Table Function API Research

## Overview

This document provides comprehensive research on implementing table functions in Trino 479, based on official documentation, source code analysis, and practical examples.

---

## 1. AbstractConnectorTableFunction

### Purpose
`AbstractConnectorTableFunction` is the base class for declaring custom table functions in Trino connectors.

### Constructor Signature
```java
public AbstractConnectorTableFunction(
    String schemaName,           // Schema for function organization and resolution
    String functionName,          // The function name
    List<ArgumentSpecification> arguments,  // Function arguments
    Descriptor returnedType      // Return type descriptor
)
```

### Basic Example
```java
package io.trino.plugin.mcap;

import io.trino.spi.ptf.AbstractConnectorTableFunction;
import io.trino.spi.ptf.Argument;
import io.trino.spi.ptf.ConnectorTableFunctionHandle;
import io.trino.spi.ptf.Descriptor;
import io.trino.spi.ptf.ScalarArgument;
import io.trino.spi.ptf.ScalarArgumentSpecification;
import io.trino.spi.ptf.TableFunctionAnalysis;
import io.trino.spi.connector.ConnectorSession;
import io.trino.spi.connector.ConnectorTransactionHandle;

import java.util.List;
import java.util.Map;

import static io.trino.spi.ptf.ReturnTypeSpecification.GENERIC_TABLE;
import static io.trino.spi.type.VarcharType.VARCHAR;

public class McapMetadataFunction
        extends AbstractConnectorTableFunction
{
    private final FileAccessor fileAccessor;

    public McapMetadataFunction(FileAccessor fileAccessor)
    {
        super(
            "system",                    // Schema name
            "mcap_metadata",             // Function name
            List.of(
                ScalarArgumentSpecification.builder()
                    .name("PATH")
                    .type(VARCHAR)
                    .build()
            ),
            GENERIC_TABLE               // Return type (defined in analyze())
        );
        this.fileAccessor = fileAccessor;
    }

    @Override
    public TableFunctionAnalysis analyze(
            ConnectorSession session,
            ConnectorTransactionHandle transaction,
            Map<String, Argument> arguments)
    {
        // Implementation in next section
    }
}
```

---

## 2. Required Method: analyze()

### Purpose
The `analyze()` method executes during query analysis phase and:
- Validates argument values
- Determines dynamic return row types
- Creates the `ConnectorTableFunctionHandle` for subsequent processing

### Method Signature
```java
@Override
public TableFunctionAnalysis analyze(
        ConnectorSession session,
        ConnectorTransactionHandle transaction,
        Map<String, Argument> arguments)
```

### Complete Implementation Example
```java
@Override
public TableFunctionAnalysis analyze(
        ConnectorSession session,
        ConnectorTransactionHandle transaction,
        Map<String, Argument> arguments)
{
    // 1. Extract and validate arguments
    ScalarArgument pathArg = (ScalarArgument) arguments.get("PATH");
    String filePath = ((Slice) pathArg.getValue()).toStringUtf8();
    
    if (filePath == null || filePath.isEmpty()) {
        throw new TrinoException(INVALID_FUNCTION_ARGUMENT, 
            "PATH argument cannot be null or empty");
    }

    // 2. Define return type structure
    List<Descriptor.Field> fields = List.of(
        new Descriptor.Field("file_path", Optional.of(VARCHAR)),
        new Descriptor.Field("file_size_bytes", Optional.of(BIGINT)),
        new Descriptor.Field("message_count", Optional.of(BIGINT)),
        new Descriptor.Field("start_time_ns", Optional.of(BIGINT)),
        new Descriptor.Field("end_time_ns", Optional.of(BIGINT)),
        new Descriptor.Field("channels", Optional.of(
            new ArrayType(RowType.from(List.of(
                new RowType.Field(Optional.of("id"), INTEGER),
                new RowType.Field(Optional.of("topic"), VARCHAR),
                new RowType.Field(Optional.of("encoding"), VARCHAR),
                new RowType.Field(Optional.of("schema_id"), INTEGER),
                new RowType.Field(Optional.of("schema_name"), VARCHAR)
            )))
        )),
        new Descriptor.Field("metadata", Optional.of(
            new MapType(VARCHAR, new MapType(VARCHAR, VARCHAR), TYPE_OPERATORS)
        ))
    );

    Descriptor returnedType = new Descriptor(fields);

    // 3. Create handle for processing phase
    McapMetadataFunctionHandle handle = new McapMetadataFunctionHandle(filePath);

    // 4. Return analysis result
    return TableFunctionAnalysis.builder()
        .returnedType(returnedType)
        .handle(handle)
        .build();
}
```

### Argument Types

#### Scalar Arguments
```java
ScalarArgumentSpecification.builder()
    .name("COLUMN_COUNT")
    .type(INTEGER)
    .defaultValue(2)        // Optional
    .build()
```

#### Descriptor Arguments
```java
DescriptorArgumentSpecification.builder()
    .name("SCHEMA")
    .defaultValue(null)     // Can be null
    .build()
```

#### Table Arguments
```java
TableArgumentSpecification.builder()
    .name("INPUT")
    .rowSemantics()             // Or setSemantics()
    .pruneWhenEmpty()           // Or keepWhenEmpty()
    .passThroughColumns()
    .build()
```

---

## 3. ConnectorTableFunctionHandle

### Purpose
A marker interface that carries information from analysis to processing phases in an opaque manner.

### Implementation Example
```java
package io.trino.plugin.mcap;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.trino.spi.connector.ConnectorTableFunctionHandle;

import java.util.Objects;

public class McapMetadataFunctionHandle
        implements ConnectorTableFunctionHandle
{
    private final String filePath;

    @JsonCreator
    public McapMetadataFunctionHandle(
            @JsonProperty("filePath") String filePath)
    {
        this.filePath = filePath;
    }

    @JsonProperty
    public String getFilePath()
    {
        return filePath;
    }

    @Override
    public boolean equals(Object o)
    {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;
        McapMetadataFunctionHandle that = (McapMetadataFunctionHandle) o;
        return Objects.equals(filePath, that.filePath);
    }

    @Override
    public int hashCode()
    {
        return Objects.hash(filePath);
    }

    @Override
    public String toString()
    {
        return "McapMetadataFunctionHandle{filePath='" + filePath + "'}";
    }
}
```

**Key Requirements:**
- Implement `ConnectorTableFunctionHandle` interface
- Add `@JsonCreator` and `@JsonProperty` annotations for serialization
- Implement `equals()` and `hashCode()`

---

## 4. TableFunctionSplitProcessor vs TableFunctionDataProcessor

### When to Use Each

#### TableFunctionSplitProcessor
**Use when:** Your table function is a **source operator** (no table arguments)
- Processes splits (enables task distribution across workers)
- Each split represents a subtask
- Connector must provide a `ConnectorSplitSource`

**Example:** Reading from external files, databases, or APIs

#### TableFunctionDataProcessor
**Use when:** Your table function has **table arguments**
- Processes pages of input data
- Transforms or filters incoming data

**Example:** Row-level transformations, filtering operations

### TableFunctionSplitProcessor Implementation

```java
package io.trino.plugin.mcap;

import io.trino.spi.Page;
import io.trino.spi.connector.ConnectorSession;
import io.trino.spi.connector.ConnectorSplit;
import io.trino.spi.ptf.TableFunctionProcessorState;
import io.trino.spi.ptf.TableFunctionSplitProcessor;

public class McapMetadataFunctionProcessor
        implements TableFunctionSplitProcessor
{
    private final FileAccessor fileAccessor;
    private boolean finished = false;

    public McapMetadataFunctionProcessor(FileAccessor fileAccessor)
    {
        this.fileAccessor = fileAccessor;
    }

    @Override
    public TableFunctionProcessorState process(
            ConnectorSession session,
            ConnectorSplit split,
            Page input)
    {
        if (finished) {
            return TableFunctionProcessorState.Finished.FINISHED;
        }

        // 1. Extract handle from split
        McapMetadataFunctionSplit mcapSplit = (McapMetadataFunctionSplit) split;
        String filePath = mcapSplit.getFilePath();

        // 2. Process the file
        try {
            McapReader reader = new McapReader(fileAccessor.openFile(filePath));
            McapMetadata metadata = reader.readMetadata();

            // 3. Convert to Trino Page
            Page outputPage = buildPage(metadata);

            finished = true;

            // 4. Return processed state
            return TableFunctionProcessorState.Processed.produced(outputPage);
        }
        catch (Exception e) {
            throw new RuntimeException("Failed to process MCAP file: " + filePath, e);
        }
    }

    private Page buildPage(McapMetadata metadata)
    {
        // Implementation in next section
    }
}
```

### TableFunctionProcessorState

The processor returns one of these states:

#### Finished
```java
TableFunctionProcessorState.Finished.FINISHED
```
Indicates processing is complete, no more pages will be produced.

#### Processed
```java
// Produced output without consuming input
TableFunctionProcessorState.Processed.produced(Page page)

// Used input and produced output
TableFunctionProcessorState.Processed.usedInputAndProduced(Page page)

// Used input without producing output
TableFunctionProcessorState.Processed.usedInput()
```

---

## 5. Building Trino Pages with Complex Types

### Type System Overview

Trino types you'll commonly use:
- **Simple types:** `VARCHAR`, `BIGINT`, `INTEGER`, `DOUBLE`, `BOOLEAN`
- **Complex types:** `ArrayType`, `RowType`, `MapType`

### PageBuilder Pattern

```java
import io.trino.spi.Page;
import io.trino.spi.PageBuilder;
import io.trino.spi.block.BlockBuilder;
import io.trino.spi.type.ArrayType;
import io.trino.spi.type.MapType;
import io.trino.spi.type.RowType;
import io.trino.spi.type.Type;
import io.airlift.slice.Slices;

import java.util.List;

import static io.trino.spi.type.BigintType.BIGINT;
import static io.trino.spi.type.IntegerType.INTEGER;
import static io.trino.spi.type.VarcharType.VARCHAR;
```

### Complete Page Building Example

```java
private Page buildPage(McapMetadata metadata)
{
    // 1. Define the output types (must match analyze() return type)
    RowType channelRowType = RowType.from(List.of(
        new RowType.Field(Optional.of("id"), INTEGER),
        new RowType.Field(Optional.of("topic"), VARCHAR),
        new RowType.Field(Optional.of("encoding"), VARCHAR),
        new RowType.Field(Optional.of("schema_id"), INTEGER),
        new RowType.Field(Optional.of("schema_name"), VARCHAR)
    ));
    
    ArrayType channelsArrayType = new ArrayType(channelRowType);
    MapType innerMapType = new MapType(VARCHAR, VARCHAR, TYPE_OPERATORS);
    MapType outerMapType = new MapType(VARCHAR, innerMapType, TYPE_OPERATORS);

    List<Type> outputTypes = List.of(
        VARCHAR,              // file_path
        BIGINT,               // file_size_bytes
        BIGINT,               // message_count
        BIGINT,               // start_time_ns
        BIGINT,               // end_time_ns
        channelsArrayType,    // channels
        outerMapType          // metadata
    );

    // 2. Create PageBuilder
    PageBuilder pageBuilder = new PageBuilder(outputTypes);
    pageBuilder.declarePosition();

    // 3. Build each column
    int channelIndex = 0;

    // Column 0: file_path (VARCHAR)
    BlockBuilder filePathBuilder = pageBuilder.getBlockBuilder(channelIndex++);
    VARCHAR.writeSlice(filePathBuilder, Slices.utf8Slice(metadata.getFilePath()));

    // Column 1: file_size_bytes (BIGINT)
    BlockBuilder fileSizeBuilder = pageBuilder.getBlockBuilder(channelIndex++);
    BIGINT.writeLong(fileSizeBuilder, metadata.getFileSizeBytes());

    // Column 2: message_count (BIGINT)
    BlockBuilder messageCountBuilder = pageBuilder.getBlockBuilder(channelIndex++);
    BIGINT.writeLong(messageCountBuilder, metadata.getMessageCount());

    // Column 3: start_time_ns (BIGINT)
    BlockBuilder startTimeBuilder = pageBuilder.getBlockBuilder(channelIndex++);
    BIGINT.writeLong(startTimeBuilder, metadata.getStartTimeNs());

    // Column 4: end_time_ns (BIGINT)
    BlockBuilder endTimeBuilder = pageBuilder.getBlockBuilder(channelIndex++);
    BIGINT.writeLong(endTimeBuilder, metadata.getEndTimeNs());

    // Column 5: channels (ARRAY<ROW>)
    BlockBuilder channelsBuilder = pageBuilder.getBlockBuilder(channelIndex++);
    buildChannelsArray(channelsBuilder, channelRowType, metadata.getChannels());

    // Column 6: metadata (MAP<VARCHAR, MAP<VARCHAR, VARCHAR>>)
    BlockBuilder metadataBuilder = pageBuilder.getBlockBuilder(channelIndex++);
    buildNestedMap(metadataBuilder, outerMapType, innerMapType, metadata.getMetadata());

    // 4. Build and return the Page
    return pageBuilder.build();
}
```

### Building VARCHAR Columns

```java
// Write a string
VARCHAR.writeSlice(blockBuilder, Slices.utf8Slice("my string"));

// Write null
blockBuilder.appendNull();
```

### Building BIGINT/INTEGER Columns

```java
// Write a long/int
BIGINT.writeLong(blockBuilder, 12345L);
INTEGER.writeLong(blockBuilder, 123);

// Write null
blockBuilder.appendNull();
```

### Building ARRAY Columns

```java
private void buildChannelsArray(
        BlockBuilder arrayBuilder,
        RowType rowType,
        List<Channel> channels)
{
    if (channels == null || channels.isEmpty()) {
        arrayBuilder.appendNull();
        return;
    }

    // Begin array entry
    BlockBuilder arrayElementBuilder = arrayBuilder.beginBlockEntry();

    // Add each row to the array
    for (Channel channel : channels) {
        BlockBuilder rowBuilder = arrayElementBuilder.beginBlockEntry();
        
        // Field 0: id (INTEGER)
        INTEGER.writeLong(rowBuilder, channel.getChannelId());
        
        // Field 1: topic (VARCHAR)
        VARCHAR.writeSlice(rowBuilder, Slices.utf8Slice(channel.getTopic()));
        
        // Field 2: encoding (VARCHAR)
        VARCHAR.writeSlice(rowBuilder, Slices.utf8Slice(channel.getMessageEncoding()));
        
        // Field 3: schema_id (INTEGER)
        INTEGER.writeLong(rowBuilder, channel.getSchemaId());
        
        // Field 4: schema_name (VARCHAR)
        VARCHAR.writeSlice(rowBuilder, Slices.utf8Slice(channel.getSchemaName()));
        
        arrayElementBuilder.closeEntry();
    }

    // Close array entry
    arrayBuilder.closeEntry();
}
```

### Building ROW Columns

```java
private void buildRow(BlockBuilder rowBuilder, RowType rowType, Object... values)
{
    BlockBuilder singleRowBuilder = rowBuilder.beginBlockEntry();
    
    List<Type> fieldTypes = rowType.getTypeParameters();
    for (int i = 0; i < values.length; i++) {
        Type fieldType = fieldTypes.get(i);
        Object value = values[i];
        
        if (value == null) {
            singleRowBuilder.appendNull();
        }
        else if (fieldType.equals(VARCHAR)) {
            VARCHAR.writeSlice(singleRowBuilder, Slices.utf8Slice((String) value));
        }
        else if (fieldType.equals(BIGINT)) {
            BIGINT.writeLong(singleRowBuilder, (Long) value);
        }
        else if (fieldType.equals(INTEGER)) {
            INTEGER.writeLong(singleRowBuilder, (Integer) value);
        }
        // Add more types as needed
    }
    
    rowBuilder.closeEntry();
}
```

### Building MAP Columns

```java
// Simple MAP<VARCHAR, VARCHAR>
private void buildSimpleMap(
        BlockBuilder mapBuilder,
        MapType mapType,
        Map<String, String> data)
{
    if (data == null || data.isEmpty()) {
        mapBuilder.appendNull();
        return;
    }

    BlockBuilder mapEntryBuilder = mapBuilder.beginBlockEntry();
    
    for (Map.Entry<String, String> entry : data.entrySet()) {
        // Write key
        VARCHAR.writeSlice(mapEntryBuilder, Slices.utf8Slice(entry.getKey()));
        
        // Write value
        if (entry.getValue() == null) {
            mapEntryBuilder.appendNull();
        }
        else {
            VARCHAR.writeSlice(mapEntryBuilder, Slices.utf8Slice(entry.getValue()));
        }
    }
    
    mapBuilder.closeEntry();
}
```

### Building Nested MAP<VARCHAR, MAP<VARCHAR, VARCHAR>>

```java
private void buildNestedMap(
        BlockBuilder outerMapBuilder,
        MapType outerMapType,
        MapType innerMapType,
        Map<String, Map<String, String>> nestedData)
{
    if (nestedData == null || nestedData.isEmpty()) {
        outerMapBuilder.appendNull();
        return;
    }

    BlockBuilder outerMapEntryBuilder = outerMapBuilder.beginBlockEntry();
    
    for (Map.Entry<String, Map<String, String>> outerEntry : nestedData.entrySet()) {
        // Write outer key
        VARCHAR.writeSlice(outerMapEntryBuilder, Slices.utf8Slice(outerEntry.getKey()));
        
        // Write inner map as value
        Map<String, String> innerMap = outerEntry.getValue();
        if (innerMap == null) {
            outerMapEntryBuilder.appendNull();
        }
        else {
            BlockBuilder innerMapBuilder = outerMapEntryBuilder.beginBlockEntry();
            
            for (Map.Entry<String, String> innerEntry : innerMap.entrySet()) {
                // Write inner key
                VARCHAR.writeSlice(innerMapBuilder, Slices.utf8Slice(innerEntry.getKey()));
                
                // Write inner value
                if (innerEntry.getValue() == null) {
                    innerMapBuilder.appendNull();
                }
                else {
                    VARCHAR.writeSlice(innerMapBuilder, Slices.utf8Slice(innerEntry.getValue()));
                }
            }
            
            outerMapEntryBuilder.closeEntry();
        }
    }
    
    outerMapBuilder.closeEntry();
}
```

### Alternative: Using Type.writeObject()

The modern recommended approach uses `Type.writeObject()`:

```java
// For simple types
VARCHAR.writeObject(blockBuilder, Slices.utf8Slice("value"));
BIGINT.writeObject(blockBuilder, 123L);

// For complex types, you need to build the block first, then write it
Block innerBlock = buildInnerBlock();
arrayType.writeObject(blockBuilder, innerBlock);
```

---

## 6. Connector Integration

### Registering the Table Function

Update your connector to return the table function:

```java
package io.trino.plugin.mcap;

import io.trino.spi.connector.Connector;
import io.trino.spi.connector.ConnectorMetadata;
import io.trino.spi.connector.ConnectorSession;
import io.trino.spi.connector.ConnectorTableFunction;
import io.trino.spi.connector.ConnectorTransactionHandle;
import io.trino.spi.transaction.IsolationLevel;

import java.util.Set;

import static java.util.Objects.requireNonNull;

public class McapConnector
        implements Connector
{
    private final FileAccessor fileAccessor;

    public McapConnector(FileAccessor fileAccessor)
    {
        this.fileAccessor = requireNonNull(fileAccessor, "fileAccessor is null");
    }

    @Override
    public ConnectorTransactionHandle beginTransaction(IsolationLevel isolationLevel, boolean readOnly, boolean autoCommit)
    {
        return McapTransactionHandle.INSTANCE;
    }

    @Override
    public ConnectorMetadata getMetadata(ConnectorSession session, ConnectorTransactionHandle transaction)
    {
        return new McapMetadata();
    }

    @Override
    public Set<ConnectorTableFunction> getTableFunctions()
    {
        return Set.of(new McapMetadataFunction(fileAccessor));
    }

    @Override
    public void shutdown()
    {
        // No resources to clean up
    }
}
```

---

## 7. Complete Implementation Checklist

### Classes to Implement

1. **McapMetadataFunction** extends `AbstractConnectorTableFunction`
   - Define constructor with schema, name, arguments, return type
   - Implement `analyze()` method

2. **McapMetadataFunctionHandle** implements `ConnectorTableFunctionHandle`
   - Store analysis results (e.g., file path)
   - Add JSON serialization annotations

3. **McapMetadataFunctionProcessor** implements `TableFunctionSplitProcessor`
   - Implement `process()` method
   - Build and return Trino Pages

4. **McapMetadataFunctionSplit** implements `ConnectorSplit`
   - Represents a unit of work
   - Contains file path or other split information

5. **McapMetadataFunctionSplitSource** implements `ConnectorSplitSource`
   - Generates splits for the table function
   - Returns splits to be processed

### Required Imports

```java
// SPI core
import io.trino.spi.connector.ConnectorSession;
import io.trino.spi.connector.ConnectorTableFunctionHandle;
import io.trino.spi.connector.ConnectorTransactionHandle;

// Table function API
import io.trino.spi.ptf.AbstractConnectorTableFunction;
import io.trino.spi.ptf.Argument;
import io.trino.spi.ptf.ConnectorTableFunction;
import io.trino.spi.ptf.Descriptor;
import io.trino.spi.ptf.ScalarArgument;
import io.trino.spi.ptf.ScalarArgumentSpecification;
import io.trino.spi.ptf.TableFunctionAnalysis;
import io.trino.spi.ptf.TableFunctionProcessorState;
import io.trino.spi.ptf.TableFunctionSplitProcessor;

// Types
import io.trino.spi.type.ArrayType;
import io.trino.spi.type.MapType;
import io.trino.spi.type.RowType;
import io.trino.spi.type.Type;
import static io.trino.spi.type.BigintType.BIGINT;
import static io.trino.spi.type.IntegerType.INTEGER;
import static io.trino.spi.type.VarcharType.VARCHAR;

// Page building
import io.trino.spi.Page;
import io.trino.spi.PageBuilder;
import io.trino.spi.block.BlockBuilder;

// Utilities
import io.airlift.slice.Slice;
import io.airlift.slice.Slices;
import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;

// Return type specification
import static io.trino.spi.ptf.ReturnTypeSpecification.GENERIC_TABLE;
```

---

## 8. Example Usage in SQL

Once implemented, your table function can be used like this:

```sql
-- Query the table function
SELECT * 
FROM TABLE(mcap.system.mcap_metadata(PATH => 's3://bucket/file.mcap'));

-- Access nested fields
SELECT 
    file_path,
    file_size_bytes,
    message_count,
    cardinality(channels) as channel_count,
    metadata['key1']['subkey1'] as metadata_value
FROM TABLE(mcap.system.mcap_metadata(PATH => 's3://bucket/file.mcap'));

-- UNNEST channels array
SELECT 
    m.file_path,
    c.id,
    c.topic,
    c.encoding,
    c.schema_name
FROM TABLE(mcap.system.mcap_metadata(PATH => 's3://bucket/file.mcap')) m
CROSS JOIN UNNEST(m.channels) AS c(id, topic, encoding, schema_id, schema_name);
```

---

## 9. Key API Requirements Summary

### AbstractConnectorTableFunction
- Constructor: 4 parameters (schema, name, arguments, return type)
- Method: `analyze()` - validates and returns `TableFunctionAnalysis`

### TableFunctionAnalysis
- Built with: `TableFunctionAnalysis.builder()`
- Contains: `returnedType()`, `handle()`

### TableFunctionSplitProcessor
- Method: `process()` - returns `TableFunctionProcessorState`
- States: `Finished.FINISHED`, `Processed.produced()`, etc.

### Page Building Pattern
1. Define output types (must match `analyze()`)
2. Create `PageBuilder` with types
3. Call `declarePosition()`
4. Write to each column's BlockBuilder
5. Call `pageBuilder.build()`

### Complex Type Building
- **Arrays**: `beginBlockEntry()`, add elements, `closeEntry()`
- **Rows**: `beginBlockEntry()`, write fields in order, `closeEntry()`
- **Maps**: `beginBlockEntry()`, write key-value pairs, `closeEntry()`
- **Nested types**: Recursively apply the pattern

---

## Sources and References

- [Trino 479 Table Functions Documentation](https://trino.io/docs/current/develop/table-functions.html)
- [Trino 479 Connectors Documentation](https://trino.io/docs/current/develop/connectors.html)
- [Trino 479 Functions Development](https://trino.io/docs/current/develop/functions.html)
- [Query Pass-Through PR #12325](https://github.com/trinodb/trino/pull/12325)
- [BlockBuilder API Javadoc](https://javadoc.io/static/io.trino/trino-spi/399/io/trino/spi/block/BlockBuilder.html)
- [RowType Examples](https://programtalk.com/java-more-examples/io.trino.spi.type.RowType/)
- [Table Function Issue #18712](https://github.com/trinodb/trino/issues/18712)
- [Array Type User Defined Functions Issue #12660](https://github.com/trinodb/trino/issues/12660)
- [BlockBuilder Improvements PR #10602](https://github.com/trinodb/trino/pull/10602)

---

## Additional Notes

### Type Operators for Complex Types

When creating `MapType`, you need `TypeOperators`:

```java
import io.trino.spi.type.TypeOperators;

private static final TypeOperators TYPE_OPERATORS = new TypeOperators();

MapType mapType = new MapType(VARCHAR, VARCHAR, TYPE_OPERATORS);
```

### Error Handling

```java
import io.trino.spi.TrinoException;
import static io.trino.spi.StandardErrorCode.INVALID_FUNCTION_ARGUMENT;

throw new TrinoException(INVALID_FUNCTION_ARGUMENT, "Error message");
```

### Null Handling

Always check for nulls and use `appendNull()`:

```java
if (value == null) {
    blockBuilder.appendNull();
}
else {
    // Write actual value
}
```

---

## End of Research Document

This document provides all the necessary API information, method signatures, and code examples needed to implement a table function in Trino 479.
