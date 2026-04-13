package com.jarmcp.db;

import java.sql.*;
import java.util.*;

public class CodeDatabase implements AutoCloseable {

    private final Connection conn;

    public CodeDatabase(String dbPath) throws SQLException {
        conn = DriverManager.getConnection("jdbc:sqlite:" + dbPath);
        try (Statement stmt = conn.createStatement()) {
            stmt.execute("PRAGMA journal_mode=WAL");
            stmt.execute("PRAGMA synchronous=NORMAL");
            stmt.execute("PRAGMA foreign_keys=ON");
        }
        initSchema();
    }

    private void initSchema() throws SQLException {
        try (Statement stmt = conn.createStatement()) {
            stmt.executeUpdate("""
                CREATE TABLE IF NOT EXISTS jars (
                    id INTEGER PRIMARY KEY AUTOINCREMENT,
                    path TEXT NOT NULL UNIQUE,
                    indexed_at TEXT DEFAULT (datetime('now'))
                )
            """);

            stmt.executeUpdate("""
                CREATE TABLE IF NOT EXISTS classes (
                    id INTEGER PRIMARY KEY AUTOINCREMENT,
                    jar_id INTEGER NOT NULL,
                    name TEXT NOT NULL,
                    super_class TEXT,
                    access INTEGER NOT NULL,
                    is_interface INTEGER NOT NULL DEFAULT 0,
                    is_abstract INTEGER NOT NULL DEFAULT 0,
                    is_enum INTEGER NOT NULL DEFAULT 0,
                    is_annotation INTEGER NOT NULL DEFAULT 0,
                    source_file TEXT,
                    FOREIGN KEY (jar_id) REFERENCES jars(id) ON DELETE CASCADE,
                    UNIQUE(jar_id, name)
                )
            """);

            stmt.executeUpdate("""
                CREATE TABLE IF NOT EXISTS interfaces (
                    class_id INTEGER NOT NULL,
                    interface_name TEXT NOT NULL,
                    FOREIGN KEY (class_id) REFERENCES classes(id) ON DELETE CASCADE,
                    PRIMARY KEY (class_id, interface_name)
                )
            """);

            stmt.executeUpdate("""
                CREATE TABLE IF NOT EXISTS methods (
                    id INTEGER PRIMARY KEY AUTOINCREMENT,
                    class_id INTEGER NOT NULL,
                    name TEXT NOT NULL,
                    descriptor TEXT NOT NULL,
                    access INTEGER NOT NULL,
                    is_static INTEGER NOT NULL DEFAULT 0,
                    is_abstract INTEGER NOT NULL DEFAULT 0,
                    FOREIGN KEY (class_id) REFERENCES classes(id) ON DELETE CASCADE
                )
            """);

            stmt.executeUpdate("""
                CREATE TABLE IF NOT EXISTS fields (
                    id INTEGER PRIMARY KEY AUTOINCREMENT,
                    class_id INTEGER NOT NULL,
                    name TEXT NOT NULL,
                    descriptor TEXT NOT NULL,
                    access INTEGER NOT NULL,
                    is_static INTEGER NOT NULL DEFAULT 0,
                    FOREIGN KEY (class_id) REFERENCES classes(id) ON DELETE CASCADE
                )
            """);

            stmt.executeUpdate("""
                CREATE TABLE IF NOT EXISTS method_calls (
                    caller_method_id INTEGER NOT NULL,
                    callee_owner TEXT NOT NULL,
                    callee_name TEXT NOT NULL,
                    callee_descriptor TEXT NOT NULL,
                    invoke_type TEXT NOT NULL,
                    FOREIGN KEY (caller_method_id) REFERENCES methods(id) ON DELETE CASCADE
                )
            """);

            stmt.executeUpdate("""
                CREATE TABLE IF NOT EXISTS field_refs (
                    method_id INTEGER NOT NULL,
                    field_owner TEXT NOT NULL,
                    field_name TEXT NOT NULL,
                    field_descriptor TEXT NOT NULL,
                    access_type TEXT NOT NULL,
                    FOREIGN KEY (method_id) REFERENCES methods(id) ON DELETE CASCADE
                )
            """);

            stmt.executeUpdate("""
                CREATE TABLE IF NOT EXISTS annotations (
                    id INTEGER PRIMARY KEY AUTOINCREMENT,
                    class_id INTEGER,
                    method_id INTEGER,
                    field_id INTEGER,
                    annotation_type TEXT NOT NULL,
                    FOREIGN KEY (class_id) REFERENCES classes(id) ON DELETE CASCADE,
                    FOREIGN KEY (method_id) REFERENCES methods(id) ON DELETE CASCADE,
                    FOREIGN KEY (field_id) REFERENCES fields(id) ON DELETE CASCADE
                )
            """);

            stmt.executeUpdate("""
                CREATE TABLE IF NOT EXISTS string_constants (
                    id INTEGER PRIMARY KEY AUTOINCREMENT,
                    class_id INTEGER NOT NULL,
                    method_id INTEGER,
                    value TEXT NOT NULL,
                    FOREIGN KEY (class_id) REFERENCES classes(id) ON DELETE CASCADE,
                    FOREIGN KEY (method_id) REFERENCES methods(id) ON DELETE CASCADE
                )
            """);

            stmt.executeUpdate("""
                CREATE TABLE IF NOT EXISTS lambda_refs (
                    id INTEGER PRIMARY KEY AUTOINCREMENT,
                    method_id INTEGER NOT NULL,
                    target_owner TEXT,
                    target_name TEXT,
                    target_descriptor TEXT,
                    kind TEXT NOT NULL,
                    FOREIGN KEY (method_id) REFERENCES methods(id) ON DELETE CASCADE
                )
            """);

            stmt.executeUpdate("""
                CREATE TABLE IF NOT EXISTS type_casts (
                    id INTEGER PRIMARY KEY AUTOINCREMENT,
                    method_id INTEGER NOT NULL,
                    target_type TEXT NOT NULL,
                    cast_type TEXT NOT NULL,
                    FOREIGN KEY (method_id) REFERENCES methods(id) ON DELETE CASCADE
                )
            """);

            stmt.executeUpdate("""
                CREATE TABLE IF NOT EXISTS exception_handlers (
                    id INTEGER PRIMARY KEY AUTOINCREMENT,
                    method_id INTEGER NOT NULL,
                    exception_type TEXT,
                    FOREIGN KEY (method_id) REFERENCES methods(id) ON DELETE CASCADE
                )
            """);

            stmt.executeUpdate("""
                CREATE TABLE IF NOT EXISTS thrown_exceptions (
                    method_id INTEGER NOT NULL,
                    exception_type TEXT NOT NULL,
                    FOREIGN KEY (method_id) REFERENCES methods(id) ON DELETE CASCADE,
                    PRIMARY KEY (method_id, exception_type)
                )
            """);

            // Indexes
            stmt.executeUpdate("CREATE INDEX IF NOT EXISTS idx_classes_name ON classes(name)");
            stmt.executeUpdate("CREATE INDEX IF NOT EXISTS idx_classes_super ON classes(super_class)");
            stmt.executeUpdate("CREATE INDEX IF NOT EXISTS idx_interfaces_name ON interfaces(interface_name)");
            stmt.executeUpdate("CREATE INDEX IF NOT EXISTS idx_methods_name ON methods(name)");
            stmt.executeUpdate("CREATE INDEX IF NOT EXISTS idx_methods_class ON methods(class_id)");
            stmt.executeUpdate("CREATE INDEX IF NOT EXISTS idx_fields_name ON fields(name)");
            stmt.executeUpdate("CREATE INDEX IF NOT EXISTS idx_fields_class ON fields(class_id)");
            stmt.executeUpdate("CREATE INDEX IF NOT EXISTS idx_method_calls_caller ON method_calls(caller_method_id)");
            stmt.executeUpdate("CREATE INDEX IF NOT EXISTS idx_method_calls_callee ON method_calls(callee_owner, callee_name, callee_descriptor)");
            stmt.executeUpdate("CREATE INDEX IF NOT EXISTS idx_field_refs_field ON field_refs(field_owner, field_name)");
            stmt.executeUpdate("CREATE INDEX IF NOT EXISTS idx_field_refs_method ON field_refs(method_id)");
            stmt.executeUpdate("CREATE INDEX IF NOT EXISTS idx_annotations_type ON annotations(annotation_type)");
            stmt.executeUpdate("CREATE INDEX IF NOT EXISTS idx_string_constants_value ON string_constants(value)");
            stmt.executeUpdate("CREATE INDEX IF NOT EXISTS idx_string_constants_class ON string_constants(class_id)");
            stmt.executeUpdate("CREATE INDEX IF NOT EXISTS idx_lambda_refs_method ON lambda_refs(method_id)");
            stmt.executeUpdate("CREATE INDEX IF NOT EXISTS idx_lambda_refs_target ON lambda_refs(target_owner, target_name)");
            stmt.executeUpdate("CREATE INDEX IF NOT EXISTS idx_type_casts_type ON type_casts(target_type)");
            stmt.executeUpdate("CREATE INDEX IF NOT EXISTS idx_type_casts_method ON type_casts(method_id)");
            stmt.executeUpdate("CREATE INDEX IF NOT EXISTS idx_exception_handlers_type ON exception_handlers(exception_type)");
            stmt.executeUpdate("CREATE INDEX IF NOT EXISTS idx_thrown_exceptions_type ON thrown_exceptions(exception_type)");
        }
    }

    // --- Insert operations ---

    public long insertJar(String path) throws SQLException {
        // Remove existing data for this jar
        try (PreparedStatement ps = conn.prepareStatement("SELECT id FROM jars WHERE path = ?")) {
            ps.setString(1, path);
            ResultSet rs = ps.executeQuery();
            if (rs.next()) {
                long oldId = rs.getLong(1);
                deleteJar(oldId);
            }
        }
        try (PreparedStatement ps = conn.prepareStatement(
                "INSERT INTO jars (path) VALUES (?)", Statement.RETURN_GENERATED_KEYS)) {
            ps.setString(1, path);
            ps.executeUpdate();
            ResultSet keys = ps.getGeneratedKeys();
            keys.next();
            return keys.getLong(1);
        }
    }

    private void deleteJar(long jarId) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement("DELETE FROM jars WHERE id = ?")) {
            ps.setLong(1, jarId);
            ps.executeUpdate();
        }
    }

    public long insertClass(long jarId, String name, String superClass, int access,
                            boolean isInterface, boolean isAbstract, boolean isEnum,
                            boolean isAnnotation, String sourceFile) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement("""
                INSERT INTO classes (jar_id, name, super_class, access, is_interface, is_abstract, is_enum, is_annotation, source_file)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
                """, Statement.RETURN_GENERATED_KEYS)) {
            ps.setLong(1, jarId);
            ps.setString(2, name);
            ps.setString(3, superClass);
            ps.setInt(4, access);
            ps.setInt(5, isInterface ? 1 : 0);
            ps.setInt(6, isAbstract ? 1 : 0);
            ps.setInt(7, isEnum ? 1 : 0);
            ps.setInt(8, isAnnotation ? 1 : 0);
            ps.setString(9, sourceFile);
            ps.executeUpdate();
            ResultSet keys = ps.getGeneratedKeys();
            keys.next();
            return keys.getLong(1);
        }
    }

    public void insertInterface(long classId, String interfaceName) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(
                "INSERT OR IGNORE INTO interfaces (class_id, interface_name) VALUES (?, ?)")) {
            ps.setLong(1, classId);
            ps.setString(2, interfaceName);
            ps.executeUpdate();
        }
    }

    public long insertMethod(long classId, String name, String descriptor, int access,
                             boolean isStatic, boolean isAbstract) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement("""
                INSERT INTO methods (class_id, name, descriptor, access, is_static, is_abstract)
                VALUES (?, ?, ?, ?, ?, ?)
                """, Statement.RETURN_GENERATED_KEYS)) {
            ps.setLong(1, classId);
            ps.setString(2, name);
            ps.setString(3, descriptor);
            ps.setInt(4, access);
            ps.setInt(5, isStatic ? 1 : 0);
            ps.setInt(6, isAbstract ? 1 : 0);
            ps.executeUpdate();
            ResultSet keys = ps.getGeneratedKeys();
            keys.next();
            return keys.getLong(1);
        }
    }

    public long insertField(long classId, String name, String descriptor, int access,
                            boolean isStatic) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement("""
                INSERT INTO fields (class_id, name, descriptor, access, is_static)
                VALUES (?, ?, ?, ?, ?)
                """, Statement.RETURN_GENERATED_KEYS)) {
            ps.setLong(1, classId);
            ps.setString(2, name);
            ps.setString(3, descriptor);
            ps.setInt(4, access);
            ps.setInt(5, isStatic ? 1 : 0);
            ps.executeUpdate();
            ResultSet keys = ps.getGeneratedKeys();
            keys.next();
            return keys.getLong(1);
        }
    }

    public void insertMethodCall(long callerMethodId, String calleeOwner, String calleeName,
                                 String calleeDescriptor, String invokeType) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement("""
                INSERT INTO method_calls (caller_method_id, callee_owner, callee_name, callee_descriptor, invoke_type)
                VALUES (?, ?, ?, ?, ?)
                """)) {
            ps.setLong(1, callerMethodId);
            ps.setString(2, calleeOwner);
            ps.setString(3, calleeName);
            ps.setString(4, calleeDescriptor);
            ps.setString(5, invokeType);
            ps.executeUpdate();
        }
    }

    public void insertFieldRef(long methodId, String fieldOwner, String fieldName,
                               String fieldDescriptor, String accessType) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement("""
                INSERT INTO field_refs (method_id, field_owner, field_name, field_descriptor, access_type)
                VALUES (?, ?, ?, ?, ?)
                """)) {
            ps.setLong(1, methodId);
            ps.setString(2, fieldOwner);
            ps.setString(3, fieldName);
            ps.setString(4, fieldDescriptor);
            ps.setString(5, accessType);
            ps.executeUpdate();
        }
    }

    public void insertAnnotation(Long classId, Long methodId, Long fieldId, String annotationType) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement("""
                INSERT INTO annotations (class_id, method_id, field_id, annotation_type)
                VALUES (?, ?, ?, ?)
                """)) {
            ps.setObject(1, classId);
            ps.setObject(2, methodId);
            ps.setObject(3, fieldId);
            ps.setString(4, annotationType);
            ps.executeUpdate();
        }
    }

    public void insertStringConstant(long classId, Long methodId, String value) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(
                "INSERT INTO string_constants (class_id, method_id, value) VALUES (?, ?, ?)")) {
            ps.setLong(1, classId);
            ps.setObject(2, methodId);
            ps.setString(3, value);
            ps.executeUpdate();
        }
    }

    public void insertLambdaRef(long methodId, String targetOwner, String targetName,
                               String targetDescriptor, String kind) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement("""
                INSERT INTO lambda_refs (method_id, target_owner, target_name, target_descriptor, kind)
                VALUES (?, ?, ?, ?, ?)
                """)) {
            ps.setLong(1, methodId);
            ps.setString(2, targetOwner);
            ps.setString(3, targetName);
            ps.setString(4, targetDescriptor);
            ps.setString(5, kind);
            ps.executeUpdate();
        }
    }

    public void insertTypeCast(long methodId, String targetType, String castType) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(
                "INSERT INTO type_casts (method_id, target_type, cast_type) VALUES (?, ?, ?)")) {
            ps.setLong(1, methodId);
            ps.setString(2, targetType);
            ps.setString(3, castType);
            ps.executeUpdate();
        }
    }

    public void insertExceptionHandler(long methodId, String exceptionType) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(
                "INSERT INTO exception_handlers (method_id, exception_type) VALUES (?, ?)")) {
            ps.setLong(1, methodId);
            ps.setString(2, exceptionType);
            ps.executeUpdate();
        }
    }

    public void insertThrownException(long methodId, String exceptionType) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(
                "INSERT OR IGNORE INTO thrown_exceptions (method_id, exception_type) VALUES (?, ?)")) {
            ps.setLong(1, methodId);
            ps.setString(2, exceptionType);
            ps.executeUpdate();
        }
    }

    public void beginTransaction() throws SQLException {
        conn.setAutoCommit(false);
    }

    public void commitTransaction() throws SQLException {
        conn.commit();
        conn.setAutoCommit(true);
    }

    public void rollbackTransaction() {
        try {
            conn.rollback();
            conn.setAutoCommit(true);
        } catch (SQLException ignored) {}
    }

    // --- Query operations ---

    public List<Map<String, Object>> listIndexedJars() throws SQLException {
        List<Map<String, Object>> results = new ArrayList<>();
        try (Statement stmt = conn.createStatement();
             ResultSet rs = stmt.executeQuery("""
                SELECT j.id, j.path, j.indexed_at, COUNT(c.id) as class_count
                FROM jars j LEFT JOIN classes c ON c.jar_id = j.id
                GROUP BY j.id
                """)) {
            while (rs.next()) {
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("id", rs.getLong("id"));
                row.put("path", rs.getString("path"));
                row.put("indexed_at", rs.getString("indexed_at"));
                row.put("class_count", rs.getInt("class_count"));
                results.add(row);
            }
        }
        return results;
    }

    public List<Map<String, Object>> findClass(String pattern) throws SQLException {
        List<Map<String, Object>> results = new ArrayList<>();
        String sql = """
            SELECT c.name, c.super_class, c.is_interface, c.is_abstract, c.is_enum, c.is_annotation,
                   c.source_file, j.path as jar_path
            FROM classes c JOIN jars j ON c.jar_id = j.id
            WHERE c.name LIKE ?
            ORDER BY c.name
            LIMIT 100
            """;
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, "%" + pattern + "%");
            ResultSet rs = ps.executeQuery();
            while (rs.next()) {
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("name", rs.getString("name"));
                row.put("super_class", rs.getString("super_class"));
                row.put("is_interface", rs.getInt("is_interface") == 1);
                row.put("is_abstract", rs.getInt("is_abstract") == 1);
                row.put("is_enum", rs.getInt("is_enum") == 1);
                row.put("is_annotation", rs.getInt("is_annotation") == 1);
                row.put("source_file", rs.getString("source_file"));
                row.put("jar", rs.getString("jar_path"));
                results.add(row);
            }
        }
        return results;
    }

    public List<Map<String, Object>> findMethod(String pattern) throws SQLException {
        List<Map<String, Object>> results = new ArrayList<>();
        String sql = """
            SELECT c.name as class_name, m.name as method_name, m.descriptor, m.is_static, m.is_abstract,
                   j.path as jar_path
            FROM methods m
            JOIN classes c ON m.class_id = c.id
            JOIN jars j ON c.jar_id = j.id
            WHERE m.name LIKE ?
            ORDER BY c.name, m.name
            LIMIT 100
            """;
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, "%" + pattern + "%");
            ResultSet rs = ps.executeQuery();
            while (rs.next()) {
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("class", rs.getString("class_name"));
                row.put("method", rs.getString("method_name"));
                row.put("descriptor", rs.getString("descriptor"));
                row.put("is_static", rs.getInt("is_static") == 1);
                row.put("is_abstract", rs.getInt("is_abstract") == 1);
                row.put("jar", rs.getString("jar_path"));
                results.add(row);
            }
        }
        return results;
    }

    public List<Map<String, Object>> findField(String pattern) throws SQLException {
        List<Map<String, Object>> results = new ArrayList<>();
        String sql = """
            SELECT c.name as class_name, f.name as field_name, f.descriptor, f.is_static,
                   j.path as jar_path
            FROM fields f
            JOIN classes c ON f.class_id = c.id
            JOIN jars j ON c.jar_id = j.id
            WHERE f.name LIKE ?
            ORDER BY c.name, f.name
            LIMIT 100
            """;
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, "%" + pattern + "%");
            ResultSet rs = ps.executeQuery();
            while (rs.next()) {
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("class", rs.getString("class_name"));
                row.put("field", rs.getString("field_name"));
                row.put("descriptor", rs.getString("descriptor"));
                row.put("is_static", rs.getInt("is_static") == 1);
                row.put("jar", rs.getString("jar_path"));
                results.add(row);
            }
        }
        return results;
    }

    /**
     * Find callers of a method. Hierarchy-aware: if you search for callers of Dog.speak(),
     * this also finds calls to Animal.speak() and Mammal.speak() since Dog inherits from them.
     * This handles virtual dispatch — bytecode records the declared type, not the runtime type.
     *
     * Also handles unindexed classes (e.g., JDK classes like java/lang/Runtime) by falling back
     * to a direct LIKE match on callee_owner in method_calls.
     */
    public List<Map<String, Object>> findCallers(String className, String methodName) throws SQLException {
        List<Map<String, Object>> results = new ArrayList<>();
        String sql = """
            WITH RECURSIVE supertypes(name) AS (
                -- The target class itself (indexed)
                SELECT c.name FROM classes c WHERE c.name LIKE ?
                UNION
                -- Walk up: superclass
                SELECT c.super_class FROM supertypes st
                JOIN classes c ON c.name = st.name
                WHERE c.super_class IS NOT NULL
                UNION
                -- Walk up: interfaces
                SELECT i.interface_name FROM supertypes st
                JOIN classes c ON c.name = st.name
                JOIN interfaces i ON i.class_id = c.id
            ),
            targets(name) AS (
                -- All supertypes found via hierarchy walk
                SELECT name FROM supertypes
                UNION
                -- Fallback: direct match on callee_owner for unindexed classes (JDK, third-party)
                -- This ensures Runtime.exec, Object.toString etc. still work
                SELECT DISTINCT mc.callee_owner FROM method_calls mc
                WHERE mc.callee_owner LIKE ? AND mc.callee_name = ?
            )
            SELECT DISTINCT c.name as caller_class, m.name as caller_method, m.descriptor as caller_descriptor,
                   mc.invoke_type, mc.callee_owner as declared_target, j.path as jar_path
            FROM method_calls mc
            JOIN methods m ON mc.caller_method_id = m.id
            JOIN classes c ON m.class_id = c.id
            JOIN jars j ON c.jar_id = j.id
            WHERE mc.callee_name = ?
              AND mc.callee_owner IN (SELECT name FROM targets)
            ORDER BY c.name, m.name
            LIMIT 200
            """;
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, "%" + className + "%");
            ps.setString(2, "%" + className + "%");
            ps.setString(3, methodName);
            ps.setString(4, methodName);
            ResultSet rs = ps.executeQuery();
            while (rs.next()) {
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("caller_class", rs.getString("caller_class"));
                row.put("caller_method", rs.getString("caller_method"));
                row.put("caller_descriptor", rs.getString("caller_descriptor"));
                row.put("invoke_type", rs.getString("invoke_type"));
                row.put("declared_target", rs.getString("declared_target"));
                row.put("jar", rs.getString("jar_path"));
                results.add(row);
            }
        }
        return results;
    }

    public List<Map<String, Object>> findCallees(String className, String methodName) throws SQLException {
        List<Map<String, Object>> results = new ArrayList<>();
        String sql = """
            SELECT DISTINCT mc.callee_owner, mc.callee_name, mc.callee_descriptor, mc.invoke_type
            FROM method_calls mc
            JOIN methods m ON mc.caller_method_id = m.id
            JOIN classes c ON m.class_id = c.id
            WHERE c.name LIKE ? AND m.name = ?
            ORDER BY mc.callee_owner, mc.callee_name
            LIMIT 200
            """;
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, "%" + className + "%");
            ps.setString(2, methodName);
            ResultSet rs = ps.executeQuery();
            while (rs.next()) {
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("callee_class", rs.getString("callee_owner"));
                row.put("callee_method", rs.getString("callee_name"));
                row.put("callee_descriptor", rs.getString("callee_descriptor"));
                row.put("invoke_type", rs.getString("invoke_type"));
                results.add(row);
            }
        }
        return results;
    }

    /**
     * Resolve virtual dispatch: given a declared call target (e.g., Animal.speak()),
     * find all concrete method implementations that could be invoked at runtime.
     * Walks down the type hierarchy and collects methods with matching name+descriptor.
     */
    /**
     * Resolve virtual dispatch: given a declared call target (e.g., Animal.speak()),
     * find all concrete method implementations that could be invoked at runtime.
     * Walks down the type hierarchy and collects methods with matching name+descriptor.
     * Also walks UP from the declared type to find the method descriptor if the declared
     * type doesn't define the method itself (e.g., Mammal.speak() where speak is on Animal).
     */
    public List<Map<String, Object>> resolveDispatch(String className, String methodName) throws SQLException {
        List<Map<String, Object>> results = new ArrayList<>();
        // Find method descriptor — walk up the hierarchy if needed
        String descSql = """
            WITH RECURSIVE supertypes(name) AS (
                SELECT c.name FROM classes c WHERE c.name LIKE ?
                UNION
                SELECT c.super_class FROM supertypes st
                JOIN classes c ON c.name = st.name WHERE c.super_class IS NOT NULL
                UNION
                SELECT i.interface_name FROM supertypes st
                JOIN classes c ON c.name = st.name
                JOIN interfaces i ON i.class_id = c.id
            )
            SELECT m.descriptor FROM methods m
            JOIN classes c ON m.class_id = c.id
            WHERE c.name IN (SELECT name FROM supertypes) AND m.name = ?
            LIMIT 1
            """;
        String descriptor = null;
        try (PreparedStatement ps = conn.prepareStatement(descSql)) {
            ps.setString(1, "%" + className + "%");
            ps.setString(2, methodName);
            ResultSet rs = ps.executeQuery();
            if (rs.next()) {
                descriptor = rs.getString("descriptor");
            }
        }
        if (descriptor == null) return results;

        // The declared class itself (if concrete) + all transitive subtypes with a matching method
        String sql = """
            WITH RECURSIVE subtypes(name) AS (
                -- The declared class itself
                SELECT c.name FROM classes c WHERE c.name LIKE ?
                UNION
                -- Direct subclasses
                SELECT c.name FROM subtypes st
                JOIN classes c ON c.super_class = st.name
                UNION
                -- Implementors
                SELECT c.name FROM subtypes st
                JOIN interfaces i ON i.interface_name = st.name
                JOIN classes c ON i.class_id = c.id
            )
            SELECT c.name as class_name, m.name as method_name, m.descriptor,
                   c.is_abstract, c.is_interface, j.path as jar_path
            FROM subtypes st
            JOIN classes c ON c.name = st.name
            JOIN methods m ON m.class_id = c.id
            JOIN jars j ON c.jar_id = j.id
            WHERE m.name = ? AND m.descriptor = ?
              AND c.is_abstract = 0 AND c.is_interface = 0
            ORDER BY c.name
            LIMIT 200
            """;
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, "%" + className + "%");
            ps.setString(2, methodName);
            ps.setString(3, descriptor);
            ResultSet rs = ps.executeQuery();
            while (rs.next()) {
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("class", rs.getString("class_name"));
                row.put("method", rs.getString("method_name"));
                row.put("descriptor", rs.getString("descriptor"));
                row.put("jar", rs.getString("jar_path"));
                results.add(row);
            }
        }
        return results;
    }

    public List<Map<String, Object>> findImplementations(String interfaceOrClassName) throws SQLException {
        List<Map<String, Object>> results = new ArrayList<>();
        // Find classes implementing an interface
        String sql = """
            SELECT c.name, c.is_interface, c.is_abstract, j.path as jar_path
            FROM classes c
            JOIN jars j ON c.jar_id = j.id
            LEFT JOIN interfaces i ON i.class_id = c.id
            WHERE i.interface_name LIKE ? OR c.super_class LIKE ?
            ORDER BY c.name
            LIMIT 200
            """;
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, "%" + interfaceOrClassName + "%");
            ps.setString(2, "%" + interfaceOrClassName + "%");
            ResultSet rs = ps.executeQuery();
            while (rs.next()) {
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("class", rs.getString("name"));
                row.put("is_interface", rs.getInt("is_interface") == 1);
                row.put("is_abstract", rs.getInt("is_abstract") == 1);
                row.put("jar", rs.getString("jar_path"));
                results.add(row);
            }
        }
        return results;
    }

    public List<Map<String, Object>> getClassHierarchy(String className) throws SQLException {
        List<Map<String, Object>> results = new ArrayList<>();
        // Get the class itself
        String sql = """
            SELECT c.name, c.super_class, c.is_interface, c.is_abstract
            FROM classes c WHERE c.name LIKE ?
            """;
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, "%" + className + "%");
            ResultSet rs = ps.executeQuery();
            while (rs.next()) {
                String name = rs.getString("name");
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("class", name);
                row.put("super_class", rs.getString("super_class"));
                row.put("is_interface", rs.getInt("is_interface") == 1);
                row.put("is_abstract", rs.getInt("is_abstract") == 1);
                row.put("interfaces", getInterfaces(name));
                row.put("subclasses", getDirectSubclasses(name));
                results.add(row);
            }
        }
        return results;
    }

    private List<String> getInterfaces(String className) throws SQLException {
        List<String> ifaces = new ArrayList<>();
        String sql = "SELECT i.interface_name FROM interfaces i JOIN classes c ON i.class_id = c.id WHERE c.name = ?";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, className);
            ResultSet rs = ps.executeQuery();
            while (rs.next()) {
                ifaces.add(rs.getString(1));
            }
        }
        return ifaces;
    }

    private List<String> getDirectSubclasses(String className) throws SQLException {
        List<String> subs = new ArrayList<>();
        String sql = "SELECT name FROM classes WHERE super_class = ?";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, className);
            ResultSet rs = ps.executeQuery();
            while (rs.next()) {
                subs.add(rs.getString(1));
            }
        }
        return subs;
    }

    public List<Map<String, Object>> findFieldReferences(String className, String fieldName) throws SQLException {
        List<Map<String, Object>> results = new ArrayList<>();
        String sql = """
            SELECT c.name as ref_class, m.name as ref_method, m.descriptor as ref_descriptor,
                   fr.access_type, j.path as jar_path
            FROM field_refs fr
            JOIN methods m ON fr.method_id = m.id
            JOIN classes c ON m.class_id = c.id
            JOIN jars j ON c.jar_id = j.id
            WHERE fr.field_owner LIKE ? AND fr.field_name = ?
            ORDER BY c.name, m.name
            LIMIT 200
            """;
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, "%" + className + "%");
            ps.setString(2, fieldName);
            ResultSet rs = ps.executeQuery();
            while (rs.next()) {
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("class", rs.getString("ref_class"));
                row.put("method", rs.getString("ref_method"));
                row.put("descriptor", rs.getString("ref_descriptor"));
                row.put("access_type", rs.getString("access_type"));
                row.put("jar", rs.getString("jar_path"));
                results.add(row);
            }
        }
        return results;
    }

    public List<Map<String, Object>> findAnnotationUsages(String annotationPattern) throws SQLException {
        List<Map<String, Object>> results = new ArrayList<>();
        String sql = """
            SELECT a.annotation_type,
                   c.name as on_class,
                   mc.name as method_class, m.name as method_name, m.descriptor as method_desc,
                   fc.name as field_class, f.name as field_name, f.descriptor as field_desc,
                   j.path as jar_path
            FROM annotations a
            LEFT JOIN classes c ON a.class_id = c.id
            LEFT JOIN methods m ON a.method_id = m.id
            LEFT JOIN classes mc ON m.class_id = mc.id
            LEFT JOIN fields f ON a.field_id = f.id
            LEFT JOIN classes fc ON f.class_id = fc.id
            LEFT JOIN jars j ON j.id = COALESCE(c.jar_id, mc.jar_id, fc.jar_id)
            WHERE a.annotation_type LIKE ?
            ORDER BY a.annotation_type
            LIMIT 200
            """;
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, "%" + annotationPattern + "%");
            ResultSet rs = ps.executeQuery();
            while (rs.next()) {
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("annotation", rs.getString("annotation_type"));
                if (rs.getString("on_class") != null) {
                    row.put("on_class", rs.getString("on_class"));
                }
                if (rs.getString("method_name") != null) {
                    row.put("class", rs.getString("method_class"));
                    row.put("on_method", rs.getString("method_name"));
                    row.put("method_descriptor", rs.getString("method_desc"));
                }
                if (rs.getString("field_name") != null) {
                    row.put("class", rs.getString("field_class"));
                    row.put("on_field", rs.getString("field_name"));
                    row.put("field_descriptor", rs.getString("field_desc"));
                }
                row.put("jar", rs.getString("jar_path"));
                results.add(row);
            }
        }
        return results;
    }

    public List<Map<String, Object>> findAnnotatedMethods(String annotationPattern) throws SQLException {
        List<Map<String, Object>> results = new ArrayList<>();
        String sql = """
            SELECT a.annotation_type, c.name as class_name,
                   m.name as method_name, m.descriptor, m.is_static, m.is_abstract,
                   j.path as jar_path
            FROM annotations a
            JOIN methods m ON a.method_id = m.id
            JOIN classes c ON m.class_id = c.id
            JOIN jars j ON c.jar_id = j.id
            WHERE a.annotation_type LIKE ?
            ORDER BY c.name, m.name
            LIMIT 200
            """;
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, "%" + annotationPattern + "%");
            ResultSet rs = ps.executeQuery();
            while (rs.next()) {
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("annotation", rs.getString("annotation_type"));
                row.put("class", rs.getString("class_name"));
                row.put("method", rs.getString("method_name"));
                row.put("descriptor", rs.getString("descriptor"));
                row.put("is_static", rs.getInt("is_static") == 1);
                row.put("is_abstract", rs.getInt("is_abstract") == 1);
                row.put("jar", rs.getString("jar_path"));
                results.add(row);
            }
        }
        return results;
    }

    public List<Map<String, Object>> grepStrings(String pattern) throws SQLException {
        List<Map<String, Object>> results = new ArrayList<>();
        String sql = """
            SELECT sc.value, c.name as class_name, m.name as method_name, m.descriptor as method_desc,
                   j.path as jar_path
            FROM string_constants sc
            JOIN classes c ON sc.class_id = c.id
            JOIN jars j ON c.jar_id = j.id
            LEFT JOIN methods m ON sc.method_id = m.id
            WHERE sc.value LIKE ?
            ORDER BY c.name, m.name
            LIMIT 200
            """;
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, "%" + pattern + "%");
            ResultSet rs = ps.executeQuery();
            while (rs.next()) {
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("value", rs.getString("value"));
                row.put("class", rs.getString("class_name"));
                if (rs.getString("method_name") != null) {
                    row.put("method", rs.getString("method_name"));
                    row.put("method_descriptor", rs.getString("method_desc"));
                }
                row.put("jar", rs.getString("jar_path"));
                results.add(row);
            }
        }
        return results;
    }

    public List<Map<String, Object>> findSubclassesTransitive(String className) throws SQLException {
        List<Map<String, Object>> results = new ArrayList<>();
        String sql = """
            WITH RECURSIVE subtypes(name, is_interface, is_abstract, depth) AS (
                -- Direct subclasses (extends)
                SELECT c.name, c.is_interface, c.is_abstract, 1
                FROM classes c WHERE c.super_class LIKE ?
                UNION
                -- Direct implementors (implements)
                SELECT c.name, c.is_interface, c.is_abstract, 1
                FROM classes c JOIN interfaces i ON i.class_id = c.id
                WHERE i.interface_name LIKE ?
                UNION
                -- Recursive: subclasses of subclasses
                SELECT c.name, c.is_interface, c.is_abstract, st.depth + 1
                FROM subtypes st
                JOIN classes c ON c.super_class = st.name
                WHERE st.depth < 20
                UNION
                -- Recursive: implementors of sub-interfaces
                SELECT c.name, c.is_interface, c.is_abstract, st.depth + 1
                FROM subtypes st
                JOIN interfaces i ON i.interface_name = st.name
                JOIN classes c ON i.class_id = c.id
                WHERE st.depth < 20
            )
            SELECT DISTINCT s.name, s.is_interface, s.is_abstract, MIN(s.depth) as depth,
                   j.path as jar_path
            FROM subtypes s
            JOIN classes c ON c.name = s.name
            JOIN jars j ON c.jar_id = j.id
            GROUP BY s.name, s.is_interface, s.is_abstract, j.path
            ORDER BY depth, s.name
            LIMIT 500
            """;
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, "%" + className + "%");
            ps.setString(2, "%" + className + "%");
            ResultSet rs = ps.executeQuery();
            while (rs.next()) {
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("class", rs.getString("name"));
                row.put("is_interface", rs.getInt("is_interface") == 1);
                row.put("is_abstract", rs.getInt("is_abstract") == 1);
                row.put("depth", rs.getInt("depth"));
                row.put("jar", rs.getString("jar_path"));
                results.add(row);
            }
        }
        return results;
    }

    public List<Map<String, Object>> findOverrides(String className, String methodName) throws SQLException {
        List<Map<String, Object>> results = new ArrayList<>();
        // First, find the method descriptor from the base class
        String descSql = """
            SELECT m.descriptor FROM methods m
            JOIN classes c ON m.class_id = c.id
            WHERE c.name LIKE ? AND m.name = ?
            LIMIT 1
            """;
        String descriptor = null;
        try (PreparedStatement ps = conn.prepareStatement(descSql)) {
            ps.setString(1, "%" + className + "%");
            ps.setString(2, methodName);
            ResultSet rs = ps.executeQuery();
            if (rs.next()) {
                descriptor = rs.getString("descriptor");
            }
        }
        if (descriptor == null) return results;

        // Find all subclasses (transitive) that have a method with same name+descriptor
        String sql = """
            WITH RECURSIVE subtypes(name) AS (
                SELECT c.name FROM classes c WHERE c.super_class LIKE ?
                UNION
                SELECT c.name FROM classes c JOIN interfaces i ON i.class_id = c.id
                WHERE i.interface_name LIKE ?
                UNION
                SELECT c.name FROM subtypes st
                JOIN classes c ON c.super_class = st.name
                UNION
                SELECT c.name FROM subtypes st
                JOIN interfaces i ON i.interface_name = st.name
                JOIN classes c ON i.class_id = c.id
            )
            SELECT c.name as class_name, m.name as method_name, m.descriptor,
                   m.is_static, m.is_abstract, j.path as jar_path
            FROM subtypes st
            JOIN classes c ON c.name = st.name
            JOIN methods m ON m.class_id = c.id
            JOIN jars j ON c.jar_id = j.id
            WHERE m.name = ? AND m.descriptor = ?
            ORDER BY c.name
            LIMIT 200
            """;
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, "%" + className + "%");
            ps.setString(2, "%" + className + "%");
            ps.setString(3, methodName);
            ps.setString(4, descriptor);
            ResultSet rs = ps.executeQuery();
            while (rs.next()) {
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("class", rs.getString("class_name"));
                row.put("method", rs.getString("method_name"));
                row.put("descriptor", rs.getString("descriptor"));
                row.put("is_static", rs.getInt("is_static") == 1);
                row.put("is_abstract", rs.getInt("is_abstract") == 1);
                row.put("jar", rs.getString("jar_path"));
                results.add(row);
            }
        }
        return results;
    }

    public Map<String, Object> getMethodDetail(String className, String methodName) throws SQLException {
        // Find the method
        String sql = """
            SELECT m.id, m.name, m.descriptor, m.is_static, m.is_abstract,
                   c.name as class_name, j.path as jar_path
            FROM methods m
            JOIN classes c ON m.class_id = c.id
            JOIN jars j ON c.jar_id = j.id
            WHERE c.name LIKE ? AND m.name = ?
            LIMIT 1
            """;
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, "%" + className + "%");
            ps.setString(2, methodName);
            ResultSet rs = ps.executeQuery();
            if (!rs.next()) return null;

            Map<String, Object> result = new LinkedHashMap<>();
            long methodId = rs.getLong("id");
            String fullClassName = rs.getString("class_name");
            result.put("class", fullClassName);
            result.put("method", rs.getString("name"));
            result.put("descriptor", rs.getString("descriptor"));
            result.put("is_static", rs.getInt("is_static") == 1);
            result.put("is_abstract", rs.getInt("is_abstract") == 1);
            result.put("jar", rs.getString("jar_path"));

            // Annotations on this method
            List<String> annotations = new ArrayList<>();
            try (PreparedStatement ps2 = conn.prepareStatement(
                    "SELECT annotation_type FROM annotations WHERE method_id = ?")) {
                ps2.setLong(1, methodId);
                ResultSet rs2 = ps2.executeQuery();
                while (rs2.next()) {
                    annotations.add(rs2.getString("annotation_type"));
                }
            }
            result.put("annotations", annotations);

            // Callers
            result.put("callers", findCallers(fullClassName, methodName));

            // Callees
            result.put("callees", findCallees(fullClassName, methodName));

            // Field accesses
            List<Map<String, Object>> fieldAccesses = new ArrayList<>();
            try (PreparedStatement ps2 = conn.prepareStatement("""
                    SELECT field_owner, field_name, field_descriptor, access_type
                    FROM field_refs WHERE method_id = ?
                    ORDER BY field_owner, field_name
                    """)) {
                ps2.setLong(1, methodId);
                ResultSet rs2 = ps2.executeQuery();
                while (rs2.next()) {
                    Map<String, Object> fa = new LinkedHashMap<>();
                    fa.put("field_owner", rs2.getString("field_owner"));
                    fa.put("field_name", rs2.getString("field_name"));
                    fa.put("field_descriptor", rs2.getString("field_descriptor"));
                    fa.put("access_type", rs2.getString("access_type"));
                    fieldAccesses.add(fa);
                }
            }
            result.put("field_accesses", fieldAccesses);

            return result;
        }
    }

    public List<Map<String, Object>> findClassUsages(String className) throws SQLException {
        List<Map<String, Object>> results = new ArrayList<>();
        // Search in method descriptors (parameter types, return types)
        String likePattern = "%" + className + "%";
        String sql = """
            SELECT DISTINCT 'method_signature' as usage_type,
                   c.name as class_name, m.name as member_name, m.descriptor,
                   j.path as jar_path
            FROM methods m
            JOIN classes c ON m.class_id = c.id
            JOIN jars j ON c.jar_id = j.id
            WHERE m.descriptor LIKE ? AND c.name NOT LIKE ?
            UNION ALL
            SELECT DISTINCT 'field_type' as usage_type,
                   c.name as class_name, f.name as member_name, f.descriptor,
                   j.path as jar_path
            FROM fields f
            JOIN classes c ON f.class_id = c.id
            JOIN jars j ON c.jar_id = j.id
            WHERE f.descriptor LIKE ? AND c.name NOT LIKE ?
            UNION ALL
            SELECT DISTINCT 'method_call' as usage_type,
                   c.name as class_name, m.name as member_name, mc.callee_descriptor as descriptor,
                   j.path as jar_path
            FROM method_calls mc
            JOIN methods m ON mc.caller_method_id = m.id
            JOIN classes c ON m.class_id = c.id
            JOIN jars j ON c.jar_id = j.id
            WHERE mc.callee_owner LIKE ? AND c.name NOT LIKE ?
            ORDER BY class_name, member_name
            LIMIT 200
            """;
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, likePattern);
            ps.setString(2, likePattern);
            ps.setString(3, likePattern);
            ps.setString(4, likePattern);
            ps.setString(5, likePattern);
            ps.setString(6, likePattern);
            ResultSet rs = ps.executeQuery();
            while (rs.next()) {
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("usage_type", rs.getString("usage_type"));
                row.put("class", rs.getString("class_name"));
                row.put("member", rs.getString("member_name"));
                row.put("descriptor", rs.getString("descriptor"));
                row.put("jar", rs.getString("jar_path"));
                results.add(row);
            }
        }
        return results;
    }

    public List<Map<String, Object>> getDependencyGraph(String className) throws SQLException {
        List<Map<String, Object>> results = new ArrayList<>();
        String sql = """
            SELECT DISTINCT dep_class, dep_type FROM (
                -- Method calls: classes we call into
                SELECT mc.callee_owner as dep_class, 'calls' as dep_type
                FROM method_calls mc
                JOIN methods m ON mc.caller_method_id = m.id
                JOIN classes c ON m.class_id = c.id
                WHERE c.name LIKE ?
                UNION
                -- Field refs: classes whose fields we access
                SELECT fr.field_owner as dep_class, 'field_access' as dep_type
                FROM field_refs fr
                JOIN methods m ON fr.method_id = m.id
                JOIN classes c ON m.class_id = c.id
                WHERE c.name LIKE ?
                UNION
                -- Superclass
                SELECT c.super_class as dep_class, 'extends' as dep_type
                FROM classes c WHERE c.name LIKE ? AND c.super_class IS NOT NULL
                UNION
                -- Interfaces
                SELECT i.interface_name as dep_class, 'implements' as dep_type
                FROM interfaces i
                JOIN classes c ON i.class_id = c.id
                WHERE c.name LIKE ?
            )
            WHERE dep_class NOT LIKE ?
            ORDER BY dep_type, dep_class
            LIMIT 200
            """;
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            String likePattern = "%" + className + "%";
            ps.setString(1, likePattern);
            ps.setString(2, likePattern);
            ps.setString(3, likePattern);
            ps.setString(4, likePattern);
            ps.setString(5, likePattern);
            ResultSet rs = ps.executeQuery();
            while (rs.next()) {
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("dependency", rs.getString("dep_class"));
                row.put("type", rs.getString("dep_type"));
                results.add(row);
            }
        }
        return results;
    }

    public Map<String, Object> getStatistics() throws SQLException {
        Map<String, Object> stats = new LinkedHashMap<>();
        try (Statement stmt = conn.createStatement()) {
            stats.put("jars", countQuery(stmt, "SELECT COUNT(*) FROM jars"));
            stats.put("classes", countQuery(stmt, "SELECT COUNT(*) FROM classes"));
            stats.put("interfaces_relations", countQuery(stmt, "SELECT COUNT(*) FROM interfaces"));
            stats.put("methods", countQuery(stmt, "SELECT COUNT(*) FROM methods"));
            stats.put("fields", countQuery(stmt, "SELECT COUNT(*) FROM fields"));
            stats.put("method_calls", countQuery(stmt, "SELECT COUNT(*) FROM method_calls"));
            stats.put("field_refs", countQuery(stmt, "SELECT COUNT(*) FROM field_refs"));
            stats.put("annotations", countQuery(stmt, "SELECT COUNT(*) FROM annotations"));
            stats.put("string_constants", countQuery(stmt, "SELECT COUNT(*) FROM string_constants"));
            stats.put("lambda_refs", countQuery(stmt, "SELECT COUNT(*) FROM lambda_refs"));
            stats.put("type_casts", countQuery(stmt, "SELECT COUNT(*) FROM type_casts"));
            stats.put("exception_handlers", countQuery(stmt, "SELECT COUNT(*) FROM exception_handlers"));
            stats.put("thrown_exceptions", countQuery(stmt, "SELECT COUNT(*) FROM thrown_exceptions"));
        }
        return stats;
    }

    private long countQuery(Statement stmt, String sql) throws SQLException {
        try (ResultSet rs = stmt.executeQuery(sql)) {
            rs.next();
            return rs.getLong(1);
        }
    }

    // --- Package browsing ---

    public List<Map<String, Object>> listPackages() throws SQLException {
        List<Map<String, Object>> results = new ArrayList<>();
        // Extract package from class name (everything before last '/')
        String sql = """
            SELECT CASE WHEN INSTR(c.name, '/') > 0
                        THEN SUBSTR(c.name, 1, LENGTH(c.name) - LENGTH(REPLACE(SUBSTR(c.name, INSTR(c.name, '/')), '/', '')) - LENGTH(SUBSTR(c.name, LENGTH(c.name) - LENGTH(REPLACE(c.name, '/', '')) + 1)))
                        ELSE '(default)' END as pkg,
                   COUNT(*) as class_count
            FROM classes c
            GROUP BY pkg
            ORDER BY pkg
            LIMIT 500
            """;
        // Simpler approach: use reverse + substr trick won't work in SQLite easily.
        // Let's use a different approach with a subquery.
        String sql2 = """
            SELECT pkg, COUNT(*) as class_count, j.path as jar_path FROM (
                SELECT c.jar_id,
                       CASE WHEN c.name LIKE '%/%'
                            THEN SUBSTR(c.name, 1, LENGTH(c.name) - LENGTH(c.name) + LENGTH(c.name) -
                                 LENGTH(REPLACE(c.name, '/', '')) -
                                 LENGTH(SUBSTR(c.name, LENGTH(c.name) - INSTR(REPLACE(SUBSTR(c.name,1), '/', CHAR(1)), CHAR(1)) + 2)))
                            ELSE '(default)' END as pkg
                FROM classes c
            ) sub
            JOIN jars j ON sub.jar_id = j.id
            GROUP BY pkg, j.path
            ORDER BY pkg
            LIMIT 500
            """;
        // Actually, let's just do this properly with RTRIM trick
        try (Statement stmt = conn.createStatement();
             ResultSet rs = stmt.executeQuery("""
                SELECT DISTINCT
                    CASE WHEN INSTR(c.name, '/') > 0
                         THEN SUBSTR(c.name, 1, LENGTH(c.name) - LENGTH(c.name) + LENGTH(RTRIM(c.name, REPLACE(c.name, '/', ''))))
                         ELSE '(default)'
                    END as pkg,
                    COUNT(*) as class_count
                FROM classes c
                GROUP BY pkg
                ORDER BY pkg
                LIMIT 500
             """)) {
            while (rs.next()) {
                Map<String, Object> row = new LinkedHashMap<>();
                String pkg = rs.getString("pkg");
                // RTRIM approach gives us the package with trailing '/', strip it
                if (pkg.endsWith("/")) pkg = pkg.substring(0, pkg.length() - 1);
                row.put("package", pkg);
                row.put("class_count", rs.getInt("class_count"));
                results.add(row);
            }
        }
        return results;
    }

    public List<Map<String, Object>> findClassesInPackage(String packageName) throws SQLException {
        List<Map<String, Object>> results = new ArrayList<>();
        // Match classes whose name starts with package/ and don't have another / after
        String prefix = packageName + "/";
        String sql = """
            SELECT c.name, c.is_interface, c.is_abstract, c.is_enum, c.is_annotation,
                   j.path as jar_path
            FROM classes c
            JOIN jars j ON c.jar_id = j.id
            WHERE c.name LIKE ? AND c.name NOT LIKE ?
            ORDER BY c.name
            LIMIT 200
            """;
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, prefix + "%");
            ps.setString(2, prefix + "%/%");  // exclude sub-packages
            ResultSet rs = ps.executeQuery();
            while (rs.next()) {
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("name", rs.getString("name"));
                row.put("is_interface", rs.getInt("is_interface") == 1);
                row.put("is_abstract", rs.getInt("is_abstract") == 1);
                row.put("is_enum", rs.getInt("is_enum") == 1);
                row.put("is_annotation", rs.getInt("is_annotation") == 1);
                row.put("jar", rs.getString("jar_path"));
                results.add(row);
            }
        }
        return results;
    }

    // --- Find instantiations ---

    public List<Map<String, Object>> findInstantiations(String className) throws SQLException {
        List<Map<String, Object>> results = new ArrayList<>();
        String sql = """
            SELECT DISTINCT c.name as caller_class, m.name as caller_method, m.descriptor as caller_descriptor,
                   mc.callee_owner as instantiated_class, j.path as jar_path
            FROM method_calls mc
            JOIN methods m ON mc.caller_method_id = m.id
            JOIN classes c ON m.class_id = c.id
            JOIN jars j ON c.jar_id = j.id
            WHERE mc.callee_name = '<init>' AND mc.callee_owner LIKE ?
            ORDER BY c.name, m.name
            LIMIT 200
            """;
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, "%" + className + "%");
            ResultSet rs = ps.executeQuery();
            while (rs.next()) {
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("caller_class", rs.getString("caller_class"));
                row.put("caller_method", rs.getString("caller_method"));
                row.put("caller_descriptor", rs.getString("caller_descriptor"));
                row.put("instantiated_class", rs.getString("instantiated_class"));
                row.put("jar", rs.getString("jar_path"));
                results.add(row);
            }
        }
        return results;
    }

    // --- Find methods by signature ---

    public List<Map<String, Object>> findMethodBySignature(String typePattern) throws SQLException {
        List<Map<String, Object>> results = new ArrayList<>();
        String sql = """
            SELECT c.name as class_name, m.name as method_name, m.descriptor,
                   m.is_static, m.is_abstract, j.path as jar_path
            FROM methods m
            JOIN classes c ON m.class_id = c.id
            JOIN jars j ON c.jar_id = j.id
            WHERE m.descriptor LIKE ?
            ORDER BY c.name, m.name
            LIMIT 200
            """;
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, "%" + typePattern + "%");
            ResultSet rs = ps.executeQuery();
            while (rs.next()) {
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("class", rs.getString("class_name"));
                row.put("method", rs.getString("method_name"));
                row.put("descriptor", rs.getString("descriptor"));
                row.put("is_static", rs.getInt("is_static") == 1);
                row.put("is_abstract", rs.getInt("is_abstract") == 1);
                row.put("jar", rs.getString("jar_path"));
                results.add(row);
            }
        }
        return results;
    }

    // --- Lambda / method reference tracking ---

    public List<Map<String, Object>> findLambdas(String className) throws SQLException {
        List<Map<String, Object>> results = new ArrayList<>();
        String sql = """
            SELECT c.name as class_name, m.name as method_name,
                   lr.target_owner, lr.target_name, lr.target_descriptor, lr.kind,
                   j.path as jar_path
            FROM lambda_refs lr
            JOIN methods m ON lr.method_id = m.id
            JOIN classes c ON m.class_id = c.id
            JOIN jars j ON c.jar_id = j.id
            WHERE c.name LIKE ?
            ORDER BY c.name, m.name
            LIMIT 200
            """;
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, "%" + className + "%");
            ResultSet rs = ps.executeQuery();
            while (rs.next()) {
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("class", rs.getString("class_name"));
                row.put("method", rs.getString("method_name"));
                row.put("target_owner", rs.getString("target_owner"));
                row.put("target_name", rs.getString("target_name"));
                row.put("target_descriptor", rs.getString("target_descriptor"));
                row.put("kind", rs.getString("kind"));
                row.put("jar", rs.getString("jar_path"));
                results.add(row);
            }
        }
        return results;
    }

    public List<Map<String, Object>> findMethodRefTargets(String targetClassName, String targetMethodName) throws SQLException {
        List<Map<String, Object>> results = new ArrayList<>();
        String sql = """
            SELECT c.name as caller_class, m.name as caller_method,
                   lr.target_owner, lr.target_name, lr.target_descriptor, lr.kind,
                   j.path as jar_path
            FROM lambda_refs lr
            JOIN methods m ON lr.method_id = m.id
            JOIN classes c ON m.class_id = c.id
            JOIN jars j ON c.jar_id = j.id
            WHERE lr.target_owner LIKE ? AND lr.target_name LIKE ?
            ORDER BY c.name, m.name
            LIMIT 200
            """;
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, "%" + targetClassName + "%");
            ps.setString(2, "%" + targetMethodName + "%");
            ResultSet rs = ps.executeQuery();
            while (rs.next()) {
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("caller_class", rs.getString("caller_class"));
                row.put("caller_method", rs.getString("caller_method"));
                row.put("target_owner", rs.getString("target_owner"));
                row.put("target_name", rs.getString("target_name"));
                row.put("target_descriptor", rs.getString("target_descriptor"));
                row.put("kind", rs.getString("kind"));
                row.put("jar", rs.getString("jar_path"));
                results.add(row);
            }
        }
        return results;
    }

    // --- Type cast tracking ---

    public List<Map<String, Object>> findTypeCasts(String targetType) throws SQLException {
        List<Map<String, Object>> results = new ArrayList<>();
        String sql = """
            SELECT c.name as class_name, m.name as method_name, m.descriptor as method_descriptor,
                   tc.target_type, tc.cast_type, j.path as jar_path
            FROM type_casts tc
            JOIN methods m ON tc.method_id = m.id
            JOIN classes c ON m.class_id = c.id
            JOIN jars j ON c.jar_id = j.id
            WHERE tc.target_type LIKE ?
            ORDER BY c.name, m.name
            LIMIT 200
            """;
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, "%" + targetType + "%");
            ResultSet rs = ps.executeQuery();
            while (rs.next()) {
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("class", rs.getString("class_name"));
                row.put("method", rs.getString("method_name"));
                row.put("method_descriptor", rs.getString("method_descriptor"));
                row.put("target_type", rs.getString("target_type"));
                row.put("cast_type", rs.getString("cast_type"));
                row.put("jar", rs.getString("jar_path"));
                results.add(row);
            }
        }
        return results;
    }

    // --- Exception tracking ---

    public List<Map<String, Object>> findExceptionHandlers(String exceptionType) throws SQLException {
        List<Map<String, Object>> results = new ArrayList<>();
        String sql = """
            SELECT c.name as class_name, m.name as method_name, m.descriptor,
                   eh.exception_type, j.path as jar_path
            FROM exception_handlers eh
            JOIN methods m ON eh.method_id = m.id
            JOIN classes c ON m.class_id = c.id
            JOIN jars j ON c.jar_id = j.id
            WHERE eh.exception_type LIKE ?
            ORDER BY c.name, m.name
            LIMIT 200
            """;
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, "%" + exceptionType + "%");
            ResultSet rs = ps.executeQuery();
            while (rs.next()) {
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("class", rs.getString("class_name"));
                row.put("method", rs.getString("method_name"));
                row.put("descriptor", rs.getString("descriptor"));
                row.put("exception_type", rs.getString("exception_type"));
                row.put("jar", rs.getString("jar_path"));
                results.add(row);
            }
        }
        return results;
    }

    public List<Map<String, Object>> findThrownExceptions(String exceptionType) throws SQLException {
        List<Map<String, Object>> results = new ArrayList<>();
        String sql = """
            SELECT c.name as class_name, m.name as method_name, m.descriptor,
                   te.exception_type, j.path as jar_path
            FROM thrown_exceptions te
            JOIN methods m ON te.method_id = m.id
            JOIN classes c ON m.class_id = c.id
            JOIN jars j ON c.jar_id = j.id
            WHERE te.exception_type LIKE ?
            ORDER BY c.name, m.name
            LIMIT 200
            """;
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, "%" + exceptionType + "%");
            ResultSet rs = ps.executeQuery();
            while (rs.next()) {
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("class", rs.getString("class_name"));
                row.put("method", rs.getString("method_name"));
                row.put("descriptor", rs.getString("descriptor"));
                row.put("exception_type", rs.getString("exception_type"));
                row.put("jar", rs.getString("jar_path"));
                results.add(row);
            }
        }
        return results;
    }

    // --- Enum listing ---

    public List<Map<String, Object>> findEnumConstants(String enumPattern) throws SQLException {
        List<Map<String, Object>> results = new ArrayList<>();
        String sql = """
            SELECT c.name as enum_class, f.name as constant_name, j.path as jar_path
            FROM fields f
            JOIN classes c ON f.class_id = c.id
            JOIN jars j ON c.jar_id = j.id
            WHERE c.is_enum = 1 AND c.name LIKE ?
              AND f.descriptor LIKE '%' || REPLACE(SUBSTR(c.name, LENGTH(c.name) - INSTR(REPLACE(SUBSTR(c.name,1), '/', CHAR(1)), CHAR(1)) + 2), '/', '') || '%'
              AND (f.access & 16384) != 0
            ORDER BY c.name, f.name
            LIMIT 200
            """;
        // ACC_ENUM = 0x4000 = 16384
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, "%" + enumPattern + "%");
            ResultSet rs = ps.executeQuery();
            while (rs.next()) {
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("enum_class", rs.getString("enum_class"));
                row.put("constant", rs.getString("constant_name"));
                row.put("jar", rs.getString("jar_path"));
                results.add(row);
            }
        }
        return results;
    }

    // --- Unused methods ---

    public List<Map<String, Object>> findUnusedMethods(String classPattern) throws SQLException {
        List<Map<String, Object>> results = new ArrayList<>();
        String sql = """
            SELECT c.name as class_name, m.name as method_name, m.descriptor,
                   m.is_static, j.path as jar_path
            FROM methods m
            JOIN classes c ON m.class_id = c.id
            JOIN jars j ON c.jar_id = j.id
            WHERE c.name LIKE ?
              AND m.name NOT IN ('<init>', '<clinit>')
              AND NOT EXISTS (
                  SELECT 1 FROM method_calls mc
                  WHERE mc.callee_owner = c.name AND mc.callee_name = m.name
              )
            ORDER BY c.name, m.name
            LIMIT 200
            """;
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, "%" + classPattern + "%");
            ResultSet rs = ps.executeQuery();
            while (rs.next()) {
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("class", rs.getString("class_name"));
                row.put("method", rs.getString("method_name"));
                row.put("descriptor", rs.getString("descriptor"));
                row.put("is_static", rs.getInt("is_static") == 1);
                row.put("jar", rs.getString("jar_path"));
                results.add(row);
            }
        }
        return results;
    }

    // --- Cross-JAR dependencies ---

    public List<Map<String, Object>> findCrossJarDependencies() throws SQLException {
        List<Map<String, Object>> results = new ArrayList<>();
        String sql = """
            SELECT DISTINCT j1.path as source_jar, j2.path as target_jar, mc.callee_owner as via_class
            FROM method_calls mc
            JOIN methods m ON mc.caller_method_id = m.id
            JOIN classes c1 ON m.class_id = c1.id
            JOIN jars j1 ON c1.jar_id = j1.id
            JOIN classes c2 ON c2.name = mc.callee_owner
            JOIN jars j2 ON c2.jar_id = j2.id
            WHERE j1.id != j2.id
            ORDER BY j1.path, j2.path
            LIMIT 500
            """;
        try (Statement stmt = conn.createStatement();
             ResultSet rs = stmt.executeQuery(sql)) {
            while (rs.next()) {
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("source_jar", rs.getString("source_jar"));
                row.put("target_jar", rs.getString("target_jar"));
                row.put("via_class", rs.getString("via_class"));
                results.add(row);
            }
        }
        return results;
    }

    public Map<String, Object> getClassDetail(String className) throws SQLException {
        Map<String, Object> result = new LinkedHashMap<>();
        String sql = """
            SELECT c.*, j.path as jar_path FROM classes c
            JOIN jars j ON c.jar_id = j.id
            WHERE c.name = ?
            """;
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, className);
            ResultSet rs = ps.executeQuery();
            if (!rs.next()) return null;
            result.put("name", rs.getString("name"));
            result.put("super_class", rs.getString("super_class"));
            result.put("is_interface", rs.getInt("is_interface") == 1);
            result.put("is_abstract", rs.getInt("is_abstract") == 1);
            result.put("is_enum", rs.getInt("is_enum") == 1);
            result.put("source_file", rs.getString("source_file"));
            result.put("jar", rs.getString("jar_path"));
            long classId = rs.getLong("id");

            result.put("interfaces", getInterfaces(className));

            // Methods
            List<Map<String, Object>> methods = new ArrayList<>();
            try (PreparedStatement ps2 = conn.prepareStatement(
                    "SELECT name, descriptor, is_static, is_abstract FROM methods WHERE class_id = ? ORDER BY name")) {
                ps2.setLong(1, classId);
                ResultSet rs2 = ps2.executeQuery();
                while (rs2.next()) {
                    Map<String, Object> m = new LinkedHashMap<>();
                    m.put("name", rs2.getString("name"));
                    m.put("descriptor", rs2.getString("descriptor"));
                    m.put("is_static", rs2.getInt("is_static") == 1);
                    m.put("is_abstract", rs2.getInt("is_abstract") == 1);
                    methods.add(m);
                }
            }
            result.put("methods", methods);

            // Fields
            List<Map<String, Object>> fields = new ArrayList<>();
            try (PreparedStatement ps2 = conn.prepareStatement(
                    "SELECT name, descriptor, is_static FROM fields WHERE class_id = ? ORDER BY name")) {
                ps2.setLong(1, classId);
                ResultSet rs2 = ps2.executeQuery();
                while (rs2.next()) {
                    Map<String, Object> f = new LinkedHashMap<>();
                    f.put("name", rs2.getString("name"));
                    f.put("descriptor", rs2.getString("descriptor"));
                    f.put("is_static", rs2.getInt("is_static") == 1);
                    fields.add(f);
                }
            }
            result.put("fields", fields);
        }
        return result;
    }

    public void removeJar(String path) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement("SELECT id FROM jars WHERE path = ?")) {
            ps.setString(1, path);
            ResultSet rs = ps.executeQuery();
            if (rs.next()) {
                deleteJar(rs.getLong(1));
            }
        }
    }

    @Override
    public void close() throws SQLException {
        if (conn != null && !conn.isClosed()) {
            conn.close();
        }
    }
}
