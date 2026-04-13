package com.jarmcp.analyzer;

import com.jarmcp.db.CodeDatabase;
import org.objectweb.asm.*;
import org.objectweb.asm.tree.*;

import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.jar.*;
import java.util.zip.*;

public class JarAnalyzer {

    private final CodeDatabase db;

    public JarAnalyzer(CodeDatabase db) {
        this.db = db;
    }

    /**
     * Index all JAR files in a directory (non-recursive).
     * Returns total classes indexed across all JARs.
     */
    public Map<String, Object> analyzeDirectory(String dirPath) throws Exception {
        Path dir = Paths.get(dirPath).toAbsolutePath();
        if (!Files.isDirectory(dir)) {
            throw new FileNotFoundException("Directory not found: " + dir);
        }
        int totalClasses = 0;
        int jarCount = 0;
        List<String> errors = new java.util.ArrayList<>();
        try (var stream = Files.list(dir)) {
            for (Path p : stream.filter(p -> p.toString().endsWith(".jar")).toList()) {
                try {
                    totalClasses += analyzeJar(p.toString());
                    jarCount++;
                } catch (Exception e) {
                    errors.add(p.getFileName().toString() + ": " + e.getMessage());
                }
            }
        }
        Map<String, Object> result = new java.util.LinkedHashMap<>();
        result.put("jars_indexed", jarCount);
        result.put("total_classes", totalClasses);
        if (!errors.isEmpty()) {
            result.put("errors", errors);
        }
        return result;
    }

    /**
     * Index the JDK standard library modules.
     * Java 9+ uses jrt:/ filesystem; Java 8 uses rt.jar.
     */
    public Map<String, Object> analyzeJdk() throws Exception {
        // Try jrt:/ filesystem first (Java 9+)
        try {
            java.net.URI jrtUri = java.net.URI.create("jrt:/");
            java.nio.file.FileSystem jrtFs;
            try {
                jrtFs = FileSystems.getFileSystem(jrtUri);
            } catch (Exception e) {
                jrtFs = FileSystems.newFileSystem(jrtUri, Map.of());
            }
            Path modulesRoot = jrtFs.getPath("/modules");
            int totalClasses = 0;
            int moduleCount = 0;
            List<String> modules = new ArrayList<>();
            try (var stream = Files.list(modulesRoot)) {
                for (Path moduleDir : stream.toList()) {
                    String moduleName = moduleDir.getFileName().toString();
                    int count = analyzeJrtModule(moduleDir, moduleName);
                    totalClasses += count;
                    moduleCount++;
                    modules.add(moduleName + " (" + count + " classes)");
                }
            }
            Map<String, Object> result = new LinkedHashMap<>();
            result.put("source", "jrt:/ (Java " + System.getProperty("java.version") + ")");
            result.put("modules_indexed", moduleCount);
            result.put("total_classes", totalClasses);
            result.put("modules", modules);
            return result;
        } catch (Exception e) {
            // Fall back to rt.jar (Java 8)
            String javaHome = System.getProperty("java.home");
            Path rtJar = Paths.get(javaHome, "lib", "rt.jar");
            if (Files.exists(rtJar)) {
                int count = analyzeJar(rtJar.toString());
                Map<String, Object> result = new LinkedHashMap<>();
                result.put("source", rtJar.toString());
                result.put("total_classes", count);
                return result;
            }
            throw new FileNotFoundException(
                    "Cannot locate JDK classes. jrt:/ failed: " + e.getMessage() +
                    ". rt.jar not found at: " + rtJar);
        }
    }

    private int analyzeJrtModule(Path moduleDir, String moduleName) throws Exception {
        // Use module name as the "jar path" in the DB
        String pseudoPath = "jrt:/" + moduleName;

        db.beginTransaction();
        try {
            long jarId = db.insertJar(pseudoPath);
            int classCount = 0;

            try (var stream = Files.walk(moduleDir)) {
                for (Path classFile : stream.filter(p -> p.toString().endsWith(".class")).toList()) {
                    try (InputStream is = Files.newInputStream(classFile)) {
                        analyzeClass(jarId, is);
                        classCount++;
                    } catch (Exception e) {
                        // Skip malformed classes
                    }
                }
            }

            db.commitTransaction();
            return classCount;
        } catch (Exception e) {
            db.rollbackTransaction();
            throw e;
        }
    }

    public int analyzeJar(String jarPath) throws Exception {
        Path path = Paths.get(jarPath).toAbsolutePath();
        if (!Files.exists(path)) {
            throw new FileNotFoundException("JAR not found: " + path);
        }

        db.beginTransaction();
        try {
            long jarId = db.insertJar(path.toString());
            int classCount = 0;

            try (JarFile jarFile = new JarFile(path.toFile())) {
                var entries = jarFile.entries();
                while (entries.hasMoreElements()) {
                    JarEntry entry = entries.nextElement();
                    if (entry.getName().endsWith(".class") && !entry.isDirectory()) {
                        try (InputStream is = jarFile.getInputStream(entry)) {
                            analyzeClass(jarId, is);
                            classCount++;
                        } catch (Exception e) {
                            // Skip malformed classes
                            System.err.println("Warning: skipping " + entry.getName() + ": " + e.getMessage());
                        }
                    }
                }
            }

            db.commitTransaction();
            return classCount;
        } catch (Exception e) {
            db.rollbackTransaction();
            throw e;
        }
    }

    private void analyzeClass(long jarId, InputStream is) throws Exception {
        ClassReader cr = new ClassReader(is);
        ClassNode cn = new ClassNode();
        cr.accept(cn, ClassReader.SKIP_FRAMES);

        int access = cn.access;
        boolean isInterface = (access & Opcodes.ACC_INTERFACE) != 0;
        boolean isAbstract = (access & Opcodes.ACC_ABSTRACT) != 0;
        boolean isEnum = (access & Opcodes.ACC_ENUM) != 0;
        boolean isAnnotation = (access & Opcodes.ACC_ANNOTATION) != 0;

        long classId = db.insertClass(jarId, cn.name, cn.superName, access,
                isInterface, isAbstract, isEnum, isAnnotation, cn.sourceFile);

        // Interfaces
        if (cn.interfaces != null) {
            for (String iface : cn.interfaces) {
                db.insertInterface(classId, iface);
            }
        }

        // Class annotations
        if (cn.visibleAnnotations != null) {
            for (AnnotationNode an : cn.visibleAnnotations) {
                db.insertAnnotation(classId, null, null, an.desc);
            }
        }
        if (cn.invisibleAnnotations != null) {
            for (AnnotationNode an : cn.invisibleAnnotations) {
                db.insertAnnotation(classId, null, null, an.desc);
            }
        }

        // Fields
        if (cn.fields != null) {
            for (FieldNode fn : cn.fields) {
                boolean fStatic = (fn.access & Opcodes.ACC_STATIC) != 0;
                long fieldId = db.insertField(classId, fn.name, fn.desc, fn.access, fStatic);

                // Capture constant field string values
                if (fn.value instanceof String s) {
                    db.insertStringConstant(classId, null, s);
                }

                if (fn.visibleAnnotations != null) {
                    for (AnnotationNode an : fn.visibleAnnotations) {
                        db.insertAnnotation(null, null, fieldId, an.desc);
                    }
                }
                if (fn.invisibleAnnotations != null) {
                    for (AnnotationNode an : fn.invisibleAnnotations) {
                        db.insertAnnotation(null, null, fieldId, an.desc);
                    }
                }
            }
        }

        // Methods
        if (cn.methods != null) {
            for (MethodNode mn : cn.methods) {
                boolean mStatic = (mn.access & Opcodes.ACC_STATIC) != 0;
                boolean mAbstract = (mn.access & Opcodes.ACC_ABSTRACT) != 0;
                long methodId = db.insertMethod(classId, mn.name, mn.desc, mn.access, mStatic, mAbstract);

                // Method annotations
                if (mn.visibleAnnotations != null) {
                    for (AnnotationNode an : mn.visibleAnnotations) {
                        db.insertAnnotation(null, methodId, null, an.desc);
                    }
                }
                if (mn.invisibleAnnotations != null) {
                    for (AnnotationNode an : mn.invisibleAnnotations) {
                        db.insertAnnotation(null, methodId, null, an.desc);
                    }
                }

                // Thrown exceptions (from method signature)
                if (mn.exceptions != null) {
                    for (String ex : mn.exceptions) {
                        db.insertThrownException(methodId, ex);
                    }
                }

                // Exception handlers (try-catch blocks)
                if (mn.tryCatchBlocks != null) {
                    for (TryCatchBlockNode tcb : mn.tryCatchBlocks) {
                        db.insertExceptionHandler(methodId, tcb.type);
                    }
                }

                // Analyze instructions
                if (mn.instructions != null) {
                    for (AbstractInsnNode insn : mn.instructions) {
                        if (insn instanceof MethodInsnNode mi) {
                            String invokeType = switch (insn.getOpcode()) {
                                case Opcodes.INVOKEVIRTUAL -> "VIRTUAL";
                                case Opcodes.INVOKEINTERFACE -> "INTERFACE";
                                case Opcodes.INVOKESPECIAL -> "SPECIAL";
                                case Opcodes.INVOKESTATIC -> "STATIC";
                                default -> "UNKNOWN";
                            };
                            db.insertMethodCall(methodId, mi.owner, mi.name, mi.desc, invokeType);
                        } else if (insn instanceof InvokeDynamicInsnNode indy) {
                            // Lambda or method reference
                            if (indy.bsmArgs != null) {
                                for (Object arg : indy.bsmArgs) {
                                    if (arg instanceof org.objectweb.asm.Handle h) {
                                        String kind = switch (h.getTag()) {
                                            case Opcodes.H_INVOKEVIRTUAL -> "VIRTUAL";
                                            case Opcodes.H_INVOKESTATIC -> "STATIC";
                                            case Opcodes.H_INVOKESPECIAL -> "SPECIAL";
                                            case Opcodes.H_INVOKEINTERFACE -> "INTERFACE";
                                            case Opcodes.H_NEWINVOKESPECIAL -> "CONSTRUCTOR";
                                            default -> "UNKNOWN";
                                        };
                                        // Synthetic lambda bodies start with "lambda$"
                                        boolean isMethodRef = !h.getName().startsWith("lambda$");
                                        db.insertLambdaRef(methodId, h.getOwner(), h.getName(),
                                                h.getDesc(), isMethodRef ? "METHOD_REF" : "LAMBDA");
                                    }
                                }
                            }
                        } else if (insn instanceof LdcInsnNode ldc && ldc.cst instanceof String s) {
                            db.insertStringConstant(classId, methodId, s);
                        } else if (insn instanceof FieldInsnNode fi) {
                            String accessType = switch (insn.getOpcode()) {
                                case Opcodes.GETFIELD, Opcodes.GETSTATIC -> "READ";
                                case Opcodes.PUTFIELD, Opcodes.PUTSTATIC -> "WRITE";
                                default -> "UNKNOWN";
                            };
                            db.insertFieldRef(methodId, fi.owner, fi.name, fi.desc, accessType);
                        } else if (insn instanceof TypeInsnNode ti) {
                            if (ti.getOpcode() == Opcodes.CHECKCAST) {
                                db.insertTypeCast(methodId, ti.desc, "CAST");
                            } else if (ti.getOpcode() == Opcodes.INSTANCEOF) {
                                db.insertTypeCast(methodId, ti.desc, "INSTANCEOF");
                            }
                        }
                    }
                }
            }
        }
    }
}
