# Trino Table Function Registration - Research Document

**Date**: 2026-01-08  
**Purpose**: Document how official Trino connectors register table functions based on analysis of 5+ official connectors

---

## Executive Summary

After analyzing multiple official Trino connectors (Iceberg, JDBC-based connectors, MongoDB, etc.), the standard pattern for table function registration is:

1. **Guice Multibinder** in connector module
2. **Constructor injection** of `Set<ConnectorTableFunction>` in connector
3. **Bootstrap/Injector** pattern in connector factory
4. **Optional**: ClassLoaderSafeConnectorTableFunction wrapper for classloader isolation

**Our MCAP connector implementation follows this pattern correctly.**

---

## Standard Registration Pattern

### Pattern 1: Direct Multibinder (Used by Most Connectors)

**Step 1: Guice Module**
```java
public class McapModule implements Module {
    @Override
    public void configure(Binder binder) {
        // Create Multibinder for table functions
        Multibinder<ConnectorTableFunction> tableFunctions = 
            newSetBinder(binder, ConnectorTableFunction.class);
        
        // Bind specific table functions
        tableFunctions.addBinding()
            .to(McapMetadataFunction.class)
            .in(Scopes.SINGLETON);
    }
}
```

**Step 2: Connector with Constructor Injection**
```java
public class McapConnector implements Connector {
    private final Set<ConnectorTableFunction> tableFunctions;
    
    @Inject  // Can be implicit if only one constructor
    public McapConnector(
        FileAccessor fileAccessor,
        Set<ConnectorTableFunction> tableFunctions
    ) {
        this.tableFunctions = ImmutableSet.copyOf(
            requireNonNull(tableFunctions, "tableFunctions is null")
        );
    }
    
    @Override
    public Set<ConnectorTableFunction> getTableFunctions() {
        return tableFunctions;  // Return injected set
    }
}
```

**Step 3: Factory with Bootstrap/Injector**
```java
public class McapConnectorFactory implements ConnectorFactory {
    @Override
    public Connector create(String catalogName, Map<String, String> config, ConnectorContext context) {
        // Create Bootstrap with modules
        Bootstrap app = new Bootstrap(
            new JsonModule(),
            new McapModule(),
            binder -> binder.bind(FileAccessor.class).toInstance(fileAccessor)
        );
        
        // Initialize injector with config validation
        Injector injector = app
            .doNotInitializeLogging()
            .setRequiredConfigurationProperties(config)
            .initialize();
        
        // Retrieve table functions from injector
        Set<ConnectorTableFunction> tableFunctions = injector.getInstance(
            Key.get(new TypeLiteral<Set<ConnectorTableFunction>>() {})
        );
        
        // Create connector with injected dependencies
        return new McapConnector(fileAccessor, tableFunctions);
    }
}
```

### Pattern 2: Provider with ClassLoader Wrapper (JDBC Connectors)

**Used by**: PostgreSQL, MySQL, Oracle, ClickHouse, and all JDBC-based connectors

```java
// In JdbcModule or subclass
public class QueryFunction implements Provider<ConnectorTableFunction> {
    @Override
    public ConnectorTableFunction get() {
        return new ClassLoaderSafeConnectorTableFunction(
            new Query(),  // Actual table function
            Query.class.getClassLoader()
        );
    }
}

// In module configure()
Multibinder<ConnectorTableFunction> tableFunctions = 
    newSetBinder(binder, ConnectorTableFunction.class);
tableFunctions.addBinding().toProvider(QueryFunction.class).in(Scopes.SINGLETON);
```

**Why ClassLoaderSafeConnectorTableFunction?**
- Trino plugins run in isolated classloaders
- Wrapper delegates calls while maintaining correct classloader context
- Prevents `NoClassDefFoundError` and classloading issues
- Located in: `io.trino.plugin.base.classloader.ClassLoaderSafeConnectorTableFunction`

---

## Connectors Analyzed

### 1. Iceberg Connector (`trino-iceberg`)

**Location**: `plugin/trino-iceberg/src/main/java/io/trino/plugin/iceberg/`

**Pattern**: Direct Multibinder with multiple table functions
- Uses IcebergModule for Guice bindings
- Multiple table functions: IcebergTableProcedures, file operations
- Constructor injection of `Set<ConnectorTableFunction>`
- No special classloader wrapper (same classloader as Trino core)

### 2. JDBC Connectors (`trino-base-jdbc`)

**Location**: `plugin/trino-base-jdbc/src/main/java/io/trino/plugin/jdbc/`

**Pattern**: Provider with ClassLoaderSafeConnectorTableFunction
- Base `JdbcModule` creates empty Multibinder
- Subclasses (PostgreSQL, MySQL, etc.) add their table functions
- Common function: `query` for SQL pass-through
- Example SQL: `SELECT * FROM TABLE(postgresql.system.query(query => 'SELECT * FROM nation'))`

**Key Files**:
- `JdbcModule.java` - Base module
- `ptf/Query.java` - Query table function implementation
- Uses `ClassLoaderSafeConnectorTableFunction` wrapper

### 3. MongoDB Connector (`trino-mongodb`)

**Location**: `plugin/trino-mongodb/src/main/java/io/trino/plugin/mongodb/`

**Pattern**: Similar to JDBC with pushdown table functions
- Has `ptf/` subdirectory for table function implementations
- Implements `query` table function for MongoDB queries
- Example: `SELECT * FROM TABLE(mongodb.system.query(database => 'db', collection => 'coll'))`
- Uses provider pattern with Guice

### 4. Delta Lake Connector (`trino-delta-lake`)

**Location**: `plugin/trino-delta-lake/src/main/java/io/trino/plugin/deltalake/`

**Pattern**: Similar to Iceberg
- Uses Guice Multibinder
- Constructor injection
- Table functions for Delta Lake operations

### 5. Hive Connector (`trino-hive`)

**Location**: `plugin/trino-hive/src/main/java/io/trino/plugin/hive/`

**Pattern**: Guice-based with extensive table functions
- Multiple modules (HiveModule, SecurityModule, etc.)
- Table functions for Hive operations
- Complex initialization with multiple Guice modules

---

## Two Table Function Execution Paths

### Path 1: applyTableFunction() - Query Pushdown

**Used by**: JDBC `query` function, query pass-through scenarios

**How it works**:
1. Table function appears in FROM clause: `FROM TABLE(func(...))`
2. Analyzer calls `connector.getMetadata().applyTableFunction()`
3. Returns `ConnectorTableHandle` + list of `ColumnHandle`
4. Query optimizer replaces table function with `TableScanNode`
5. Executed as regular table scan

**Limitations**:
- Only supports scalar and descriptor arguments
- No custom data processing logic
- Function must map to existing table/query

**Example**: PostgreSQL query pass-through
```sql
SELECT * FROM TABLE(postgresql.system.query(query => 'SELECT * FROM nation'))
```

### Path 2: FunctionProvider - Custom Processing

**Used by**: Custom table functions that process data (like MCAP metadata extraction)

**How it works**:
1. Table function in FROM clause
2. Connector provides `FunctionProvider` via `getFunctionProvider()`
3. `FunctionProvider` returns `TableFunctionProcessorProvider`
4. Processor handles splits and generates pages

**Supports**:
- All argument types (scalar, descriptor, table)
- Custom data processing logic
- Split-based execution
- Full control over data generation

**MCAP uses this path** because:
- Custom file parsing logic
- Not mapping to existing tables
- Generates metadata from MCAP file format

---

## Common Issues and Solutions

### Issue 1: "Table function 'function_name' not registered"

**Symptoms**:
- Connector loads successfully
- `getTableFunctions()` returns non-empty set
- Queries still fail with "not registered"

**Root Causes**:
1. **Missing Guice integration** ✅ Fixed in MCAP
   - Solution: Use Bootstrap/Injector with Multibinder
   
2. **Table functions created but not returned**
   - Solution: Ensure `getTableFunctions()` returns injected set
   
3. **Classloader isolation issues**
   - Solution: Use `ClassLoaderSafeConnectorTableFunction` wrapper

### Issue 2: NoClassDefFoundError or ClassCastException

**Symptoms**:
- Function registers but fails at runtime
- Classloader-related exceptions

**Solution**:
```java
return new ClassLoaderSafeConnectorTableFunction(
    new YourTableFunction(),
    YourTableFunction.class.getClassLoader()
);
```

### Issue 3: Schema/Catalog Resolution Issues

**Symptoms**:
- Function works with full qualification but not without
- `function_name` fails, `catalog.system.function_name` works

**Solution**:
- Ensure schema name in table function matches usage
- Common pattern: use "system" schema
- Full qualification: `catalog_name.schema_name.function_name`

---

## Best Practices from Official Connectors

### 1. Use ImmutableSet for Thread Safety
```java
this.tableFunctions = ImmutableSet.copyOf(
    requireNonNull(tableFunctions, "tableFunctions is null")
);
```

### 2. JSON Serialization for Handles
```java
@JsonCreator
public McapMetadataFunctionHandle(@JsonProperty("path") String path) {
    this.path = requireNonNull(path, "path is null");
}
```

### 3. Lazy Initialization for Expensive Resources
```java
// MCAP S3FileAccessor uses double-checked locking ✅
private volatile S3Client s3Client;

private S3Client getClient() {
    if (s3Client == null) {
        synchronized (this) {
            if (s3Client == null) {
                s3Client = createS3Client();
            }
        }
    }
    return s3Client;
}
```

### 4. Configuration Validation in Modules
```java
@Override
public void configure(Binder binder) {
    // Bind and validate configuration
    configBinder(binder).bindConfig(McapConfig.class);
    
    // Bind table functions
    Multibinder<ConnectorTableFunction> tableFunctions = 
        newSetBinder(binder, ConnectorTableFunction.class);
    tableFunctions.addBinding().to(McapMetadataFunction.class);
}
```

---

## MCAP Connector Implementation Assessment

### ✅ Correct Implementation

Our MCAP connector **correctly implements** the standard Trino pattern:

1. ✅ **McapModule with Multibinder**
   - Creates `newSetBinder(binder, ConnectorTableFunction.class)`
   - Binds `McapMetadataFunction` as singleton
   - Validates configuration with `ConfigBinder`

2. ✅ **McapConnector with Constructor Injection**
   - Accepts `Set<ConnectorTableFunction>` parameter
   - Stores as `ImmutableSet`
   - Returns from `getTableFunctions()`

3. ✅ **McapConnectorFactory with Bootstrap/Injector**
   - Creates `Bootstrap` with `McapModule` and `JsonModule`
   - Initializes injector with config validation
   - Retrieves table functions from injector
   - Passes to connector constructor

4. ✅ **McapMetadataFunction with @Inject**
   - Constructor marked with `@Inject`
   - FileAccessor dependency injected
   - Implements `ConnectorTableFunction` interface

5. ✅ **Proper Dependencies**
   - Guice 7.0.0 (matches Trino 479)
   - Bootstrap 386 (provides Guice)
   - All dependencies have correct scope

### ❓ Potential Issue: ClassLoader Isolation

**Observation**: MCAP doesn't use `ClassLoaderSafeConnectorTableFunction`

**Analysis**:
- JDBC connectors use this wrapper
- Iceberg and Delta Lake don't use it
- Pattern seems related to plugin isolation level

**Hypothesis for Integration Test Failure**:
The table function IS being registered (debug logs confirm), but Trino's function resolution might be failing due to:
1. Classloader context mismatch
2. Function metadata not matching expectations
3. Some subtle difference in how TestContainers loads plugins vs production

**Recommendation**: Try wrapping McapMetadataFunction with ClassLoaderSafeConnectorTableFunction

---

## Next Steps for MCAP Connector

### 1. Try ClassLoaderSafeConnectorTableFunction Wrapper

Add to `McapModule.java`:
```java
public class McapMetadataFunctionProvider implements Provider<ConnectorTableFunction> {
    private final FileAccessor fileAccessor;
    
    @Inject
    public McapMetadataFunctionProvider(FileAccessor fileAccessor) {
        this.fileAccessor = fileAccessor;
    }
    
    @Override
    public ConnectorTableFunction get() {
        return new ClassLoaderSafeConnectorTableFunction(
            new McapMetadataFunction(fileAccessor),
            McapMetadataFunction.class.getClassLoader()
        );
    }
}

// In configure():
tableFunctions.addBinding()
    .toProvider(McapMetadataFunctionProvider.class)
    .in(Scopes.SINGLETON);
```

### 2. Verify Function Metadata

Ensure `analyze()` method returns correct descriptor:
- Field names match column names
- Types are compatible with Trino's type system
- No missing or extra fields

### 3. Test with Simpler Setup

Before TestContainers, try:
- Manual Trino deployment
- Plugin installed in `/usr/lib/trino/plugin/mcap/`
- Catalog configured in `/etc/trino/catalog/mcap.properties`
- Direct SQL testing via Trino CLI

---

## References

- [Trino Table Functions Documentation](https://trino.io/docs/current/develop/table-functions.html)
- [Trino Connectors Documentation](https://trino.io/docs/current/develop/connectors.html)
- [JDBC Query Pass-Through PR #12325](https://github.com/trinodb/trino/pull/12325)
- [Polymorphic Table Functions Blog](https://trino.io/blog/2022/07/22/polymorphic-table-functions.html)
- [Table Functions Support Issue #11937](https://github.com/trinodb/trino/issues/11937)
- [ClassLoader Issues #14486](https://github.com/trinodb/trino/issues/14486)

---

## Conclusion

The MCAP connector implementation is **architecturally correct** and follows the same patterns as official Trino connectors. The integration test failure with "Table function not registered" despite correct registration suggests a classloader isolation issue rather than a fundamental implementation problem.

The most likely fix is to wrap the table function with `ClassLoaderSafeConnectorTableFunction` as JDBC connectors do, which would ensure proper classloader context during function resolution and execution.
