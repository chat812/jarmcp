package com.jarmcp;

import javax.tools.*;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.jar.*;

/**
 * Compiles test fixture classes into a JAR for integration testing.
 */
public class TestHelper {

    public static Path createTestJar(Path tempDir) throws Exception {
        // Find fixture source files
        Path fixtureDir = Path.of("src/test/java/com/jarmcp/testfixture");
        List<File> sourceFiles = new ArrayList<>();
        try (var stream = Files.walk(fixtureDir)) {
            stream.filter(p -> p.toString().endsWith(".java"))
                  .forEach(p -> sourceFiles.add(p.toFile()));
        }

        // Compile
        Path classesDir = tempDir.resolve("classes");
        Files.createDirectories(classesDir);

        JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        StandardJavaFileManager fileManager = compiler.getStandardFileManager(null, null, null);
        fileManager.setLocation(StandardLocation.CLASS_OUTPUT, List.of(classesDir.toFile()));

        Iterable<? extends JavaFileObject> compilationUnits = fileManager.getJavaFileObjectsFromFiles(sourceFiles);
        JavaCompiler.CompilationTask task = compiler.getTask(null, fileManager, null, null, null, compilationUnits);
        if (!task.call()) {
            throw new RuntimeException("Compilation of test fixtures failed");
        }
        fileManager.close();

        // Package into JAR
        Path jarPath = tempDir.resolve("test-fixture.jar");
        try (JarOutputStream jos = new JarOutputStream(new FileOutputStream(jarPath.toFile()))) {
            try (var stream = Files.walk(classesDir)) {
                stream.filter(Files::isRegularFile).forEach(classFile -> {
                    String entryName = classesDir.relativize(classFile).toString().replace(File.separatorChar, '/');
                    try {
                        jos.putNextEntry(new JarEntry(entryName));
                        Files.copy(classFile, jos);
                        jos.closeEntry();
                    } catch (IOException e) {
                        throw new UncheckedIOException(e);
                    }
                });
            }
        }

        return jarPath;
    }
}
