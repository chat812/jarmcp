package com.jarmcp.mcp;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.jarmcp.analyzer.Decompiler;
import com.jarmcp.analyzer.JarAnalyzer;
import com.jarmcp.db.CodeDatabase;
import io.modelcontextprotocol.server.McpServer;
import io.modelcontextprotocol.server.McpSyncServerExchange;
import io.modelcontextprotocol.server.transport.StdioServerTransportProvider;
import io.modelcontextprotocol.spec.McpSchema;
import io.modelcontextprotocol.spec.McpSchema.CallToolResult;
import io.modelcontextprotocol.spec.McpSchema.Tool;

import java.nio.file.*;
import java.util.*;
import java.util.function.BiFunction;

public class McpServerApp {

    private final CodeDatabase db;
    private final JarAnalyzer analyzer;
    private final ObjectMapper mapper = new ObjectMapper();

    public McpServerApp(CodeDatabase db) {
        this.db = db;
        this.analyzer = new JarAnalyzer(db);
    }

    public void start() {
        var transportProvider = new StdioServerTransportProvider(new ObjectMapper());

        McpServer.sync(transportProvider)
                .serverInfo("jarmcp", "1.0.0")
                .instructions("""
                    jarmcp is a Java bytecode code search server. JARs must be indexed before they can be searched.
                    Typical workflow:
                    1. Use list_jars to check what's already indexed.
                    2. Use index_jar or index_directory to index project JARs.
                    3. Use index_jdk if you need hierarchy queries for JDK types (e.g., InputStream, List, Map).
                    If a query returns empty results, the relevant JAR may not be indexed yet.
                    All class names use '/' as package separator (e.g., 'com/example/MyClass').
                    """)
                .capabilities(McpSchema.ServerCapabilities.builder()
                        .tools(true)
                        .build())
                .tool(tool("index_jar",
                        "Index a JAR file for code search. Analyzes all classes using bytecode analysis and stores the results. Re-indexing the same JAR replaces previous data.",
                        props(Map.of("jar_path", prop("string", "Absolute path to the JAR file to index"))),
                        List.of("jar_path")),
                    (exchange, args) -> {
                        try {
                            int count = analyzer.analyzeJar(str(args, "jar_path"));
                            return text("Indexed " + count + " classes from: " + str(args, "jar_path"));
                        } catch (Exception e) { return error(e); }
                    })
                .tool(tool("remove_jar",
                        "Remove a previously indexed JAR file from the database.",
                        props(Map.of("jar_path", prop("string", "Path of the JAR to remove"))),
                        List.of("jar_path")),
                    (exchange, args) -> {
                        try {
                            db.removeJar(str(args, "jar_path"));
                            return text("Removed JAR: " + str(args, "jar_path"));
                        } catch (Exception e) { return error(e); }
                    })
                .tool(tool("list_jars",
                        "List all indexed JAR files with their class counts.",
                        props(Map.of()), List.of()),
                    (exchange, args) -> {
                        try { return json(db.listIndexedJars()); }
                        catch (Exception e) { return error(e); }
                    })
                .tool(tool("find_class",
                        "Search for classes by name pattern (substring match). Use '/' as package separator (e.g., 'com/example/MyClass').",
                        props(Map.of("class_name", prop("string", "Class name pattern to search for (substring match)"))),
                        List.of("class_name")),
                    (exchange, args) -> {
                        try { return json(db.findClass(str(args, "class_name"))); }
                        catch (Exception e) { return error(e); }
                    })
                .tool(tool("class_detail",
                        "Get full details of a class including all methods, fields, interfaces. Requires exact internal class name (e.g., 'com/example/MyClass').",
                        props(Map.of("class_name", prop("string", "Exact internal class name with / separator"))),
                        List.of("class_name")),
                    (exchange, args) -> {
                        try {
                            var result = db.getClassDetail(str(args, "class_name"));
                            return result == null ? text("Class not found: " + str(args, "class_name")) : json(result);
                        } catch (Exception e) { return error(e); }
                    })
                .tool(tool("find_method",
                        "Search for methods by name pattern across all indexed classes (substring match).",
                        props(Map.of("method_name", prop("string", "Method name pattern (substring match)"))),
                        List.of("method_name")),
                    (exchange, args) -> {
                        try { return json(db.findMethod(str(args, "method_name"))); }
                        catch (Exception e) { return error(e); }
                    })
                .tool(tool("find_field",
                        "Search for fields by name pattern across all indexed classes (substring match).",
                        props(Map.of("field_name", prop("string", "Field name pattern (substring match)"))),
                        List.of("field_name")),
                    (exchange, args) -> {
                        try { return json(db.findField(str(args, "field_name"))); }
                        catch (Exception e) { return error(e); }
                    })
                .tool(tool("find_callers",
                        "Find all methods that call a given method. Useful for understanding who depends on a method.",
                        props(Map.of(
                            "class_name", prop("string", "Owner class name pattern (substring match, use / separator)"),
                            "method_name", prop("string", "Exact method name to find callers of"))),
                        List.of("class_name", "method_name")),
                    (exchange, args) -> {
                        try { return json(db.findCallers(str(args, "class_name"), str(args, "method_name"))); }
                        catch (Exception e) { return error(e); }
                    })
                .tool(tool("find_callees",
                        "Find all methods called by a given method. Useful for understanding what a method depends on.",
                        props(Map.of(
                            "class_name", prop("string", "Owner class name pattern (substring match, use / separator)"),
                            "method_name", prop("string", "Exact method name to find callees of"))),
                        List.of("class_name", "method_name")),
                    (exchange, args) -> {
                        try { return json(db.findCallees(str(args, "class_name"), str(args, "method_name"))); }
                        catch (Exception e) { return error(e); }
                    })
                .tool(tool("resolve_dispatch",
                        "Resolve virtual dispatch: given a declared call target (e.g., Animal.speak()), " +
                        "find all concrete method implementations that could be invoked at runtime. " +
                        "Handles interface calls, abstract method dispatch, and inheritance.",
                        props(Map.of(
                            "class_name", prop("string", "Declared type at the call site (substring match)"),
                            "method_name", prop("string", "Exact method name"))),
                        List.of("class_name", "method_name")),
                    (exchange, args) -> {
                        try { return json(db.resolveDispatch(str(args, "class_name"), str(args, "method_name"))); }
                        catch (Exception e) { return error(e); }
                    })
                .tool(tool("find_implementations",
                        "Find all classes that implement a given interface or extend a given class.",
                        props(Map.of("class_name", prop("string", "Interface or class name pattern"))),
                        List.of("class_name")),
                    (exchange, args) -> {
                        try { return json(db.findImplementations(str(args, "class_name"))); }
                        catch (Exception e) { return error(e); }
                    })
                .tool(tool("class_hierarchy",
                        "Get the class hierarchy: superclass, interfaces, and direct subclasses.",
                        props(Map.of("class_name", prop("string", "Class name pattern"))),
                        List.of("class_name")),
                    (exchange, args) -> {
                        try { return json(db.getClassHierarchy(str(args, "class_name"))); }
                        catch (Exception e) { return error(e); }
                    })
                .tool(tool("find_field_references",
                        "Find all methods that read or write a given field.",
                        props(Map.of(
                            "class_name", prop("string", "Owner class name pattern (substring match)"),
                            "field_name", prop("string", "Exact field name"))),
                        List.of("class_name", "field_name")),
                    (exchange, args) -> {
                        try { return json(db.findFieldReferences(str(args, "class_name"), str(args, "field_name"))); }
                        catch (Exception e) { return error(e); }
                    })
                .tool(tool("find_annotations",
                        "Find all usages of an annotation type across classes, methods, and fields.",
                        props(Map.of("annotation", prop("string", "Annotation type pattern (e.g., 'Override', 'Inject', 'RequestMapping')"))),
                        List.of("annotation")),
                    (exchange, args) -> {
                        try { return json(db.findAnnotationUsages(str(args, "annotation"))); }
                        catch (Exception e) { return error(e); }
                    })
                .tool(tool("find_annotated_methods",
                        "Find methods annotated with a specific annotation. " +
                        "For example, find all @RequestMapping, @Test, @Override, @Inject methods.",
                        props(Map.of("annotation", prop("string", "Annotation type pattern (e.g., 'RequestMapping', 'Test', 'Inject')"))),
                        List.of("annotation")),
                    (exchange, args) -> {
                        try { return json(db.findAnnotatedMethods(str(args, "annotation"))); }
                        catch (Exception e) { return error(e); }
                    })
                .tool(tool("grep",
                        "Search for string constants in bytecode across all indexed JARs. " +
                        "Finds string literals in code (log messages, SQL queries, URLs, error messages, etc.).",
                        props(Map.of("query", prop("string", "String pattern to search for (substring match)"))),
                        List.of("query")),
                    (exchange, args) -> {
                        try { return json(db.grepStrings(str(args, "query"))); }
                        catch (Exception e) { return error(e); }
                    })
                .tool(tool("find_subclasses",
                        "Find all subclasses/implementors of a class or interface transitively. " +
                        "Unlike find_implementations which only finds direct children, this walks the full type hierarchy.",
                        props(Map.of("class_name", prop("string", "Class or interface name pattern"))),
                        List.of("class_name")),
                    (exchange, args) -> {
                        try { return json(db.findSubclassesTransitive(str(args, "class_name"))); }
                        catch (Exception e) { return error(e); }
                    })
                .tool(tool("find_overrides",
                        "Find all methods that override a given method across the type hierarchy. " +
                        "Searches transitively through subclasses and implementors.",
                        props(Map.of(
                            "class_name", prop("string", "Class or interface that declares the method (substring match)"),
                            "method_name", prop("string", "Exact method name to find overrides of"))),
                        List.of("class_name", "method_name")),
                    (exchange, args) -> {
                        try { return json(db.findOverrides(str(args, "class_name"), str(args, "method_name"))); }
                        catch (Exception e) { return error(e); }
                    })
                .tool(tool("method_detail",
                        "Get comprehensive detail for a single method: annotations, callers, callees, and field accesses.",
                        props(Map.of(
                            "class_name", prop("string", "Owner class name pattern (substring match)"),
                            "method_name", prop("string", "Exact method name"))),
                        List.of("class_name", "method_name")),
                    (exchange, args) -> {
                        try {
                            var result = db.getMethodDetail(str(args, "class_name"), str(args, "method_name"));
                            return result == null ? text("Method not found") : json(result);
                        } catch (Exception e) { return error(e); }
                    })
                .tool(tool("find_class_usages",
                        "Find everywhere a class is referenced: as method parameter/return types, field types, and method call targets. " +
                        "Excludes self-references within the class itself.",
                        props(Map.of("class_name", prop("string", "Class name pattern to find usages of"))),
                        List.of("class_name")),
                    (exchange, args) -> {
                        try { return json(db.findClassUsages(str(args, "class_name"))); }
                        catch (Exception e) { return error(e); }
                    })
                .tool(tool("dependency_graph",
                        "Get all classes that a given class depends on: superclass, interfaces, method call targets, and field access targets.",
                        props(Map.of("class_name", prop("string", "Class name pattern"))),
                        List.of("class_name")),
                    (exchange, args) -> {
                        try { return json(db.getDependencyGraph(str(args, "class_name"))); }
                        catch (Exception e) { return error(e); }
                    })
                .tool(tool("statistics",
                        "Get summary statistics: total JARs, classes, methods, fields, method calls, field refs, annotations, and string constants indexed.",
                        props(Map.of()), List.of()),
                    (exchange, args) -> {
                        try { return json(db.getStatistics()); }
                        catch (Exception e) { return error(e); }
                    })
                .tool(tool("index_jdk",
                        "Index the JDK standard library (java.base, java.sql, etc.). " +
                        "This enables hierarchy queries for JDK types like Runtime, InputStream, List, Map, etc. " +
                        "Uses jrt:/ filesystem on Java 9+ or rt.jar on Java 8.",
                        props(Map.of()), List.of()),
                    (exchange, args) -> {
                        try { return json(analyzer.analyzeJdk()); }
                        catch (Exception e) { return error(e); }
                    })
                .tool(tool("index_directory",
                        "Batch-index all JAR files in a directory. Indexes every .jar file found (non-recursive).",
                        props(Map.of("dir_path", prop("string", "Absolute path to directory containing JAR files"))),
                        List.of("dir_path")),
                    (exchange, args) -> {
                        try { return json(analyzer.analyzeDirectory(str(args, "dir_path"))); }
                        catch (Exception e) { return error(e); }
                    })
                .tool(tool("list_packages",
                        "List all Java packages across indexed JARs with class counts.",
                        props(Map.of()), List.of()),
                    (exchange, args) -> {
                        try { return json(db.listPackages()); }
                        catch (Exception e) { return error(e); }
                    })
                .tool(tool("find_classes_in_package",
                        "List all classes in a specific package (not sub-packages). Use '/' as separator (e.g., 'com/example/service').",
                        props(Map.of("package_name", prop("string", "Package name with / separator"))),
                        List.of("package_name")),
                    (exchange, args) -> {
                        try { return json(db.findClassesInPackage(str(args, "package_name"))); }
                        catch (Exception e) { return error(e); }
                    })
                .tool(tool("find_instantiations",
                        "Find all places where a class is instantiated (new X()). Shows who constructs instances of a class.",
                        props(Map.of("class_name", prop("string", "Class name pattern (substring match)"))),
                        List.of("class_name")),
                    (exchange, args) -> {
                        try { return json(db.findInstantiations(str(args, "class_name"))); }
                        catch (Exception e) { return error(e); }
                    })
                .tool(tool("find_method_by_signature",
                        "Find methods by their parameter or return types in the descriptor. " +
                        "Use JVM type descriptors: L for objects (e.g., 'Ljava/util/List'), I for int, Z for boolean, V for void.",
                        props(Map.of("type_pattern", prop("string", "Type pattern to search in method descriptors (substring match)"))),
                        List.of("type_pattern")),
                    (exchange, args) -> {
                        try { return json(db.findMethodBySignature(str(args, "type_pattern"))); }
                        catch (Exception e) { return error(e); }
                    })
                .tool(tool("find_lambdas",
                        "Find lambda expressions and method references in a class. " +
                        "Shows the target method each lambda/method-ref points to.",
                        props(Map.of("class_name", prop("string", "Class name pattern (substring match)"))),
                        List.of("class_name")),
                    (exchange, args) -> {
                        try { return json(db.findLambdas(str(args, "class_name"))); }
                        catch (Exception e) { return error(e); }
                    })
                .tool(tool("find_method_ref_targets",
                        "Find all lambda/method-reference call sites that target a specific method. " +
                        "E.g., find everywhere Animal::speak is used as a method reference.",
                        props(Map.of(
                            "class_name", prop("string", "Target class name pattern"),
                            "method_name", prop("string", "Target method name pattern"))),
                        List.of("class_name", "method_name")),
                    (exchange, args) -> {
                        try { return json(db.findMethodRefTargets(str(args, "class_name"), str(args, "method_name"))); }
                        catch (Exception e) { return error(e); }
                    })
                .tool(tool("find_type_casts",
                        "Find all type casts (CHECKCAST) and instanceof checks for a given type. " +
                        "Useful for tracing type flow and understanding where downcasts happen.",
                        props(Map.of("type_name", prop("string", "Type name pattern (substring match)"))),
                        List.of("type_name")),
                    (exchange, args) -> {
                        try { return json(db.findTypeCasts(str(args, "type_name"))); }
                        catch (Exception e) { return error(e); }
                    })
                .tool(tool("find_exception_handlers",
                        "Find all methods that catch a specific exception type in try-catch blocks.",
                        props(Map.of("exception_type", prop("string", "Exception type pattern (e.g., 'IOException', 'NullPointer')"))),
                        List.of("exception_type")),
                    (exchange, args) -> {
                        try { return json(db.findExceptionHandlers(str(args, "exception_type"))); }
                        catch (Exception e) { return error(e); }
                    })
                .tool(tool("find_thrown_exceptions",
                        "Find all methods that declare throwing a specific exception type (in their throws clause).",
                        props(Map.of("exception_type", prop("string", "Exception type pattern (e.g., 'IOException', 'SQLException')"))),
                        List.of("exception_type")),
                    (exchange, args) -> {
                        try { return json(db.findThrownExceptions(str(args, "exception_type"))); }
                        catch (Exception e) { return error(e); }
                    })
                .tool(tool("find_enum_constants",
                        "List all constants of an enum class.",
                        props(Map.of("enum_name", prop("string", "Enum class name pattern (substring match)"))),
                        List.of("enum_name")),
                    (exchange, args) -> {
                        try { return json(db.findEnumConstants(str(args, "enum_name"))); }
                        catch (Exception e) { return error(e); }
                    })
                .tool(tool("find_unused_methods",
                        "Find methods with no callers in the indexed codebase. " +
                        "Note: may show false positives for entry points, reflection, or cross-JAR calls to unindexed JARs.",
                        props(Map.of("class_name", prop("string", "Class name pattern to check (substring match)"))),
                        List.of("class_name")),
                    (exchange, args) -> {
                        try { return json(db.findUnusedMethods(str(args, "class_name"))); }
                        catch (Exception e) { return error(e); }
                    })
                .tool(tool("find_cross_jar_dependencies",
                        "Find dependencies between indexed JARs: which JAR calls into which other JAR.",
                        props(Map.of()), List.of()),
                    (exchange, args) -> {
                        try { return json(db.findCrossJarDependencies()); }
                        catch (Exception e) { return error(e); }
                    })
                .tool(tool("decompile",
                        "Decompile a class from an indexed JAR to readable Java source code. " +
                        "Requires the exact internal class name and the JAR path.",
                        props(Map.of(
                            "jar_path", prop("string", "Absolute path to the JAR file"),
                            "class_name", prop("string", "Internal class name (e.g., com/example/MyClass)"))),
                        List.of("jar_path", "class_name")),
                    (exchange, args) -> {
                        try {
                            String source = Decompiler.decompile(str(args, "jar_path"), str(args, "class_name"));
                            return text(source);
                        } catch (Exception e) { return error(e); }
                    })
                .build();

        System.err.println("jarmcp MCP server started (stdio)");
    }

    // --- Helpers ---

    private Tool tool(String name, String description, Map<String, Object> properties, List<String> required) {
        Map<String, Object> schema = new LinkedHashMap<>();
        schema.put("type", "object");
        schema.put("properties", properties);
        schema.put("required", required);
        try {
            return new Tool(name, description, mapper.writeValueAsString(schema));
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    private Map<String, Object> props(Map<String, Object> properties) {
        return new LinkedHashMap<>(properties);
    }

    private Map<String, String> prop(String type, String description) {
        return Map.of("type", type, "description", description);
    }

    private String str(Map<String, Object> args, String key) {
        Object val = args.get(key);
        if (val == null) throw new IllegalArgumentException("Missing required argument: " + key);
        return val.toString();
    }

    private CallToolResult text(String text) {
        return new CallToolResult(List.of(new McpSchema.TextContent(text)), false);
    }

    private CallToolResult json(Object data) {
        try {
            String s = mapper.writerWithDefaultPrettyPrinter().writeValueAsString(data);
            return new CallToolResult(List.of(new McpSchema.TextContent(s)), false);
        } catch (Exception e) {
            return error(e);
        }
    }

    private CallToolResult error(Exception e) {
        return new CallToolResult(List.of(new McpSchema.TextContent("Error: " + e.getMessage())), true);
    }
}
