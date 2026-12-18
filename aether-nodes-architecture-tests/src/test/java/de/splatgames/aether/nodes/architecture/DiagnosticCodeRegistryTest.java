/*
 * Copyright (c) 2026 Splatgames.de Software and Contributors
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package de.splatgames.aether.nodes.architecture;

import de.splatgames.aether.nodes.architecture.support.CodeAllocation;
import de.splatgames.aether.nodes.architecture.support.CodeAllocations;
import de.splatgames.aether.nodes.architecture.support.CodeEnums;
import de.splatgames.aether.nodes.architecture.support.CompiledClass;
import de.splatgames.aether.nodes.architecture.support.CompiledClasses;
import de.splatgames.aether.nodes.architecture.support.Findings;
import de.splatgames.aether.nodes.architecture.support.Repository;
import de.splatgames.aether.nodes.architecture.support.SyntheticRepository;
import de.splatgames.aether.nodes.diagnostic.code.CodeRange;
import de.splatgames.aether.nodes.diagnostic.code.CodeSpace;
import de.splatgames.aether.nodes.diagnostic.code.DiagnosticCode;
import de.splatgames.aether.nodes.diagnostic.code.ExplanationSource;
import de.splatgames.aether.nodes.testkit.SnapshotMismatchError;
import de.splatgames.aether.nodes.testkit.diagnostic.CodeSpaceVerifier;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.CodeSource;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Discovers and validates every diagnostic-code enum compiled by a published module.
 *
 * <p>The registry is derived from class files rather than compile-time enum references. Each discovered enum must be
 * loadable from its owning reactor output, registered in the allocation table, valid against its permanent lock file
 * and free of duplicate framework ids. Explanation and lock resources must remain in their owning module locations.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class DiagnosticCodeRegistryTest {

    /**
     * Relative explanation path and captured framework id for a valid resource file.
     */
    private static final Pattern FRAMEWORK_EXPLANATION = Pattern.compile("AN/(AN\\d{4})\\.md");

    /**
     * Memoized live discovery, initialized only when a live test requests it.
     */
    @Nullable
    private LiveCodes live;

    @Test
    @DisplayName("finds and loads at least one code enum and every discovered one")
    void discoversAndLoadsEveryCodeEnum() {
        final LiveCodes codes = this.live();
        assertThat(codes.problems()).as("code enum discovery and loading problems").isEmpty();
        assertThat(codes.loaded()).isNotEmpty().hasSameSizeAs(codes.discovered());
    }

    @Test
    @DisplayName("every code enum has an allocation for the module that declares it")
    void everyCodeEnumHasAnAllocation() {
        final LiveCodes codes = this.live();
        assertThat(registrationViolations(codes.repository(), codes.discovered()))
                .as("code enum allocations")
                .isEmpty();
    }

    @Test
    @DisplayName("every code of a published module belongs to the framework code space")
    void everyCodeUsesTheFrameworkSpace() {
        assertThat(frameworkSpaceViolations(this.live().loaded()))
                .as("code spaces of published code enums")
                .isEmpty();
    }

    @TestFactory
    @DisplayName("every code enum passes the code verifier against its lock file")
    @NotNull
    Stream<DynamicTest> codeEnumsMatchTheirLockFiles() {
        final LiveCodes codes = this.live();
        return codes.loaded().stream().map((final LoadedEnum loaded) -> DynamicTest.dynamicTest(
                loaded.compiled().binaryName(),
                () -> verifyAgainstLockFile(codes.repository(), loaded)));
    }

    @Test
    @DisplayName("no code id or lint name is declared by two code enums")
    void codeIdsAndLintNamesAreUniqueAcrossEnums() {
        final List<DiagnosticCode> frameworkCodes = this.live().loaded().stream()
                .flatMap((final LoadedEnum loaded) -> loaded.codes().stream())
                .filter((final DiagnosticCode code) -> code.space() == CodeSpace.FRAMEWORK)
                .toList();

        assertThat(CodeSpaceVerifier.verify(CodeSpace.FRAMEWORK, frameworkCodes, List.of()))
                .as("framework codes of all code enums together")
                .isEmpty();
    }

    @Test
    @DisplayName("every explanation lies in the main resources of the module that declares its code")
    void explanationsBelongToTheirDeclaringModules() {
        final LiveCodes codes = this.live();
        assertThat(explanationViolations(codes.repository(), codeFacts(codes.loaded())))
                .as("diagnostic explanation placement")
                .isEmpty();
    }

    @Test
    @DisplayName("every lock file belongs to a discovered code enum")
    void everyLockFileHasAnOwner() {
        final LiveCodes codes = this.live();
        final List<LockOwner> owners = codes.loaded().stream()
                .map((final LoadedEnum loaded) -> new LockOwner(
                        loaded.compiled().module(), simpleName(loaded.compiled().binaryName())))
                .toList();

        assertThat(lockFileViolations(codes.repository(), owners))
                .as("diagnostic code lock-file ownership")
                .isEmpty();
    }

    /**
     * Returns the lazily computed live repository scan for the test instance.
     *
     * @return memoized immutable live-code facts
     */
    @NotNull
    private LiveCodes live() {
        if (this.live == null) {
            this.live = scanLiveCodes();
        }
        return this.live;
    }

    /**
     * Discovers class-file declarations and loads each from the current test class path.
     *
     * @return immutable facts and sorted loading problems for the current repository
     */
    @NotNull
    private static LiveCodes scanLiveCodes() {
        final Repository repository = Repository.current();
        final Findings findings = Findings.create();
        final List<CompiledClass> discovered = new ArrayList<>();
        for (final String module : CompiledClasses.scannedModules(repository)) {
            if (Files.isDirectory(CompiledClasses.outputDirectory(repository, module))) {
                discovered.addAll(CodeEnums.discover(CompiledClasses.list(repository, module), findings));
            }
        }
        final List<LoadedEnum> loaded = new ArrayList<>();
        for (final CompiledClass compiled : discovered) {
            final LoadedEnum value = load(repository, compiled, findings);
            if (value != null) {
                loaded.add(value);
            }
        }
        return new LiveCodes(repository, List.copyOf(discovered), List.copyOf(loaded), findings.list());
    }

    /**
     * Returns every live framework code discovered from the compiled published modules.
     *
     * @return immutable framework codes in module and enum declaration order
     * @throws AssertionError if discovery or loading reports a problem
     */
    @NotNull
    static @Unmodifiable List<DiagnosticCode> liveFrameworkCodes() {
        final LiveCodes codes = scanLiveCodes();
        if (!codes.problems().isEmpty()) {
            throw new AssertionError("cannot inspect framework explanations: " + codes.problems());
        }
        return codes.loaded().stream()
                .flatMap((final LoadedEnum loaded) -> loaded.codes().stream())
                .filter((final DiagnosticCode code) -> code.space() == CodeSpace.FRAMEWORK)
                .toList();
    }

    /**
     * Loads one discovered enum without initialization, verifies its source location and obtains its constants.
     *
     * @param repository repository containing the compiled declaration
     * @param compiled discovered class-file description
     * @param findings destination for load and initialization failures
     * @return loaded enum facts, or {@code null} after recording a failure
     */
    @Nullable
    private static LoadedEnum load(@NotNull final Repository repository, @NotNull final CompiledClass compiled,
                                   @NotNull final Findings findings) {
        final Class<?> type;
        try {
            type = Class.forName(
                    compiled.binaryName(), false, DiagnosticCodeRegistryTest.class.getClassLoader());
        } catch (final ClassNotFoundException | LinkageError exception) {
            findings.add(compiled.relativePath(), 0,
                    compiled.binaryName() + " is compiled in " + compiled.module()
                            + " but cannot be loaded from the test class path (" + describe(exception)
                            + "); declare " + compiled.module()
                            + " as a test-scope dependency of aether-nodes-architecture-tests");
            return null;
        }
        if (!hasExpectedCodeSource(repository, compiled, type, findings)) {
            return null;
        }
        if (!type.isEnum() || !DiagnosticCode.class.isAssignableFrom(type)) {
            findings.add(compiled.relativePath(), 0,
                    compiled.binaryName() + " is not a diagnostic code enum on the test class path");
            return null;
        }
        final Object[] constants;
        try {
            constants = type.getEnumConstants();
        } catch (final LinkageError exception) {
            final Throwable cause = exception.getCause() == null ? exception : exception.getCause();
            findings.add(compiled.relativePath(), 0,
                    compiled.binaryName() + " failed to initialize: " + describe(cause));
            return null;
        }
        final List<DiagnosticCode> codes = new ArrayList<>();
        for (final Object constant : Objects.requireNonNull(constants)) {
            codes.add((DiagnosticCode) constant);
        }
        return new LoadedEnum(compiled, type, List.copyOf(codes));
    }

    /**
     * Verifies that a loaded class came from the matching module target directory.
     *
     * @param repository repository containing the module
     * @param compiled discovered class-file description
     * @param type class loaded from the test class path
     * @param findings destination for source-location failures
     * @return {@code true} when the code source lies below the expected target directory
     */
    private static boolean hasExpectedCodeSource(@NotNull final Repository repository,
                                                 @NotNull final CompiledClass compiled,
                                                 @NotNull final Class<?> type,
                                                 @NotNull final Findings findings) {
        final CodeSource source = type.getProtectionDomain().getCodeSource();
        final String location = source == null ? "<no code source>" : source.getLocation().toString();
        if (source != null) {
            try {
                final Path loaded = Path.of(source.getLocation().toURI()).toRealPath();
                final Path expected = repository.moduleDirectory(compiled.module()).resolve("target").toRealPath();
                if (loaded.startsWith(expected)) {
                    return true;
                }
            } catch (final IOException | URISyntaxException exception) {
                // The finding below includes the original location; no secondary parser detail changes the remedy.
            }
        }
        findings.add(compiled.relativePath(), 0,
                compiled.binaryName() + " was loaded from " + location + ", not from " + compiled.module()
                        + "/target; build the whole reactor");
        return false;
    }

    /**
     * Renders an exception class and message for a single-line architecture finding.
     *
     * @param throwable failure to describe
     * @return simple class name followed by its possibly null message
     */
    @NotNull
    private static String describe(@NotNull final Throwable throwable) {
        return throwable.getClass().getSimpleName() + ": " + throwable.getMessage();
    }

    /**
     * Finds missing, misallocated, stale and uncompiled code-enum registrations.
     *
     * @param repository repository to inspect
     * @param discovered compiled declarations found by class-file discovery
     * @return sorted immutable registration findings
     * @throws NullPointerException if an argument or discovered entry is {@code null}
     */
    @NotNull
    static List<String> registrationViolations(@NotNull final Repository repository,
                                               @NotNull final List<CompiledClass> discovered) {
        Objects.requireNonNull(repository, "repository");
        final List<CompiledClass> copied = List.copyOf(Objects.requireNonNull(discovered, "discovered"));
        final Findings findings = Findings.create();
        final Set<String> discoveredNames = new LinkedHashSet<>();
        for (final CompiledClass compiled : copied) {
            discoveredNames.add(compiled.binaryName());
            final CodeAllocation allocation = CodeAllocations.find(compiled.binaryName());
            if (allocation == null) {
                findings.add(compiled.relativePath(), 0,
                        "code enum " + compiled.binaryName()
                                + " has no code allocation; add its sub-range to CodeAllocations");
            } else if (!allocation.module().equals(compiled.module())) {
                findings.add(compiled.relativePath(), 0,
                        "code enum " + compiled.binaryName() + " is declared in " + compiled.module()
                                + " but allocated to " + allocation.module());
            }
            final Path source = sourceFile(repository, compiled.module(), compiled.binaryName());
            if (!Files.isRegularFile(source)) {
                findings.add(compiled.relativePath(), 0,
                        "no source file declares " + compiled.binaryName()
                                + "; the class is stale, rebuild with mvn clean");
            }
        }
        final Set<String> existingModules = Set.copyOf(repository.existingModules());
        for (final CodeAllocation allocation : CodeAllocations.all()) {
            if (!existingModules.contains(allocation.module())) {
                continue;
            }
            final Path source = sourceFile(repository, allocation.module(), allocation.binaryName());
            if (Files.isRegularFile(source) && !discoveredNames.contains(allocation.binaryName())) {
                findings.add(repository.relative(source), 0,
                        allocation.binaryName() + " is allocated and its source exists, but " + allocation.module()
                                + "/target/classes holds no enum implementing DiagnosticCode by that name");
            }
        }
        return findings.list();
    }

    /**
     * Resolves the top-level source file expected to produce a binary name.
     *
     * @param repository repository containing the module
     * @param module declaring module artifact id
     * @param binaryName top-level or nested binary name
     * @return expected main-source path of the outermost type
     */
    @NotNull
    private static Path sourceFile(@NotNull final Repository repository, @NotNull final String module,
                                   @NotNull final String binaryName) {
        final int nested = binaryName.indexOf('$');
        final String outer = nested < 0 ? binaryName : binaryName.substring(0, nested);
        return repository.moduleDirectory(module).resolve("src/main/java/" + outer.replace('.', '/') + ".java");
    }

    /**
     * Finds constants whose declared code space is not the framework singleton.
     *
     * @param loaded loaded enum facts
     * @return sorted immutable code-space findings
     */
    @NotNull
    private static List<String> frameworkSpaceViolations(@NotNull final List<LoadedEnum> loaded) {
        final Findings findings = Findings.create();
        for (final LoadedEnum declaration : loaded) {
            for (final DiagnosticCode code : declaration.codes()) {
                if (code.space() != CodeSpace.FRAMEWORK) {
                    findings.add(declaration.compiled().relativePath(), 0,
                            declaration.type().getSimpleName() + "." + enumName(code) + " declares " + code.id()
                                    + " in code space " + code.space().key()
                                    + "; published modules declare framework codes only");
                }
            }
        }
        return findings.list();
    }

    /**
     * Returns the source-level enum constant name of a loaded diagnostic code.
     *
     * @param code enum-backed diagnostic code
     * @return exact enum constant name
     * @throws ClassCastException if a discovered enum returned a non-enum constant
     */
    @NotNull
    private static String enumName(@NotNull final DiagnosticCode code) {
        return ((Enum<?>) code).name();
    }

    /**
     * Runs the code verifier for one loaded enum and prepends declaration context to assertion failures.
     *
     * @param repository repository containing the lock file
     * @param loaded loaded enum declaration
     * @throws AssertionError if verifier or lock-file validation fails
     * @throws SnapshotMismatchError if the current expectation mode reports a snapshot mismatch
     */
    private static void verifyAgainstLockFile(@NotNull final Repository repository,
                                              @NotNull final LoadedEnum loaded) {
        final CompiledClass compiled = loaded.compiled();
        final String simpleName = simpleName(compiled.binaryName());
        final Path file = lockFile(repository, compiled.module(), simpleName);
        final CodeAllocation allocation = CodeAllocations.find(compiled.binaryName());
        final CodeRange[] ranges = allocation == null
                ? new CodeRange[0]
                : allocation.ranges().toArray(new CodeRange[0]);
        final String header = "code enum " + compiled.binaryName() + " in " + compiled.module() + ", lock file "
                + repository.relative(file) + ": ";
        try {
            assertValidRaw(loaded.type(), file, ranges);
        } catch (final SnapshotMismatchError mismatch) {
            throw new SnapshotMismatchError(
                    header + summaryOf(mismatch), mismatch.expected(), mismatch.actual(), mismatch.location());
        } catch (final AssertionError failure) {
            throw new AssertionError(header + failure.getMessage(), failure);
        }
    }

    /**
     * Bridges a class discovered at run time to the verifier's intersection-bounded generic API.
     *
     * @param rawType class already verified as a diagnostic-code enum
     * @param lockFile absolute lock-file path
     * @param ranges allocated numeric ranges
     * @throws AssertionError if declaration or lock-file validation fails
     */
    @SuppressWarnings({"rawtypes", "unchecked"})
    private static void assertValidRaw(@NotNull final Class rawType, @NotNull final Path lockFile,
                                       @NotNull final CodeRange... ranges) {
        CodeSpaceVerifier.assertValid(rawType, lockFile, ranges);
    }

    /**
     * Returns only the first summary line of a snapshot mismatch message.
     *
     * @param mismatch snapshot mismatch to summarize
     * @return complete message when single-line, otherwise text before the first line feed
     */
    @NotNull
    private static String summaryOf(@NotNull final SnapshotMismatchError mismatch) {
        final String message = mismatch.getMessage();
        final int lineFeed = message.indexOf('\n');
        return lineFeed < 0 ? message : message.substring(0, lineFeed);
    }

    /**
     * Resolves the conventional lock-file path for one enum.
     *
     * <p>Core lock files live in the architecture-test module because core tests cannot depend on the testkit. Other
     * modules own their lock files directly. {@link CodeSpaceVerifier} documents the same path convention.
     *
     * @param repository repository containing the module
     * @param module declaring module artifact id
     * @param simpleName enum binary tail, including a nested marker when present
     * @return absolute conventional lock-file path
     * @throws NullPointerException if any argument is {@code null}
     */
    @NotNull
    static Path lockFile(@NotNull final Repository repository, @NotNull final String module,
                         @NotNull final String simpleName) {
        Objects.requireNonNull(repository, "repository");
        Objects.requireNonNull(module, "module");
        Objects.requireNonNull(simpleName, "simpleName");
        final String owner = "aether-nodes-core".equals(module)
                ? "aether-nodes-architecture-tests"
                : module;
        return repository.moduleDirectory(owner)
                .resolve("src/test/resources/aether-codes/AN/" + simpleName + ".codes");
    }

    /**
     * Builds explanation-placement facts from every loaded framework code.
     *
     * @param loaded loaded enum declarations
     * @return immutable facts in discovery and enum-constant order
     */
    @NotNull
    private static List<CodeFact> codeFacts(@NotNull final List<LoadedEnum> loaded) {
        final List<CodeFact> facts = new ArrayList<>();
        for (final LoadedEnum declaration : loaded) {
            for (final DiagnosticCode code : declaration.codes()) {
                if (code.space() != CodeSpace.FRAMEWORK) {
                    continue;
                }
                boolean explained;
                try {
                    explained = CodeSpace.FRAMEWORK.explanation(code) != null;
                } catch (final RuntimeException exception) {
                    explained = false;
                }
                facts.add(new CodeFact(
                        declaration.compiled().module(),
                        declaration.type().getSimpleName() + "." + enumName(code),
                        code.id(),
                        ExplanationSource.resourcePath(code),
                        explained));
            }
        }
        return List.copyOf(facts);
    }

    /**
     * Finds missing, foreign, orphaned and misplaced explanation resources.
     *
     * @param repository repository to inspect
     * @param facts framework-code declaration and class-path explanation facts
     * @return sorted immutable explanation findings
     * @throws NullPointerException if an argument or fact is {@code null}
     */
    @NotNull
    static List<String> explanationViolations(@NotNull final Repository repository,
                                              @NotNull final List<CodeFact> facts) {
        Objects.requireNonNull(repository, "repository");
        final List<CodeFact> copiedFacts = List.copyOf(Objects.requireNonNull(facts, "facts"));
        final Findings findings = Findings.create();
        final Map<String, CodeFact> byId = new LinkedHashMap<>();
        for (final CodeFact fact : copiedFacts) {
            byId.putIfAbsent(fact.id(), fact);
            final Path expected = repository.moduleDirectory(fact.module())
                    .resolve("src/main/resources")
                    .resolve(fact.resourcePath());
            if (fact.explained() && !Files.isRegularFile(expected)) {
                findings.add(repository.relative(expected), 0,
                        "missing; the explanation of " + fact.id() + " (" + fact.declaration()
                                + ") is found on the class path but ships from another location");
            }
        }
        for (final String module : CompiledClasses.scannedModules(repository)) {
            final Path root = repository.moduleDirectory(module)
                    .resolve("src/main/resources/META-INF/aether-nodes/explain");
            inspectExplanationFiles(repository, root, module, false, byId, findings);
        }
        final Path architectureRoot = repository.moduleDirectory("aether-nodes-architecture-tests")
                .resolve("src/test/resources/META-INF/aether-nodes/explain");
        inspectExplanationFiles(
                repository, architectureRoot, "aether-nodes-architecture-tests", true, byId, findings);
        return findings.list();
    }

    /**
     * Checks all explanation files below one module-specific root.
     *
     * @param repository repository used for deterministic walking and rendering
     * @param root directory directly above code-space directories
     * @param module module containing the files
     * @param architectureTestResources whether the files are in architecture-test resources
     * @param byId first declaration fact for each framework id
     * @param findings destination for placement findings
     */
    private static void inspectExplanationFiles(@NotNull final Repository repository, @NotNull final Path root,
                                                @NotNull final String module,
                                                final boolean architectureTestResources,
                                                @NotNull final Map<String, CodeFact> byId,
                                                @NotNull final Findings findings) {
        for (final Path file : repository.walk(root, (final Path candidate) -> true)) {
            if (architectureTestResources) {
                findings.add(repository.relative(file), 0,
                        "explanations ship in the main resources of the declaring module");
                continue;
            }
            final String resource = slashRelative(root, file);
            final Matcher matcher = FRAMEWORK_EXPLANATION.matcher(resource);
            if (!matcher.matches()) {
                findings.add(repository.relative(file), 0,
                        "published modules ship explanations of framework codes only");
                continue;
            }
            final String id = matcher.group(1);
            final CodeFact fact = byId.get(id);
            if (fact == null) {
                findings.add(repository.relative(file), 0, "no code enum declares " + id);
            } else if (!fact.module().equals(module)) {
                findings.add(repository.relative(file), 0,
                        "declared by " + fact.declaration() + " in " + fact.module()
                                + "; explanations ship in the module that declares the code");
            }
        }
    }

    /**
     * Renders one path below another with forward slashes on every platform.
     *
     * @param root relative-path root
     * @param file file below the root
     * @return slash-separated relative path
     */
    @NotNull
    private static String slashRelative(@NotNull final Path root, @NotNull final Path file) {
        final List<String> elements = new ArrayList<>();
        for (final Path element : root.relativize(file)) {
            elements.add(element.toString());
        }
        return String.join("/", elements);
    }

    /**
     * Finds lock files that do not correspond to a discovered enum at the conventional owner path.
     *
     * @param repository repository to inspect
     * @param owners loaded enum module and simple-name pairs
     * @return sorted immutable lock-file findings
     * @throws NullPointerException if an argument or owner is {@code null}
     */
    @NotNull
    static List<String> lockFileViolations(@NotNull final Repository repository,
                                           @NotNull final List<LockOwner> owners) {
        Objects.requireNonNull(repository, "repository");
        final List<LockOwner> copiedOwners = List.copyOf(Objects.requireNonNull(owners, "owners"));
        final Set<Path> expected = new LinkedHashSet<>();
        for (final LockOwner owner : copiedOwners) {
            expected.add(lockFile(repository, owner.module(), owner.simpleName()).toAbsolutePath().normalize());
        }
        final Findings findings = Findings.create();
        final List<String> modules = new ArrayList<>(CompiledClasses.scannedModules(repository));
        modules.add("aether-nodes-architecture-tests");
        for (final String module : modules) {
            final Path root = repository.moduleDirectory(module).resolve("src/test/resources/aether-codes");
            for (final Path file : repository.walk(root, (final Path candidate) -> true)) {
                if (expected.contains(file.toAbsolutePath().normalize())) {
                    continue;
                }
                if ("aether-nodes-core".equals(module)) {
                    findings.add(repository.relative(file), 0,
                            "lock files of core code enums live in "
                                    + "aether-nodes-architecture-tests/src/test/resources/aether-codes/AN");
                } else {
                    findings.add(repository.relative(file), 0,
                            "no discovered code enum owns this lock file; a lock file is named " + module
                                    + "/src/test/resources/aether-codes/AN/<EnumSimpleName>.codes and stays as long as "
                                    + "its enum");
                }
            }
        }
        return findings.list();
    }

    /**
     * Returns the binary tail after the final package separator.
     *
     * @param binaryName fully qualified binary name
     * @return simple binary name, retaining nested markers
     */
    @NotNull
    private static String simpleName(@NotNull final String binaryName) {
        return binaryName.substring(binaryName.lastIndexOf('.') + 1);
    }

    /**
     * Carries a discovered class, its loaded type and immutable enum constants.
     *
     * @param compiled discovered class-file description
     * @param type loaded enum class
     * @param codes immutable diagnostic-code constants in declaration order
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record LoadedEnum(@NotNull CompiledClass compiled, @NotNull Class<?> type,
                              @NotNull @Unmodifiable List<DiagnosticCode> codes) {
    }

    /**
     * Carries memoized facts and loading problems for one live repository scan.
     *
     * @param repository scanned repository
     * @param discovered immutable class-file discoveries
     * @param loaded immutable successfully loaded enum facts
     * @param problems immutable sorted discovery and loading findings
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record LiveCodes(@NotNull Repository repository,
                             @NotNull @Unmodifiable List<CompiledClass> discovered,
                             @NotNull @Unmodifiable List<LoadedEnum> loaded,
                             @NotNull @Unmodifiable List<String> problems) {
    }

    /**
     * Describes where one framework code and its optional explanation belong.
     *
     * @param module module that declares the code enum
     * @param declaration enum simple name and constant name
     * @param id stable framework code id
     * @param resourcePath conventional explanation resource path
     * @param explained whether class-path lookup found an explanation
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record CodeFact(@NotNull String module, @NotNull String declaration, @NotNull String id,
                    @NotNull String resourcePath, boolean explained) {
    }

    /**
     * Identifies the conventional lock-file owner of one discovered enum.
     *
     * @param module module that declares the enum
     * @param simpleName enum binary tail used as the lock-file name
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record LockOwner(@NotNull String module, @NotNull String simpleName) {
    }

    /**
     * Verifies registry helpers against isolated repository trees.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Nested
    class CheckerItself {

        /**
         * Test-owned directory for synthetic repositories.
         */
        @TempDir
        @NotNull
        Path directory;

        @Test
        @DisplayName("reports a discovered code enum without an allocation")
        void registrationReportsUnallocatedEnum() {
            final String binaryName = "de.splatgames.aether.nodes.emit.OtherCodes";
            final Repository repository = SyntheticRepository.in(this.directory)
                    .module("aether-nodes-emit")
                    .file("aether-nodes-emit/src/main/java/de/splatgames/aether/nodes/emit/OtherCodes.java", """
                            package de.splatgames.aether.nodes.emit;
                            enum OtherCodes { VALUE }
                            """)
                    .build();

            final CompiledClass declaration = compiled(repository, "aether-nodes-emit", binaryName);
            assertThat(registrationViolations(repository, List.of(declaration))).containsExactly(
                    "aether-nodes-emit/target/classes/de/splatgames/aether/nodes/emit/OtherCodes.class: code "
                            + "enum " + binaryName
                            + " has no code allocation; add its sub-range to CodeAllocations");
        }

        @Test
        @DisplayName("reports a code enum compiled by a module other than its allocation")
        void registrationReportsWrongModule() {
            final String binaryName = "de.splatgames.aether.nodes.emit.EmitCodes";
            final Repository repository = SyntheticRepository.in(this.directory)
                    .module("aether-nodes-ir")
                    .file("aether-nodes-ir/src/main/java/de/splatgames/aether/nodes/emit/EmitCodes.java", """
                            package de.splatgames.aether.nodes.emit;
                            enum EmitCodes { VALUE }
                            """)
                    .build();

            final CompiledClass declaration = compiled(repository, "aether-nodes-ir", binaryName);
            assertThat(registrationViolations(repository, List.of(declaration))).containsExactly(
                    "aether-nodes-ir/target/classes/de/splatgames/aether/nodes/emit/EmitCodes.class: code enum "
                            + binaryName
                            + " is declared in aether-nodes-ir but allocated to aether-nodes-emit");
        }

        @Test
        @DisplayName("reports a discovered class whose source file is absent")
        void registrationReportsStaleClass() {
            final String binaryName = "de.splatgames.aether.nodes.emit.EmitCodes";
            final Repository repository = SyntheticRepository.in(this.directory)
                    .module("aether-nodes-emit")
                    .build();

            final CompiledClass declaration = compiled(repository, "aether-nodes-emit", binaryName);
            assertThat(registrationViolations(repository, List.of(declaration))).containsExactly(
                    "aether-nodes-emit/target/classes/de/splatgames/aether/nodes/emit/EmitCodes.class: no "
                            + "source file declares " + binaryName
                            + "; the class is stale, rebuild with mvn clean");
        }

        @Test
        @DisplayName("reports an allocated source whose diagnostic-code enum was not compiled")
        void registrationReportsAllocatedButUncompiled() {
            final String source = "aether-nodes-emit/src/main/java/de/splatgames/aether/nodes/emit/EmitCodes.java";
            final Repository repository = SyntheticRepository.in(this.directory)
                    .module("aether-nodes-emit")
                    .file(source, """
                            package de.splatgames.aether.nodes.emit;
                            enum EmitCodes { VALUE }
                            """)
                    .build();

            assertThat(registrationViolations(repository, List.of())).containsExactly(
                    source + ": de.splatgames.aether.nodes.emit.EmitCodes is allocated and its source exists, "
                            + "but aether-nodes-emit/target/classes holds no enum implementing DiagnosticCode by "
                            + "that name");
        }

        @Test
        @DisplayName("ignores allocations whose modules are absent from the repository")
        void registrationIgnoresAllocationsOfAbsentModules() {
            final Repository repository = SyntheticRepository.in(this.directory)
                    .module("aether-nodes-core")
                    .build();

            assertThat(registrationViolations(repository, List.of())).isEmpty();
        }

        @Test
        @DisplayName("resolves core lock files in architecture tests and other lock files in their module")
        void lockFileOfCoreEnumLivesInArchitectureTests() {
            final Repository repository = SyntheticRepository.in(this.directory)
                    .module("aether-nodes-core")
                    .module("aether-nodes-emit")
                    .module("aether-nodes-architecture-tests")
                    .build();

            assertThat(lockFile(repository, "aether-nodes-core", "LexCodes")).isEqualTo(this.directory.resolve(
                    "aether-nodes-architecture-tests/src/test/resources/aether-codes/AN/LexCodes.codes"));
            assertThat(lockFile(repository, "aether-nodes-emit", "EmitCodes")).isEqualTo(this.directory.resolve(
                    "aether-nodes-emit/src/test/resources/aether-codes/AN/EmitCodes.codes"));
        }

        @Test
        @DisplayName("reports orphaned and misplaced lock files")
        void lockFilesReportOrphanAndMisplaced() {
            final Repository repository = SyntheticRepository.in(this.directory)
                    .module("aether-nodes-core")
                    .module("aether-nodes-emit")
                    .module("aether-nodes-architecture-tests")
                    .file("aether-nodes-core/src/test/resources/aether-codes/AN/LexCodes.codes", "")
                    .file("aether-nodes-emit/src/test/resources/aether-codes/AN/GoneCodes.codes", "")
                    .file("aether-nodes-architecture-tests/src/test/resources/aether-codes/AN/GoneCodes.codes", "")
                    .file("aether-nodes-architecture-tests/src/test/resources/aether-codes/AN/LexCodes.codes", "")
                    .build();

            assertThat(lockFileViolations(repository, List.of(new LockOwner("aether-nodes-core", "LexCodes"))))
                    .containsExactly(
                            "aether-nodes-architecture-tests/src/test/resources/aether-codes/AN/GoneCodes.codes: no "
                                    + "discovered code enum owns this lock file; a lock file is named "
                                    + "aether-nodes-architecture-tests/src/test/resources/aether-codes/AN/"
                                    + "<EnumSimpleName>.codes and stays as long as its enum",
                            "aether-nodes-core/src/test/resources/aether-codes/AN/LexCodes.codes: lock files of core "
                                    + "code enums live in "
                                    + "aether-nodes-architecture-tests/src/test/resources/aether-codes/AN",
                            "aether-nodes-emit/src/test/resources/aether-codes/AN/GoneCodes.codes: no discovered code "
                                    + "enum owns this lock file; a lock file is named "
                                    + "aether-nodes-emit/src/test/resources/aether-codes/AN/<EnumSimpleName>.codes and "
                                    + "stays as long as its enum");
        }

        @Test
        @DisplayName("reports misplaced, orphaned and foreign explanations")
        void explanationsReportMisplacedOrphanAndForeign() {
            final List<CodeFact> facts = List.of(
                    new CodeFact("aether-nodes-emit", "EmitCodes.MAPPINGS_OMITTED", "AN0702",
                            "META-INF/aether-nodes/explain/AN/AN0702.md", true),
                    new CodeFact("aether-nodes-core", "LexCodes.X", "AN0100",
                            "META-INF/aether-nodes/explain/AN/AN0100.md", false));
            final Repository repository = SyntheticRepository.in(this.directory.resolve("violations"))
                    .module("aether-nodes-core")
                    .module("aether-nodes-emit")
                    .module("aether-nodes-architecture-tests")
                    .file("aether-nodes-core/src/main/resources/META-INF/aether-nodes/explain/AN/AN0702.md", "x")
                    .file("aether-nodes-core/src/main/resources/META-INF/aether-nodes/explain/AN/AN0999.md", "x")
                    .file("aether-nodes-core/src/main/resources/META-INF/aether-nodes/explain/ZZ/ZZ0001.md", "x")
                    .file("aether-nodes-architecture-tests/src/test/resources/META-INF/aether-nodes/explain/AN/"
                                    + "AN0100.md", "x")
                    .build();

            assertThat(explanationViolations(repository, facts)).containsExactly(
                    "aether-nodes-architecture-tests/src/test/resources/META-INF/aether-nodes/explain/AN/AN0100.md: "
                            + "explanations ship in the main resources of the declaring module",
                    "aether-nodes-core/src/main/resources/META-INF/aether-nodes/explain/AN/AN0702.md: declared by "
                            + "EmitCodes.MAPPINGS_OMITTED in aether-nodes-emit; explanations ship in the module that "
                            + "declares the code",
                    "aether-nodes-core/src/main/resources/META-INF/aether-nodes/explain/AN/AN0999.md: no code enum "
                            + "declares AN0999",
                    "aether-nodes-core/src/main/resources/META-INF/aether-nodes/explain/ZZ/ZZ0001.md: published "
                            + "modules ship explanations of framework codes only",
                    "aether-nodes-emit/src/main/resources/META-INF/aether-nodes/explain/AN/AN0702.md: missing; the "
                            + "explanation of AN0702 (EmitCodes.MAPPINGS_OMITTED) is found on the class path but ships "
                            + "from another location");

            final Repository correct = SyntheticRepository.in(this.directory.resolve("correct"))
                    .module("aether-nodes-core")
                    .module("aether-nodes-emit")
                    .module("aether-nodes-architecture-tests")
                    .file("aether-nodes-emit/src/main/resources/META-INF/aether-nodes/explain/AN/AN0702.md", "x")
                    .build();
            assertThat(explanationViolations(correct, facts)).isEmpty();
        }

        /**
         * Creates one synthetic compiled-class description at its conventional output path.
         *
         * @param repository repository containing the module
         * @param module declaring module artifact id
         * @param binaryName class binary name
         * @return compiled-class description without writing a class file
         */
        @NotNull
        private static CompiledClass compiled(@NotNull final Repository repository, @NotNull final String module,
                                              @NotNull final String binaryName) {
            final Path path = CompiledClasses.outputDirectory(repository, module)
                    .resolve(binaryName.replace('.', '/') + ".class");
            return new CompiledClass(path, repository.relative(path), module, binaryName);
        }
    }
}
