package com.jarmcp;

import com.jarmcp.analyzer.Decompiler;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.*;

import static org.junit.jupiter.api.Assertions.*;

class DecompilerTest {

    @TempDir
    Path tempDir;

    private Path testJar;

    @BeforeEach
    void setUp() throws Exception {
        testJar = TestHelper.createTestJar(tempDir);
    }

    @Test
    void decompile_dog() throws Exception {
        String source = Decompiler.decompile(testJar.toString(), "com/jarmcp/testfixture/Dog");
        assertNotNull(source);
        assertFalse(source.isEmpty());
        // Should contain class declaration and method bodies
        assertTrue(source.contains("class Dog"), "Should contain class name");
        assertTrue(source.contains("speak"), "Should contain speak method");
        assertTrue(source.contains("Woof"), "Should contain string literal");
        assertTrue(source.contains("doTrick"), "Should contain doTrick method");
    }

    @Test
    void decompile_interface() throws Exception {
        String source = Decompiler.decompile(testJar.toString(), "com/jarmcp/testfixture/Animal");
        assertNotNull(source);
        assertTrue(source.contains("interface Animal"), "Should contain interface declaration");
        assertTrue(source.contains("speak"), "Should contain speak method");
        assertTrue(source.contains("legs"), "Should contain legs method");
    }

    @Test
    void decompile_shelter() throws Exception {
        String source = Decompiler.decompile(testJar.toString(), "com/jarmcp/testfixture/Shelter");
        assertNotNull(source);
        assertTrue(source.contains("rollCall"), "Should contain rollCall method");
        assertTrue(source.contains("adoptDog"), "Should contain adoptDog method");
    }

    @Test
    void decompile_classNotFound() {
        assertThrows(Exception.class, () ->
                Decompiler.decompile(testJar.toString(), "com/no/Such"));
    }

    @Test
    void decompile_jarNotFound() {
        assertThrows(Exception.class, () ->
                Decompiler.decompile("/no/such.jar", "com/jarmcp/testfixture/Dog"));
    }
}
