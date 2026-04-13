# jarmcp

A Java bytecode code search MCP server. Index JAR files, then search classes, methods, fields, call graphs, type hierarchies, annotations, and more — all from bytecode, no source code needed.

Built with [OW2 ASM](https://asm.ow2.io/) for bytecode analysis, SQLite for storage, and the [MCP Java SDK](https://github.com/modelcontextprotocol/java-sdk) for the protocol layer.

## Requirements

- Java 17+
- Gradle 8+ (included via wrapper)

## Build

```bash
./gradlew shadowJar
```

Produces `build/libs/jarmcp.jar`.

## Run tests

```bash
./gradlew test
```

## Usage

### Configure as an MCP server

Add to your Claude Code MCP settings (`~/.claude/settings.json` or project `.mcp.json`):

```json
{
  "mcpServers": {
    "jarmcp": {
      "command": "java",
      "args": ["-jar", "/path/to/jarmcp.jar"]
    }
  }
}
```

The database is **project-local** — created at `.jarmcp/index.db` in the working directory (auto-detected from the MCP client). Each project gets its own index. Add `.jarmcp/` to `.gitignore`.

Override with the `JARMCP_DB` environment variable if needed:

```json
{
  "mcpServers": {
    "jarmcp": {
      "command": "java",
      "args": ["-jar", "/path/to/jarmcp.jar"],
      "env": {
        "JARMCP_DB": "/tmp/custom-path.db"
      }
    }
  }
}
```

### Workflow

1. **Index a JAR** — `index_jar` with the absolute path to a `.jar` file
2. **Search** — use any of the search tools below
3. **Re-index** — calling `index_jar` again on the same JAR replaces previous data
4. **Remove** — `remove_jar` to drop a JAR from the index

## Tools (22)

### Indexing

| Tool | Description |
|------|-------------|
| `index_jar` | Index a JAR file for code search |
| `remove_jar` | Remove a previously indexed JAR |
| `list_jars` | List all indexed JARs with class counts |
| `statistics` | Summary counts (classes, methods, calls, etc.) |

### Search

| Tool | Description |
|------|-------------|
| `find_class` | Search classes by name (substring match) |
| `class_detail` | Full class info: methods, fields, interfaces |
| `find_method` | Search methods by name across all classes |
| `find_field` | Search fields by name across all classes |
| `grep` | Search string constants in bytecode (log messages, SQL, URLs, etc.) |
| `decompile` | Decompile a class to readable Java source |

### Call graph

| Tool | Description |
|------|-------------|
| `find_callers` | Who calls this method? |
| `find_callees` | What does this method call? |
| `method_detail` | One-shot view: annotations, callers, callees, field accesses |

### Type hierarchy

| Tool | Description |
|------|-------------|
| `find_implementations` | Direct implementors/subclasses |
| `find_subclasses` | Transitive subclass/implementor tree (with depth) |
| `class_hierarchy` | Superclass, interfaces, and direct subclasses |
| `find_overrides` | Methods that override a given method across the hierarchy |

### References

| Tool | Description |
|------|-------------|
| `find_field_references` | Methods that read or write a field |
| `find_class_usages` | Where a class is used as a type (params, return types, fields, call targets) |
| `dependency_graph` | All classes a given class depends on |

### Annotations

| Tool | Description |
|------|-------------|
| `find_annotations` | Find annotation usages on classes, methods, and fields |
| `find_annotated_methods` | Find methods with a specific annotation |

## Examples

Once indexed, you can ask Claude things like:

- "Index `libs/spring-web-6.1.jar` and find all `@RequestMapping` methods"
- "Who calls `UserService.createUser`?"
- "What does `OrderController.placeOrder` depend on?"
- "Find all implementations of `PaymentGateway`"
- "Show the full type hierarchy under `AbstractRepository`"
- "Find all string constants containing `SELECT * FROM`"
- "Decompile `com/example/auth/TokenValidator`"

## Architecture

```
JAR file
  → OW2 ASM (bytecode reader)
    → SQLite (classes, methods, fields, calls, annotations, strings)
      → MCP Server (stdio JSON-RPC)
        → Claude / any MCP client
```

## License

MIT
