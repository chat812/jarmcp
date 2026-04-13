package com.jarmcp.analyzer;

import org.benf.cfr.reader.api.CfrDriver;
import org.benf.cfr.reader.api.ClassFileSource;
import org.benf.cfr.reader.api.OutputSinkFactory;
import org.benf.cfr.reader.api.SinkReturns;

import java.io.*;
import java.util.*;
import java.util.jar.*;

public class Decompiler {

    /**
     * Decompile a single class from a JAR file.
     *
     * @param jarPath   path to the JAR
     * @param className internal class name (e.g., "com/example/MyClass")
     * @return decompiled Java source code
     */
    public static String decompile(String jarPath, String className) throws Exception {
        String classEntry = className + ".class";
        StringBuilder result = new StringBuilder();

        // Read the class bytes from the JAR
        byte[] classBytes;
        try (JarFile jarFile = new JarFile(jarPath)) {
            JarEntry entry = jarFile.getJarEntry(classEntry);
            if (entry == null) {
                throw new FileNotFoundException("Class not found in JAR: " + classEntry);
            }
            try (InputStream is = jarFile.getInputStream(entry)) {
                classBytes = is.readAllBytes();
            }
        }

        // Set up CFR with a custom output sink to capture the result
        OutputSinkFactory sinkFactory = new OutputSinkFactory() {
            @Override
            public List<SinkClass> getSupportedSinks(SinkType sinkType, Collection<SinkClass> available) {
                return List.of(SinkClass.STRING);
            }

            @Override
            public <T> Sink<T> getSink(SinkType sinkType, SinkClass sinkClass) {
                if (sinkType == SinkType.JAVA) {
                    return t -> result.append(t.toString());
                }
                return t -> {};
            }
        };

        // Use a ClassFileSource that serves the class from memory
        ClassFileSource classFileSource = new ClassFileSource() {
            @Override
            public void informAnalysisRelativePathDetail(String usePath, String specPath) {}

            @Override
            public Collection<String> addJar(String jarPath) {
                return Collections.emptyList();
            }

            @Override
            public String getPossiblyRenamedPath(String path) {
                return path;
            }

            @Override
            public org.benf.cfr.reader.bytecode.analysis.parse.utils.Pair<byte[], String> getClassFileContent(String path) throws IOException {
                String normalizedPath = path.replace('\\', '/');
                if (normalizedPath.equals(classEntry) || normalizedPath.equals(className.replace('/', '.') + ".class")) {
                    return org.benf.cfr.reader.bytecode.analysis.parse.utils.Pair.make(classBytes, classEntry);
                }
                // Try to load from the JAR for inner/related classes
                try (JarFile jf = new JarFile(jarPath)) {
                    JarEntry je = jf.getJarEntry(normalizedPath);
                    if (je != null) {
                        try (InputStream is = jf.getInputStream(je)) {
                            return org.benf.cfr.reader.bytecode.analysis.parse.utils.Pair.make(is.readAllBytes(), normalizedPath);
                        }
                    }
                }
                // Fall back to system classloader
                String resourcePath = normalizedPath.endsWith(".class") ? normalizedPath : normalizedPath + ".class";
                InputStream is = ClassLoader.getSystemResourceAsStream(resourcePath);
                if (is != null) {
                    try {
                        return org.benf.cfr.reader.bytecode.analysis.parse.utils.Pair.make(is.readAllBytes(), normalizedPath);
                    } finally {
                        is.close();
                    }
                }
                throw new IOException("Cannot find class: " + path);
            }
        };

        Map<String, String> options = new HashMap<>();
        options.put("showversion", "false");
        options.put("hideutf", "false");

        CfrDriver driver = new CfrDriver.Builder()
                .withClassFileSource(classFileSource)
                .withOutputSink(sinkFactory)
                .withOptions(options)
                .build();

        driver.analyse(List.of(classEntry));

        return result.toString().trim();
    }
}
