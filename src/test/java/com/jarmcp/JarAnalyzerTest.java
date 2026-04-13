package com.jarmcp;

import com.jarmcp.analyzer.JarAnalyzer;
import com.jarmcp.db.CodeDatabase;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.*;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

class JarAnalyzerTest {

    @TempDir
    Path tempDir;

    private CodeDatabase db;
    private JarAnalyzer analyzer;
    private Path testJar;

    @BeforeEach
    void setUp() throws Exception {
        db = new CodeDatabase(tempDir.resolve("test.db").toString());
        analyzer = new JarAnalyzer(db);
        testJar = TestHelper.createTestJar(tempDir);
    }

    @AfterEach
    void tearDown() throws Exception {
        db.close();
    }

    @Test
    void indexJar_countsClasses() throws Exception {
        int count = analyzer.analyzeJar(testJar.toString());
        assertEquals(8, count, "Should index all 8 fixture classes");
    }

    @Test
    void indexJar_reindexReplaces() throws Exception {
        analyzer.analyzeJar(testJar.toString());
        int count = analyzer.analyzeJar(testJar.toString());
        assertEquals(8, count);
        // Should only have one jar entry
        var jars = db.listIndexedJars();
        assertEquals(1, jars.size());
    }

    @Test
    void indexJar_nonExistentThrows() {
        assertThrows(Exception.class, () -> analyzer.analyzeJar("/no/such/file.jar"));
    }
}
