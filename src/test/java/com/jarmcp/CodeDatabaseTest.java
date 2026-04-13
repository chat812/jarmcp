package com.jarmcp;

import com.jarmcp.analyzer.JarAnalyzer;
import com.jarmcp.db.CodeDatabase;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.*;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

class CodeDatabaseTest {

    @TempDir
    Path tempDir;

    private CodeDatabase db;
    private Path testJar;

    @BeforeEach
    void setUp() throws Exception {
        db = new CodeDatabase(tempDir.resolve("test.db").toString());
        testJar = TestHelper.createTestJar(tempDir);
        new JarAnalyzer(db).analyzeJar(testJar.toString());
    }

    @AfterEach
    void tearDown() throws Exception {
        db.close();
    }

    // --- list / find class ---

    @Test
    void listIndexedJars() throws Exception {
        var jars = db.listIndexedJars();
        assertEquals(1, jars.size());
        assertEquals(8, ((Number) jars.get(0).get("class_count")).intValue());
    }

    @Test
    void findClass_bySimpleName() throws Exception {
        var results = db.findClass("Dog");
        assertFalse(results.isEmpty());
        assertTrue(results.stream().anyMatch(r -> r.get("name").toString().endsWith("Dog")));
    }

    @Test
    void findClass_byPackage() throws Exception {
        var results = db.findClass("testfixture");
        assertEquals(8, results.size(), "All 8 fixture classes contain 'testfixture' in name");
    }

    @Test
    void findClass_noMatch() throws Exception {
        var results = db.findClass("NonExistentXYZ123");
        assertTrue(results.isEmpty());
    }

    // --- class detail ---

    @Test
    void classDetail_dog() throws Exception {
        var detail = db.getClassDetail("com/jarmcp/testfixture/Dog");
        assertNotNull(detail);
        assertEquals("com/jarmcp/testfixture/Dog", detail.get("name"));
        assertEquals("com/jarmcp/testfixture/Mammal", detail.get("super_class"));
        assertFalse((Boolean) detail.get("is_interface"));

        @SuppressWarnings("unchecked")
        var methods = (List<Map<String, Object>>) detail.get("methods");
        var methodNames = methods.stream().map(m -> m.get("name").toString()).toList();
        assertTrue(methodNames.contains("speak"));
        assertTrue(methodNames.contains("isTrained"));
        assertTrue(methodNames.contains("doTrick"));

        @SuppressWarnings("unchecked")
        var fields = (List<Map<String, Object>>) detail.get("fields");
        var fieldNames = fields.stream().map(f -> f.get("name").toString()).toList();
        assertTrue(fieldNames.contains("trained"));
    }

    @Test
    void classDetail_interface() throws Exception {
        var detail = db.getClassDetail("com/jarmcp/testfixture/Animal");
        assertNotNull(detail);
        assertTrue((Boolean) detail.get("is_interface"));

        @SuppressWarnings("unchecked")
        var methods = (List<Map<String, Object>>) detail.get("methods");
        var methodNames = methods.stream().map(m -> m.get("name").toString()).toList();
        assertTrue(methodNames.contains("speak"));
        assertTrue(methodNames.contains("legs"));
    }

    @Test
    void classDetail_notFound() throws Exception {
        assertNull(db.getClassDetail("com/no/Such"));
    }

    // --- find method ---

    @Test
    void findMethod_speak() throws Exception {
        var results = db.findMethod("speak");
        // Dog, Cat, Parrot, and Animal all have speak
        assertTrue(results.size() >= 4);
    }

    @Test
    void findMethod_adoptDog() throws Exception {
        var results = db.findMethod("adoptDog");
        assertEquals(1, results.size());
        assertTrue(results.get(0).get("class").toString().contains("Shelter"));
    }

    // --- find field ---

    @Test
    void findField_trained() throws Exception {
        var results = db.findField("trained");
        assertFalse(results.isEmpty());
        assertTrue(results.stream().anyMatch(r -> r.get("class").toString().contains("Dog")));
    }

    @Test
    void findField_catCount() throws Exception {
        var results = db.findField("catCount");
        assertFalse(results.isEmpty());
        var match = results.stream().filter(r -> r.get("field").equals("catCount")).findFirst().orElseThrow();
        assertTrue((Boolean) match.get("is_static"));
    }

    // --- find callers (hierarchy-aware) ---

    @Test
    void findCallers_speak() throws Exception {
        // Shelter.rollCall calls Animal.speak
        var results = db.findCallers("Animal", "speak");
        assertFalse(results.isEmpty(), "speak() should have at least one caller");
        assertTrue(results.stream().anyMatch(r ->
                r.get("caller_class").toString().contains("Shelter") &&
                r.get("caller_method").equals("rollCall")));
    }

    @Test
    void findCallers_speak_virtualDispatch() throws Exception {
        // KEY TEST: searching for callers of Dog.speak() should find Shelter.rollCall
        // even though bytecode records the call as Animal.speak() (the declared type).
        // The hierarchy-aware query walks up Dog -> Mammal -> Animal and finds the call.
        var results = db.findCallers("Dog", "speak");
        assertFalse(results.isEmpty(), "Dog.speak callers should include virtual calls via Animal.speak");
        assertTrue(results.stream().anyMatch(r ->
                r.get("caller_class").toString().contains("Shelter") &&
                r.get("caller_method").equals("rollCall")),
                "Shelter.rollCall calls Animal.speak() which dispatches to Dog.speak()");
        // The declared_target should show it was called as Animal.speak
        assertTrue(results.stream().anyMatch(r ->
                r.get("declared_target").toString().contains("Animal")));
    }

    @Test
    void findCallers_unindexedClass() throws Exception {
        // println is on java/io/PrintStream — a JDK class, NOT in our indexed JAR.
        // The fallback direct match on callee_owner should still find callers.
        var results = db.findCallers("PrintStream", "println");
        assertFalse(results.isEmpty(), "Should find callers of PrintStream.println even though PrintStream is not indexed");
        // Dog.doTrick and Shelter.rollCall both call System.out.println
        assertTrue(results.stream().anyMatch(r ->
                r.get("caller_class").toString().contains("Dog") &&
                r.get("caller_method").equals("doTrick")));
    }

    @Test
    void findCallers_getName() throws Exception {
        // Dog.doTrick calls getName - bytecode resolves to Dog as the owner
        var results = db.findCallers("Dog", "getName");
        assertTrue(results.stream().anyMatch(r ->
                r.get("caller_class").toString().contains("Dog") &&
                r.get("caller_method").equals("doTrick")));
    }

    @Test
    void findCallers_isTrained() throws Exception {
        // Dog.doTrick calls Dog.isTrained
        var results = db.findCallers("Dog", "isTrained");
        assertFalse(results.isEmpty());
        assertTrue(results.stream().anyMatch(r ->
                r.get("caller_method").equals("doTrick")));
    }

    // --- resolve dispatch ---

    @Test
    void resolveDispatch_animalSpeak() throws Exception {
        // Animal.speak() can dispatch to Dog.speak(), Cat.speak(), Parrot.speak()
        var results = db.resolveDispatch("Animal", "speak");
        var names = results.stream().map(r -> r.get("class").toString()).toList();
        assertTrue(names.stream().anyMatch(n -> n.contains("Dog")));
        assertTrue(names.stream().anyMatch(n -> n.contains("Cat")));
        assertTrue(names.stream().anyMatch(n -> n.contains("Parrot")));
        // Should NOT include Animal (interface) or Mammal (abstract)
        assertTrue(results.stream().noneMatch(r ->
                r.get("class").toString().contains("Animal")),
                "Interface Animal should not be in dispatch targets");
    }

    @Test
    void resolveDispatch_mammalSpeak() throws Exception {
        // Mammal.speak() dispatches to Dog.speak(), Cat.speak() (not Parrot — not a Mammal)
        var results = db.resolveDispatch("Mammal", "speak");
        var names = results.stream().map(r -> r.get("class").toString()).toList();
        assertTrue(names.stream().anyMatch(n -> n.contains("Dog")));
        assertTrue(names.stream().anyMatch(n -> n.contains("Cat")));
        assertTrue(names.stream().noneMatch(n -> n.contains("Parrot")),
                "Parrot is not a Mammal subtype");
    }

    @Test
    void resolveDispatch_leafClass() throws Exception {
        // Dog.speak() only dispatches to Dog itself
        var results = db.resolveDispatch("Dog", "speak");
        assertEquals(1, results.size());
        assertTrue(results.get(0).get("class").toString().contains("Dog"));
    }

    @Test
    void resolveDispatch_noMatch() throws Exception {
        var results = db.resolveDispatch("Animal", "nonExistent");
        assertTrue(results.isEmpty());
    }

    // --- find callees ---

    @Test
    void findCallees_doTrick() throws Exception {
        var results = db.findCallees("Dog", "doTrick");
        assertFalse(results.isEmpty());
        var calleeNames = results.stream().map(r -> r.get("callee_method").toString()).toList();
        assertTrue(calleeNames.contains("isTrained"));
        assertTrue(calleeNames.contains("getName"));
    }

    @Test
    void findCallees_adoptDog() throws Exception {
        var results = db.findCallees("Shelter", "adoptDog");
        var calleeNames = results.stream().map(r -> r.get("callee_method").toString()).toList();
        assertTrue(calleeNames.contains("<init>"), "adoptDog should call Dog constructor");
        assertTrue(calleeNames.contains("addAnimal"), "adoptDog should call addAnimal");
    }

    // --- find implementations ---

    @Test
    void findImplementations_animal() throws Exception {
        var results = db.findImplementations("Animal");
        var classNames = results.stream().map(r -> r.get("class").toString()).toList();
        // Mammal implements Animal, Parrot implements Animal
        assertTrue(classNames.stream().anyMatch(c -> c.contains("Mammal")));
        assertTrue(classNames.stream().anyMatch(c -> c.contains("Parrot")));
    }

    @Test
    void findImplementations_mammal() throws Exception {
        var results = db.findImplementations("Mammal");
        var classNames = results.stream().map(r -> r.get("class").toString()).toList();
        // Dog and Cat extend Mammal
        assertTrue(classNames.stream().anyMatch(c -> c.contains("Dog")));
        assertTrue(classNames.stream().anyMatch(c -> c.contains("Cat")));
    }

    // --- class hierarchy ---

    @Test
    void classHierarchy_mammal() throws Exception {
        var results = db.getClassHierarchy("Mammal");
        assertFalse(results.isEmpty());
        var mammal = results.stream()
                .filter(r -> r.get("class").toString().endsWith("Mammal"))
                .findFirst().orElseThrow();
        assertEquals("java/lang/Object", mammal.get("super_class"));

        @SuppressWarnings("unchecked")
        var interfaces = (List<String>) mammal.get("interfaces");
        assertTrue(interfaces.stream().anyMatch(i -> i.contains("Animal")));

        @SuppressWarnings("unchecked")
        var subclasses = (List<String>) mammal.get("subclasses");
        assertTrue(subclasses.stream().anyMatch(s -> s.contains("Dog")));
        assertTrue(subclasses.stream().anyMatch(s -> s.contains("Cat")));
    }

    // --- field references ---

    @Test
    void findFieldReferences_trained() throws Exception {
        var results = db.findFieldReferences("Dog", "trained");
        assertFalse(results.isEmpty());
        // Constructor writes, isTrained reads
        assertTrue(results.stream().anyMatch(r -> r.get("access_type").equals("WRITE")));
        assertTrue(results.stream().anyMatch(r -> r.get("access_type").equals("READ")));
    }

    @Test
    void findFieldReferences_catCount() throws Exception {
        var results = db.findFieldReferences("Cat", "catCount");
        assertFalse(results.isEmpty());
        // Constructor writes (catCount++), getCatCount reads
        assertTrue(results.stream().anyMatch(r ->
                r.get("method").equals("getCatCount") && r.get("access_type").equals("READ")));
    }

    // --- annotations ---

    @Test
    void findAnnotations_label() throws Exception {
        // @Label on: Dog class, Dog.trained field, Shelter.rollCall method
        var results = db.findAnnotationUsages("Label");
        assertEquals(4, results.size(), "Expected 4 @Label usages, got " + results.size());
    }

    @Test
    void findAnnotations_noMatch() throws Exception {
        var results = db.findAnnotationUsages("NonExistentAnnotation");
        assertTrue(results.isEmpty());
    }

    // --- find annotated methods ---

    @Test
    void findAnnotatedMethods_label() throws Exception {
        var results = db.findAnnotatedMethods("Label");
        // Shelter.rollCall and Shelter.adoptDog have @Label
        assertEquals(2, results.size(), "Expected 2 @Label annotated methods, got " + results.size());
        var methodNames = results.stream().map(r -> r.get("method").toString()).toList();
        assertTrue(methodNames.contains("rollCall"));
        assertTrue(methodNames.contains("adoptDog"));
        // All should have class info
        assertTrue(results.stream().allMatch(r -> r.get("class").toString().contains("Shelter")));
    }

    @Test
    void findAnnotatedMethods_noMatch() throws Exception {
        var results = db.findAnnotatedMethods("NonExistent");
        assertTrue(results.isEmpty());
    }

    @Test
    void findAnnotatedMethods_doesNotReturnClassAnnotations() throws Exception {
        // @Label("pet") is on Dog class, not a method — should not appear
        var results = db.findAnnotatedMethods("Label");
        assertTrue(results.stream().noneMatch(r ->
                r.get("method") == null || r.get("class").toString().contains("Dog")));
    }

    // --- find subclasses (transitive) ---

    @Test
    void findSubclasses_animal_transitive() throws Exception {
        // Animal -> Mammal, Parrot (direct), then Dog, Cat (via Mammal)
        var results = db.findSubclassesTransitive("Animal");
        var names = results.stream().map(r -> r.get("class").toString()).toList();
        assertTrue(names.stream().anyMatch(n -> n.contains("Mammal")));
        assertTrue(names.stream().anyMatch(n -> n.contains("Parrot")));
        assertTrue(names.stream().anyMatch(n -> n.contains("Dog")), "Should find Dog transitively through Mammal");
        assertTrue(names.stream().anyMatch(n -> n.contains("Cat")), "Should find Cat transitively through Mammal");
    }

    @Test
    void findSubclasses_mammal() throws Exception {
        var results = db.findSubclassesTransitive("Mammal");
        var names = results.stream().map(r -> r.get("class").toString()).toList();
        assertTrue(names.stream().anyMatch(n -> n.contains("Dog")));
        assertTrue(names.stream().anyMatch(n -> n.contains("Cat")));
        // Mammal itself should NOT be in results
        assertTrue(names.stream().noneMatch(n -> n.endsWith("Mammal")));
    }

    @Test
    void findSubclasses_leaf_class() throws Exception {
        // Dog has no subclasses
        var results = db.findSubclassesTransitive("Dog");
        assertTrue(results.isEmpty());
    }

    @Test
    void findSubclasses_hasDepth() throws Exception {
        var results = db.findSubclassesTransitive("Animal");
        // Mammal and Parrot are depth 1, Dog and Cat are depth 2
        var mammal = results.stream().filter(r -> r.get("class").toString().contains("Mammal")).findFirst().orElseThrow();
        assertEquals(1, ((Number) mammal.get("depth")).intValue());
        var dog = results.stream().filter(r -> r.get("class").toString().contains("Dog")).findFirst().orElseThrow();
        assertEquals(2, ((Number) dog.get("depth")).intValue());
    }

    // --- find overrides ---

    @Test
    void findOverrides_speak() throws Exception {
        // Animal.speak() is overridden by Dog, Cat, Parrot (Mammal is abstract, doesn't override speak)
        var results = db.findOverrides("Animal", "speak");
        var names = results.stream().map(r -> r.get("class").toString()).toList();
        assertTrue(names.stream().anyMatch(n -> n.contains("Dog")));
        assertTrue(names.stream().anyMatch(n -> n.contains("Cat")));
        assertTrue(names.stream().anyMatch(n -> n.contains("Parrot")));
    }

    @Test
    void findOverrides_legs() throws Exception {
        // Animal.legs() is overridden by Mammal and Parrot
        var results = db.findOverrides("Animal", "legs");
        var names = results.stream().map(r -> r.get("class").toString()).toList();
        assertTrue(names.stream().anyMatch(n -> n.contains("Mammal")));
        assertTrue(names.stream().anyMatch(n -> n.contains("Parrot")));
    }

    @Test
    void findOverrides_noOverrides() throws Exception {
        // Dog.doTrick has no overrides (Dog is a leaf class)
        var results = db.findOverrides("Dog", "doTrick");
        assertTrue(results.isEmpty());
    }

    @Test
    void findOverrides_nonExistentMethod() throws Exception {
        var results = db.findOverrides("Animal", "nonExistentMethod");
        assertTrue(results.isEmpty());
    }

    // --- method detail ---

    @Test
    void methodDetail_doTrick() throws Exception {
        var detail = db.getMethodDetail("Dog", "doTrick");
        assertNotNull(detail);
        assertEquals("doTrick", detail.get("method"));
        assertTrue(detail.get("class").toString().contains("Dog"));

        // Callees should include isTrained, getName
        @SuppressWarnings("unchecked")
        var callees = (List<Map<String, Object>>) detail.get("callees");
        var calleeNames = callees.stream().map(r -> r.get("callee_method").toString()).toList();
        assertTrue(calleeNames.contains("isTrained"));
        assertTrue(calleeNames.contains("getName"));

        // Field accesses - doTrick doesn't directly access fields, it calls isTrained()
        @SuppressWarnings("unchecked")
        var fieldAccesses = (List<Map<String, Object>>) detail.get("field_accesses");
        assertNotNull(fieldAccesses);
    }

    @Test
    void methodDetail_rollCall_hasAnnotations() throws Exception {
        var detail = db.getMethodDetail("Shelter", "rollCall");
        assertNotNull(detail);
        @SuppressWarnings("unchecked")
        var annotations = (List<String>) detail.get("annotations");
        assertTrue(annotations.stream().anyMatch(a -> a.contains("Label")));
    }

    @Test
    void methodDetail_isTrained_hasFieldAccess() throws Exception {
        var detail = db.getMethodDetail("Dog", "isTrained");
        assertNotNull(detail);
        @SuppressWarnings("unchecked")
        var fieldAccesses = (List<Map<String, Object>>) detail.get("field_accesses");
        assertTrue(fieldAccesses.stream().anyMatch(fa ->
                fa.get("field_name").equals("trained") && fa.get("access_type").equals("READ")));
    }

    @Test
    void methodDetail_notFound() throws Exception {
        assertNull(db.getMethodDetail("Dog", "nonExistentMethod"));
    }

    // --- find class usages ---

    @Test
    void findClassUsages_animal() throws Exception {
        // Animal is used in Shelter (List<Animal>, addAnimal parameter, rollCall)
        var results = db.findClassUsages("Animal");
        assertFalse(results.isEmpty(), "Animal should be referenced by other classes");
        assertTrue(results.stream().anyMatch(r ->
                r.get("class").toString().contains("Shelter")));
    }

    @Test
    void findClassUsages_dog() throws Exception {
        // Dog is referenced in Shelter.adoptDog (return type, constructor call)
        var results = db.findClassUsages("Dog");
        assertTrue(results.stream().anyMatch(r ->
                r.get("class").toString().contains("Shelter")));
    }

    @Test
    void findClassUsages_excludesSelfReferences() throws Exception {
        var results = db.findClassUsages("Dog");
        // Should not include Dog referencing itself
        assertTrue(results.stream().noneMatch(r ->
                r.get("class").toString().contains("Dog")));
    }

    @Test
    void findClassUsages_noMatch() throws Exception {
        var results = db.findClassUsages("NonExistentXYZ");
        assertTrue(results.isEmpty());
    }

    // --- dependency graph ---

    @Test
    void dependencyGraph_dog() throws Exception {
        var results = db.getDependencyGraph("Dog");
        var deps = results.stream().map(r -> r.get("dependency").toString()).toList();
        var types = results.stream().map(r -> r.get("type").toString()).toList();
        // Dog extends Mammal
        assertTrue(deps.stream().anyMatch(d -> d.contains("Mammal")));
        assertTrue(types.contains("extends"));
    }

    @Test
    void dependencyGraph_shelter() throws Exception {
        var results = db.getDependencyGraph("Shelter");
        var deps = results.stream().map(r -> r.get("dependency").toString()).toList();
        // Shelter calls Dog, Cat, Animal, uses ArrayList
        assertTrue(deps.stream().anyMatch(d -> d.contains("Dog")));
        assertTrue(deps.stream().anyMatch(d -> d.contains("Cat")));
        assertTrue(deps.stream().anyMatch(d -> d.contains("Animal")));
    }

    @Test
    void dependencyGraph_excludesSelf() throws Exception {
        var results = db.getDependencyGraph("Dog");
        // Should not list Dog as its own dependency
        assertTrue(results.stream().noneMatch(r ->
                r.get("dependency").toString().contains("Dog")));
    }

    @Test
    void dependencyGraph_mammal_hasImplements() throws Exception {
        var results = db.getDependencyGraph("Mammal");
        assertTrue(results.stream().anyMatch(r ->
                r.get("type").equals("implements") &&
                r.get("dependency").toString().contains("Animal")));
    }

    // --- statistics ---

    @Test
    void statistics() throws Exception {
        var stats = db.getStatistics();
        assertEquals(1L, ((Number) stats.get("jars")).longValue());
        assertEquals(8L, ((Number) stats.get("classes")).longValue());
        assertTrue(((Number) stats.get("methods")).longValue() > 0);
        assertTrue(((Number) stats.get("fields")).longValue() > 0);
        assertTrue(((Number) stats.get("method_calls")).longValue() > 0);
        assertTrue(((Number) stats.get("field_refs")).longValue() > 0);
        assertTrue(((Number) stats.get("annotations")).longValue() > 0);
        assertTrue(((Number) stats.get("string_constants")).longValue() > 0);
    }

    @Test
    void statistics_afterRemoveJar() throws Exception {
        db.removeJar(testJar.toAbsolutePath().toString());
        var stats = db.getStatistics();
        assertEquals(0L, ((Number) stats.get("jars")).longValue());
        assertEquals(0L, ((Number) stats.get("classes")).longValue());
        assertEquals(0L, ((Number) stats.get("methods")).longValue());
    }

    // --- grep strings ---

    @Test
    void grepStrings_findsLiterals() throws Exception {
        // Dog.speak() returns "Woof", Cat.speak() returns "Meow"
        var results = db.grepStrings("Woof");
        assertFalse(results.isEmpty(), "Should find 'Woof' string constant");
        assertTrue(results.stream().anyMatch(r ->
                r.get("class").toString().contains("Dog")));
    }

    @Test
    void grepStrings_findsMultipleMatches() throws Exception {
        // Cat.speak() returns "Meow"
        var results = db.grepStrings("Meow");
        assertFalse(results.isEmpty(), "Should find 'Meow' string constant");
        assertTrue(results.stream().anyMatch(r ->
                r.get("class").toString().contains("Cat")));
    }

    @Test
    void grepStrings_noMatch() throws Exception {
        var results = db.grepStrings("ZZZNONEXISTENT999");
        assertTrue(results.isEmpty());
    }

    // --- package browsing ---

    @Test
    void listPackages() throws Exception {
        var results = db.listPackages();
        assertFalse(results.isEmpty());
        assertTrue(results.stream().anyMatch(r ->
                r.get("package").toString().contains("com/jarmcp/testfixture")));
    }

    @Test
    void findClassesInPackage() throws Exception {
        var results = db.findClassesInPackage("com/jarmcp/testfixture");
        assertEquals(8, results.size(), "All 8 fixture classes in the package");
        assertTrue(results.stream().anyMatch(r -> r.get("name").toString().contains("Dog")));
        assertTrue(results.stream().anyMatch(r -> r.get("name").toString().contains("Trick")));
    }

    // --- find instantiations ---

    @Test
    void findInstantiations_dog() throws Exception {
        var results = db.findInstantiations("Dog");
        assertFalse(results.isEmpty());
        // Shelter.adoptDog calls new Dog(...)
        assertTrue(results.stream().anyMatch(r ->
                r.get("caller_class").toString().contains("Shelter") &&
                r.get("caller_method").equals("adoptDog")));
    }

    @Test
    void findInstantiations_cat() throws Exception {
        var results = db.findInstantiations("Cat");
        assertTrue(results.stream().anyMatch(r ->
                r.get("caller_class").toString().contains("Shelter") &&
                r.get("caller_method").equals("adoptCat")));
    }

    @Test
    void findInstantiations_noMatch() throws Exception {
        assertTrue(db.findInstantiations("NonExistent").isEmpty());
    }

    // --- find method by signature ---

    @Test
    void findMethodBySignature_returningString() throws Exception {
        // Methods returning String have )Ljava/lang/String; in descriptor
        var results = db.findMethodBySignature("Ljava/lang/String;");
        assertFalse(results.isEmpty());
        // speak() returns String
        assertTrue(results.stream().anyMatch(r -> r.get("method").equals("speak")));
    }

    @Test
    void findMethodBySignature_takingBoolean() throws Exception {
        // Dog(String, boolean) — descriptor contains Z for boolean
        var results = db.findMethodBySignature("Ljava/lang/String;Z");
        assertFalse(results.isEmpty());
    }

    // --- lambda / method references ---

    @Test
    void findLambdas_shelter() throws Exception {
        var results = db.findLambdas("Shelter");
        assertFalse(results.isEmpty(), "Shelter should have lambdas/method refs");
        // getAllSounds uses a lambda, getAllSoundsRef uses Animal::speak method ref
        var kinds = results.stream().map(r -> r.get("kind").toString()).toList();
        assertTrue(kinds.contains("LAMBDA") || kinds.contains("METHOD_REF"),
                "Should find lambda or method reference");
    }

    @Test
    void findLambdas_methodRef() throws Exception {
        var results = db.findLambdas("Shelter");
        // getAllSoundsRef uses Animal::speak
        assertTrue(results.stream().anyMatch(r ->
                r.get("kind").equals("METHOD_REF") &&
                r.get("target_name").equals("speak")),
                "Should find Animal::speak method reference");
    }

    @Test
    void findMethodRefTargets_speak() throws Exception {
        var results = db.findMethodRefTargets("Animal", "speak");
        assertFalse(results.isEmpty(), "Animal::speak should be referenced by Shelter");
        assertTrue(results.stream().anyMatch(r ->
                r.get("caller_class").toString().contains("Shelter")));
    }

    // --- type casts ---

    @Test
    void findTypeCasts_dog() throws Exception {
        var results = db.findTypeCasts("Dog");
        assertFalse(results.isEmpty(), "Shelter.getFirstDog casts Animal to Dog");
        // Should find both instanceof and cast
        assertTrue(results.stream().anyMatch(r -> r.get("cast_type").equals("INSTANCEOF")));
        assertTrue(results.stream().anyMatch(r -> r.get("cast_type").equals("CAST")));
        assertTrue(results.stream().anyMatch(r ->
                r.get("method").equals("getFirstDog")));
    }

    @Test
    void findTypeCasts_noMatch() throws Exception {
        assertTrue(db.findTypeCasts("NonExistent").isEmpty());
    }

    // --- exception handling ---

    @Test
    void findExceptionHandlers_illegalState() throws Exception {
        var results = db.findExceptionHandlers("IllegalStateException");
        assertFalse(results.isEmpty(), "Shelter.tryAddAnimal catches IllegalStateException");
        assertTrue(results.stream().anyMatch(r ->
                r.get("method").equals("tryAddAnimal")));
    }

    @Test
    void findExceptionHandlers_noMatch() throws Exception {
        assertTrue(db.findExceptionHandlers("NoSuchException123").isEmpty());
    }

    // --- enum constants ---

    @Test
    void findEnumConstants_trick() throws Exception {
        var results = db.findEnumConstants("Trick");
        assertFalse(results.isEmpty(), "Trick enum should have constants");
        var names = results.stream().map(r -> r.get("constant").toString()).toList();
        assertTrue(names.contains("SIT"));
        assertTrue(names.contains("SHAKE"));
        assertTrue(names.contains("ROLLOVER"));
    }

    @Test
    void findEnumConstants_noMatch() throws Exception {
        assertTrue(db.findEnumConstants("NonExistentEnum").isEmpty());
    }

    // --- unused methods ---

    @Test
    void findUnusedMethods_dog() throws Exception {
        var results = db.findUnusedMethods("Dog");
        // doTrick is only called internally — but it IS called by Dog itself
        // So doTrick should NOT be unused. But legs() is inherited and may not be called.
        assertNotNull(results);
    }

    // --- remove jar ---

    @Test
    void removeJar() throws Exception {
        db.removeJar(testJar.toAbsolutePath().toString());
        var jars = db.listIndexedJars();
        assertTrue(jars.isEmpty());
        // Queries should return empty
        assertTrue(db.findClass("Dog").isEmpty());
    }
}
