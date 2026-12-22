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

import de.splatgames.aether.nodes.architecture.support.CompiledClasses;
import de.splatgames.aether.nodes.architecture.support.Findings;
import de.splatgames.aether.nodes.architecture.support.JavaSources;
import de.splatgames.aether.nodes.architecture.support.ModuleMap;
import de.splatgames.aether.nodes.architecture.support.ModuleMap.ModuleSpec;
import de.splatgames.aether.nodes.architecture.support.ParsedSource;
import de.splatgames.aether.nodes.architecture.support.Pom;
import de.splatgames.aether.nodes.architecture.support.Repository;
import de.splatgames.aether.nodes.architecture.support.SourceFile;
import de.splatgames.aether.nodes.architecture.support.SourceSet;
import de.splatgames.aether.nodes.architecture.support.SyntheticRepository;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.opentest4j.TestAbortedException;

import java.io.IOException;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Checks reactor declarations, package ownership, publication metadata and repository placement.
 *
 * <p>The root POM supplies the live module list, allowing every rule to discover modules added by another stage without
 * a source-level dependency on those modules.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ProjectStructureTest {

    /**
     * Common artifact prefix used to derive automatic module names.
     */
    private static final String ARTIFACT_PREFIX = "aether-nodes-";

    @Test
    @DisplayName("every module the root POM declares has a directory whose POM uses the same artifact id")
    void declaredModulesExist() {
        final Repository repository = Repository.current();
        assertThat(repository.declaredModules()).isNotEmpty().doesNotHaveDuplicates();
        for (final String module : repository.declaredModules()) {
            final Path pom = repository.moduleDirectory(module).resolve("pom.xml");
            assertThat(pom).as("POM of module %s", module).isRegularFile();
            assertThat(Pom.read(pom).artifactId()).as("artifactId of module %s", module).isEqualTo(module);
        }
    }

    @Test
    @DisplayName("no module-info.java exists anywhere in the repository")
    void noModuleDescriptors() {
        final Repository repository = Repository.current();
        final List<String> descriptors = repository.walk(repository.root(),
                        (final Path path) -> "module-info.java".equals(path.getFileName().toString()))
                .stream().map(repository::relative).toList();
        assertThat(descriptors).as("module descriptors").isEmpty();
    }

    @Test
    @DisplayName("every archive-producing module sets Automatic-Module-Name from its artifact id")
    void everyArchiveModuleDeclaresAnAutomaticModuleName() {
        assertThat(automaticModuleNameViolations(Repository.current()))
                .as("automatic module name declarations")
                .isEmpty();
    }

    @Test
    @DisplayName("every published module is listed in the BOM")
    void everyPublishedModuleIsInTheBom() {
        final Repository repository = Repository.current();
        final Set<String> aligned = bomArtifacts(repository);
        for (final String module : repository.existingModules()) {
            final ModuleSpec specification = ModuleMap.find(module);
            if (specification != null && specification.published() && specification.rootPackage() != null) {
                assertThat(aligned).as("BOM entries").contains(module);
            }
        }
    }

    @Test
    @DisplayName("the architecture tests declare a test-scope dependency on every published module with sources")
    void architectureTestsDependOnEveryScannedModule() {
        assertThat(missingArchitectureDependencies(Repository.current()))
                .as("architecture-test dependencies on scanned modules")
                .isEmpty();
    }

    @Test
    @DisplayName("every declared reactor module appears in the module ownership map")
    void declaredModulesAreInTheModuleMap() {
        assertThat(unknownDeclaredModules(Repository.current())).isEmpty();
    }

    @Test
    @DisplayName("every module directory with a POM is declared by the root POM")
    void everyModuleDirectoryIsDeclared() {
        assertThat(undeclaredModuleDirectories(Repository.current())).isEmpty();
    }

    @Test
    @DisplayName("the BOM lists only published modules with source packages")
    void bomListsOnlyPublishedModules() {
        assertThat(unpublishedBomEntries(Repository.current())).isEmpty();
    }

    @Test
    @DisplayName("every Java package belongs to the module containing its source")
    void packagesBelongToTheirModule() {
        assertThat(packageReport(Repository.current()).ownership()).isEmpty();
    }

    @Test
    @DisplayName("production package sets are disjoint across modules")
    void packageSetsAreDisjoint() {
        assertThat(packageReport(Repository.current()).duplicates()).isEmpty();
    }

    @Test
    @DisplayName("every production package containing Java declarations has package-info.java")
    void everyProductionPackageHasPackageInfo() {
        assertThat(missingPackageInfo(Repository.current())).isEmpty();
    }

    @Test
    @DisplayName("editor templates and documentation stay outside the Maven reactor")
    void editorsAndDocsStayOutsideTheReactor() {
        assertThat(editorAndDocsViolations(Repository.current())).isEmpty();
    }

    @Test
    @Tag("git")
    @DisplayName("no source, resource or build file is matched by .gitignore "
            + "(needs git; skipped without git or outside a git checkout)")
    void noCommittedFileIsGitIgnored() {
        assertThat(gitIgnoredCandidates(Repository.current())).isEmpty();
    }

    /**
     * Derives a manifest module name by replacing artifact-id hyphens with package separators.
     *
     * @param artifactId full module artifact id
     * @return expected automatic module name
     * @throws IllegalArgumentException if the common artifact prefix is absent
     */
    @NotNull
    private static String automaticModuleName(@NotNull final String artifactId) {
        if (!artifactId.startsWith(ARTIFACT_PREFIX)) {
            throw new IllegalArgumentException("artifact id does not start with " + ARTIFACT_PREFIX + ": "
                    + artifactId);
        }
        return ModuleMap.NODES_PACKAGE + "." + artifactId.substring(ARTIFACT_PREFIX.length())
                .replace('-', '.').toLowerCase(Locale.ROOT);
    }

    /**
     * Finds archive-producing modules that omit or misstate their automatic module name.
     *
     * @param repository repository to inspect
     * @return sorted module identifiers with an invalid automatic module name
     */
    @NotNull
    static List<String> automaticModuleNameViolations(@NotNull final Repository repository) {
        final List<String> result = new ArrayList<>();
        for (final String module : repository.existingModules()) {
            final Pom pom = Pom.read(repository.moduleDirectory(module).resolve("pom.xml"));
            if (pom.packaging() != null && !"jar".equals(pom.packaging())
                    && !"maven-plugin".equals(pom.packaging())) {
                continue;
            }
            if (!automaticModuleName(module).equals(pom.property("aether.automatic.module.name"))) {
                result.add(module);
            }
        }
        return List.copyOf(result);
    }

    /**
     * Returns Nodes artifacts listed in the BOM dependency-management section.
     *
     * @param repository repository to inspect
     * @return immutable artifact-id set
     */
    @NotNull
    private static Set<String> bomArtifacts(@NotNull final Repository repository) {
        final Path bomFile = repository.moduleDirectory("aether-nodes-bom").resolve("pom.xml");
        if (!Files.isRegularFile(bomFile)) {
            return Set.of();
        }
        final Set<String> result = new LinkedHashSet<>();
        for (final Pom.Dependency dependency : Pom.read(bomFile).dependencies()) {
            if (dependency.section() == Pom.Section.DEPENDENCY_MANAGEMENT
                    && "de.splatgames.aether.nodes".equals(dependency.groupId())) {
                result.add(dependency.artifactId());
            }
        }
        return Set.copyOf(result);
    }

    /**
     * Finds published modules not declared as direct test dependencies of the architecture-test module.
     *
     * <p>A missing architecture-test POM yields no finding so isolated structure fixtures can omit the module. Maven's
     * default dependency type is treated as {@code jar}; the parsed POM supplies that default.
     *
     * @param repository repository to inspect
     * @return sorted immutable dependency findings
     * @throws NullPointerException if {@code repository} is {@code null}
     */
    @NotNull
    static List<String> missingArchitectureDependencies(@NotNull final Repository repository) {
        Objects.requireNonNull(repository, "repository");
        final Path pomFile = repository.moduleDirectory("aether-nodes-architecture-tests").resolve("pom.xml");
        if (!Files.isRegularFile(pomFile)) {
            return List.of();
        }
        final Pom pom = Pom.read(pomFile);
        final Findings findings = Findings.create();
        for (final String module : CompiledClasses.scannedModules(repository)) {
            final List<Pom.Dependency> declarations = pom.dependencies().stream()
                    .filter((final Pom.Dependency dependency) -> dependency.section() == Pom.Section.DEPENDENCIES)
                    .filter((final Pom.Dependency dependency) -> "de.splatgames.aether.nodes".equals(
                            dependency.groupId()))
                    .filter((final Pom.Dependency dependency) -> module.equals(dependency.artifactId()))
                    .filter((final Pom.Dependency dependency) -> "jar".equals(dependency.type()))
                    .toList();
            if (declarations.isEmpty()) {
                findings.add("aether-nodes-architecture-tests/pom.xml", 0,
                        "declares no dependency on " + module
                                + "; add it in test scope so the module is built first and its classes are checked");
            } else if (declarations.stream().noneMatch(
                    (final Pom.Dependency dependency) -> "test".equals(dependency.scope()))) {
                findings.add("aether-nodes-architecture-tests/pom.xml", 0,
                        "declares " + module + " in " + declarations.getFirst().scope()
                                + " scope; it must be test scope");
            }
        }
        return findings.list();
    }

    /**
     * Finds root-POM modules absent from the ownership map.
     *
     * @param repository repository to inspect
     * @return sorted findings
     */
    @NotNull
    static List<String> unknownDeclaredModules(@NotNull final Repository repository) {
        final Findings findings = Findings.create();
        for (final String module : repository.declaredModules()) {
            if (ModuleMap.find(module) == null) {
                findings.add("pom.xml", 0, "module " + module + " is not in the module map");
            }
        }
        return findings.list();
    }

    /**
     * Finds root child module directories omitted from root-POM modules.
     *
     * @param repository repository to inspect
     * @return sorted findings
     * @throws UncheckedIOException if listing the repository root fails
     */
    @NotNull
    static List<String> undeclaredModuleDirectories(@NotNull final Repository repository) {
        final Findings findings = Findings.create();
        final Set<String> declared = Set.copyOf(repository.declaredModules());
        try (var entries = Files.list(repository.root())) {
            for (final Path entry : entries.sorted().toList()) {
                final Path namePath = entry.getFileName();
                final String name = namePath == null ? "" : namePath.toString();
                if (name.startsWith(ARTIFACT_PREFIX) && Files.isDirectory(entry)
                        && Files.isRegularFile(entry.resolve("pom.xml")) && !declared.contains(name)) {
                    findings.add(name, 0, "directory " + name + " has a pom.xml but is not a module of the root POM");
                }
            }
        } catch (final IOException exception) {
            throw new UncheckedIOException("cannot list " + repository.root(), exception);
        }
        return findings.list();
    }

    /**
     * Finds BOM entries that are unknown, unpublished or source-free.
     *
     * @param repository repository to inspect
     * @return sorted findings
     */
    @NotNull
    static List<String> unpublishedBomEntries(@NotNull final Repository repository) {
        final Findings findings = Findings.create();
        for (final String artifact : bomArtifacts(repository)) {
            final ModuleSpec module = ModuleMap.find(artifact);
            if (module == null || !module.published() || module.rootPackage() == null) {
                findings.add("aether-nodes-bom/pom.xml", 0,
                        "the BOM lists " + artifact + ", which is not a published module");
            }
        }
        return findings.list();
    }

    /**
     * Scans package ownership and production package duplication in one parser pass.
     *
     * @param repository repository to inspect
     * @return immutable package report
     */
    @NotNull
    static PackageReport packageReport(@NotNull final Repository repository) {
        final Findings ownership = Findings.create();
        final Findings duplicates = Findings.create();
        final Map<String, Set<String>> productionOwners = new LinkedHashMap<>();
        JavaSources.forEach(repository, (@NotNull final SourceFile file) -> true,
                (@NotNull final ParsedSource source) -> {
                    final String packageName = source.packageName();
                    if (packageName.isEmpty()) {
                        ownership.add(source.file().relativePath(), 0, "no package declaration");
                    } else {
                        final String owner = ModuleMap.ownerOf(packageName);
                        if (!source.file().module().equals(owner)) {
                            ownership.add(source.file().relativePath(), 0, "package " + packageName + " belongs to "
                                    + (owner == null ? "no module" : owner) + ", not " + source.file().module());
                        }
                        if (source.file().set() == SourceSet.MAIN) {
                            productionOwners.computeIfAbsent(packageName,
                                    (@NotNull final String unused) -> new LinkedHashSet<>())
                                    .add(source.file().module());
                        }
                    }
                });
        for (final Map.Entry<String, Set<String>> entry : productionOwners.entrySet()) {
            final List<String> owners = entry.getValue().stream().sorted().toList();
            for (int left = 0; left < owners.size(); left++) {
                for (int right = left + 1; right < owners.size(); right++) {
                    duplicates.add("pom.xml", 0, "package " + entry.getKey() + " is declared by "
                            + owners.get(left) + " and " + owners.get(right));
                }
            }
        }
        return new PackageReport(ownership.list(), duplicates.list());
    }

    /**
     * Finds production package directories lacking a package-info source.
     *
     * @param repository repository to inspect
     * @return sorted findings
     */
    @NotNull
    static List<String> missingPackageInfo(@NotNull final Repository repository) {
        final Findings findings = Findings.create();
        for (final String module : repository.existingModules()) {
            final Path sourceRoot = repository.moduleDirectory(module).resolve(SourceSet.MAIN.directory());
            final Map<Path, List<Path>> byDirectory = new LinkedHashMap<>();
            for (final Path file : repository.walk(sourceRoot,
                    (final Path candidate) -> candidate.getFileName().toString().endsWith(".java"))) {
                byDirectory.computeIfAbsent(Objects.requireNonNull(file.getParent()),
                        (@NotNull final Path unused) -> new ArrayList<>()).add(file);
            }
            for (final Map.Entry<Path, List<Path>> entry : byDirectory.entrySet()) {
                final boolean declarations = entry.getValue().stream()
                        .anyMatch((@NotNull final Path file) -> !"package-info.java".equals(
                                file.getFileName().toString()));
                if (declarations && !Files.isRegularFile(entry.getKey().resolve("package-info.java"))) {
                    findings.add(repository.relative(entry.getKey()), 0, "no package-info.java");
                }
            }
        }
        return findings.list();
    }

    /**
     * Finds reactor or Maven-build intrusions from editor and documentation trees.
     *
     * @param repository repository to inspect
     * @return sorted findings
     */
    @NotNull
    static List<String> editorAndDocsViolations(@NotNull final Repository repository) {
        final Findings findings = Findings.create();
        for (final String module : repository.declaredModules()) {
            if (module.startsWith("editors") || module.startsWith("docs")) {
                findings.add("pom.xml", 0, "the root POM lists " + module
                        + ", but editors/ and docs/ are outside the reactor");
            }
        }
        for (final String root : List.of("editors", "docs")) {
            for (final Path pom : repository.walk(repository.root().resolve(root),
                    (final Path file) -> "pom.xml".equals(file.getFileName().toString()))) {
                findings.add(repository.relative(pom), 0, "editors/ and docs/ have no Maven build");
            }
        }
        final Path intellij = repository.root().resolve("editors/intellij");
        if (Files.isDirectory(intellij) && !Files.isRegularFile(intellij.resolve("build.gradle.kts"))) {
            findings.add("editors/intellij", 0, "editors/intellij has no build.gradle.kts");
        }
        final Path vscode = repository.root().resolve("editors/vscode");
        if (Files.isDirectory(vscode) && !Files.isRegularFile(vscode.resolve("package.json"))) {
            findings.add("editors/vscode", 0, "editors/vscode has no package.json");
        }
        return findings.list();
    }

    /**
     * Runs git's ignore matcher over files intended for repository gates.
     *
     * <p>Git can close standard input before the candidate list is complete when the root is not a checkout. Its exit
     * status decides whether the check is skipped after that closure. Only patterns of a {@code .gitignore} count:
     * {@code .git/info/exclude} and the global ignore file belong to one machine and reach no other checkout.
     *
     * @param repository repository to inspect
     * @return sorted ignored candidate paths
     * @throws UncheckedIOException if temporary process files cannot be accessed or Git input cannot be written
     */
    @NotNull
    static List<String> gitIgnoredCandidates(@NotNull final Repository repository) {
        final Set<Path> candidates = new LinkedHashSet<>();
        candidates.add(repository.root().resolve("pom.xml"));
        for (final String module : repository.existingModules()) {
            candidates.add(repository.moduleDirectory(module).resolve("pom.xml"));
            candidates.addAll(repository.walk(repository.moduleDirectory(module).resolve("src"),
                    (final Path file) -> true));
        }
        for (final String directory : List.of("build-config", ".mvn", "editors")) {
            candidates.addAll(repository.walk(repository.root().resolve(directory), (final Path file) -> true));
        }
        final List<String> relative = candidates.stream().filter(Files::isRegularFile)
                .map(repository::relative).sorted().toList();
        if (relative.isEmpty()) {
            return List.of();
        }
        Path temporary = null;
        try {
            temporary = Files.createTempDirectory("aether-ignore-check-");
            final Path stdout = temporary.resolve("stdout");
            final Path stderr = temporary.resolve("stderr");
            final ProcessBuilder builder = new ProcessBuilder("git", "check-ignore", "-v", "-z",
                    "--stdin", "--no-index")
                    .directory(repository.root().toFile())
                    .redirectOutput(stdout.toFile())
                    .redirectError(stderr.toFile());
            final Process process;
            try {
                process = builder.start();
            } catch (final IOException exception) {
                Assumptions.assumeTrue(false, "git is not available");
                return List.of();
            }
            final List<IOException> inputFailures = new ArrayList<>(1);
            try (OutputStream input = process.getOutputStream()) {
                for (final String path : relative) {
                    input.write(path.getBytes(StandardCharsets.UTF_8));
                    input.write(0);
                }
            } catch (final IOException exception) {
                inputFailures.add(exception);
            }
            if (!process.waitFor(60, TimeUnit.SECONDS)) {
                process.destroyForcibly();
                throw new AssertionError("git check-ignore did not finish within 60 s");
            }
            final String error = Files.readString(stderr, StandardCharsets.UTF_8).strip();
            final int exit = process.exitValue();
            if (exit == 128) {
                Assumptions.assumeTrue(false, error);
                return List.of();
            }
            if (!inputFailures.isEmpty()) {
                throw new UncheckedIOException("cannot write git check-ignore input below " + repository.root(),
                        inputFailures.getFirst());
            }
            if (exit != 0 && exit != 1) {
                throw new AssertionError("git check-ignore failed with exit " + exit + ": " + error);
            }
            final String output = Files.readString(stdout, StandardCharsets.UTF_8);
            // Four fields per match: the file with the pattern, its line, the pattern, and the path.
            final String[] fields = output.split("\\x00", -1);
            final List<String> ignored = new ArrayList<>();
            for (int index = 0; index + 3 < fields.length; index += 4) {
                final boolean shared = fields[index].equals(".gitignore") || fields[index].endsWith("/.gitignore");
                if (shared && !fields[index + 2].startsWith("!")) {
                    ignored.add(fields[index + 3]);
                }
            }
            return ignored.stream().sorted().toList();
        } catch (final IOException exception) {
            throw new UncheckedIOException("cannot run git check-ignore below " + repository.root(), exception);
        } catch (final InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new AssertionError("interrupted while waiting for git check-ignore", exception);
        } finally {
            if (temporary != null) {
                deleteTemporary(temporary);
            }
        }
    }

    /**
     * Deletes the bounded temporary files used for git process redirection.
     *
     * @param directory temporary directory
     * @throws UncheckedIOException if a temporary path cannot be deleted
     */
    private static void deleteTemporary(@NotNull final Path directory) {
        try {
            final List<Path> paths;
            try (var walk = Files.walk(directory)) {
                paths = walk.sorted(Comparator.reverseOrder()).toList();
            }
            for (final Path path : paths) {
                Files.deleteIfExists(path);
            }
        } catch (final IOException exception) {
            throw new UncheckedIOException("cannot delete " + directory, exception);
        }
    }

    /**
     * Groups package ownership and duplicate-package findings.
     *
     * @param ownership package-to-module mismatches
     * @param duplicates production packages declared by multiple modules
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record PackageReport(@NotNull List<String> ownership, @NotNull List<String> duplicates) {
    }

    /**
     * Verifies structure helpers against isolated repository trees.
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
        @DisplayName("reports a missing architecture-test dependency on a published module")
        void reportsMissingArchitectureDependency() {
            final Repository repository = SyntheticRepository.in(this.directory)
                    .module("aether-nodes-core")
                    .module("aether-nodes-emit")
                    .module("aether-nodes-architecture-tests", """
                            <dependencies><dependency>
                            <groupId>de.splatgames.aether.nodes</groupId>
                            <artifactId>aether-nodes-core</artifactId>
                            <scope>test</scope>
                            </dependency></dependencies>
                            """)
                    .build();

            assertThat(missingArchitectureDependencies(repository)).containsExactly(
                    "aether-nodes-architecture-tests/pom.xml: declares no dependency on aether-nodes-emit; add it in "
                            + "test scope so the module is built first and its classes are checked");
        }

        @Test
        @DisplayName("reports an architecture-test dependency declared in the wrong scope")
        void reportsWrongScopeArchitectureDependency() {
            final Repository repository = SyntheticRepository.in(this.directory)
                    .module("aether-nodes-core")
                    .module("aether-nodes-emit")
                    .module("aether-nodes-architecture-tests", """
                            <dependencies>
                            <dependency>
                            <groupId>de.splatgames.aether.nodes</groupId>
                            <artifactId>aether-nodes-core</artifactId>
                            <scope>test</scope>
                            </dependency>
                            <dependency>
                            <groupId>de.splatgames.aether.nodes</groupId>
                            <artifactId>aether-nodes-emit</artifactId>
                            <scope>compile</scope>
                            </dependency>
                            </dependencies>
                            """)
                    .build();

            assertThat(missingArchitectureDependencies(repository)).containsExactly(
                    "aether-nodes-architecture-tests/pom.xml: declares aether-nodes-emit in compile scope; it must be "
                            + "test scope");
        }

        @Test
        @DisplayName("accepts direct test dependencies on every scanned module")
        void acceptsArchitectureDependencies() {
            final Repository repository = SyntheticRepository.in(this.directory)
                    .module("aether-nodes-core")
                    .module("aether-nodes-emit")
                    .module("aether-nodes-architecture-tests", """
                            <dependencies>
                            <dependency>
                            <groupId>de.splatgames.aether.nodes</groupId>
                            <artifactId>aether-nodes-core</artifactId>
                            <scope>test</scope>
                            </dependency>
                            <dependency>
                            <groupId>de.splatgames.aether.nodes</groupId>
                            <artifactId>aether-nodes-emit</artifactId>
                            <scope>test</scope>
                            </dependency>
                            </dependencies>
                            """)
                    .build();

            assertThat(missingArchitectureDependencies(repository)).isEmpty();
        }

        @Test
        @DisplayName("requires an automatic module name from Maven plugin packages")
        void requiresAutomaticModuleNameForMavenPluginPackages() {
            final Repository repository = SyntheticRepository.in(this.directory)
                    .module("aether-nodes-maven-plugin")
                    .file("aether-nodes-maven-plugin/pom.xml", """
                            <project><artifactId>aether-nodes-maven-plugin</artifactId>
                            <packaging>maven-plugin</packaging></project>
                            """)
                    .build();

            assertThat(automaticModuleNameViolations(repository)).containsExactly("aether-nodes-maven-plugin");
        }

        @Test
        @DisplayName("reports a declared module absent from the module map")
        void reportsUnknownDeclaredModule() {
            final Repository repository = SyntheticRepository.in(this.directory)
                    .module("aether-nodes-unknown")
                    .build();

            assertThat(unknownDeclaredModules(repository)).containsExactly(
                    "pom.xml: module aether-nodes-unknown is not in the module map");
        }

        @Test
        @DisplayName("reports an undeclared module directory")
        void reportsUndeclaredModuleDirectory() throws IOException {
            final Repository repository = SyntheticRepository.in(this.directory)
                    .module("aether-nodes-core")
                    .build();
            Files.createDirectories(this.directory.resolve("aether-nodes-json"));
            Files.writeString(this.directory.resolve("aether-nodes-json/pom.xml"), "<project/>",
                    StandardCharsets.UTF_8);

            assertThat(undeclaredModuleDirectories(repository)).containsExactly(
                    "aether-nodes-json: directory aether-nodes-json has a pom.xml but is not a module of the root POM");
        }

        @Test
        @DisplayName("reports an unpublished module listed by the BOM")
        void reportsUnpublishedBomEntry() {
            final Repository repository = SyntheticRepository.in(this.directory)
                    .module("aether-nodes-bom")
                    .file("aether-nodes-bom/pom.xml", """
                            <project><artifactId>aether-nodes-bom</artifactId><packaging>pom</packaging>
                            <dependencyManagement><dependencies><dependency>
                            <groupId>de.splatgames.aether.nodes</groupId>
                            <artifactId>aether-nodes-examples</artifactId>
                            </dependency></dependencies></dependencyManagement></project>
                            """)
                    .build();

            assertThat(unpublishedBomEntries(repository)).containsExactly(
                    "aether-nodes-bom/pom.xml: the BOM lists aether-nodes-examples, which is not a published module");
        }

        @Test
        @DisplayName("reports a package owned by another module")
        void reportsPackageOwnershipMismatch() {
            final Repository repository = SyntheticRepository.in(this.directory)
                    .module("aether-nodes-testkit")
                    .file("aether-nodes-testkit/src/test/java/de/splatgames/aether/nodes/testkit/junit/A.java", """
                            package de.splatgames.aether.nodes.testkit.junit;
                            final class A { }
                            """)
                    .build();

            assertThat(packageReport(repository).ownership()).containsExactly(
                    "aether-nodes-testkit/src/test/java/de/splatgames/aether/nodes/testkit/junit/A.java: package "
                            + "de.splatgames.aether.nodes.testkit.junit belongs to aether-nodes-testkit-junit, not "
                            + "aether-nodes-testkit");
        }

        @Test
        @DisplayName("reports a production package declared by two modules")
        void reportsDuplicateProductionPackage() {
            final Repository repository = SyntheticRepository.in(this.directory)
                    .module("aether-nodes-core")
                    .module("aether-nodes-json")
                    .file("aether-nodes-core/src/main/java/example/shared/A.java", """
                            package example.shared;
                            final class A { }
                            """)
                    .file("aether-nodes-json/src/main/java/example/shared/B.java", """
                            package example.shared;
                            final class B { }
                            """)
                    .build();

            assertThat(packageReport(repository).duplicates()).containsExactly(
                    "pom.xml: package example.shared is declared by aether-nodes-core and aether-nodes-json");
        }

        @Test
        @DisplayName("allows test classes from multiple modules in the same package")
        void allowsDuplicateTestPackages() {
            final Repository repository = SyntheticRepository.in(this.directory)
                    .module("aether-nodes-core")
                    .module("aether-nodes-json")
                    .file("aether-nodes-core/src/test/java/example/shared/A.java", """
                            package example.shared;
                            final class A { }
                            """)
                    .file("aether-nodes-json/src/test/java/example/shared/B.java", """
                            package example.shared;
                            final class B { }
                            """)
                    .build();

            assertThat(packageReport(repository).duplicates()).isEmpty();
        }

        @Test
        @DisplayName("reports a production package lacking package-info.java")
        void reportsMissingPackageInfo() {
            final Repository repository = SyntheticRepository.in(this.directory)
                    .module("aether-nodes-core")
                    .file("aether-nodes-core/src/main/java/de/splatgames/aether/nodes/A.java", """
                            package de.splatgames.aether.nodes;
                            final class A { }
                            """)
                    .build();

            assertThat(missingPackageInfo(repository)).containsExactly(
                    "aether-nodes-core/src/main/java/de/splatgames/aether/nodes: no package-info.java");
        }

        @Test
        @DisplayName("reports editor and documentation Maven intrusions")
        void reportsEditorMavenBuild() {
            final Repository repository = SyntheticRepository.in(this.directory)
                    .module("aether-nodes-core")
                    .file("editors/intellij/pom.xml", "<project/>")
                    .build();

            assertThat(editorAndDocsViolations(repository)).containsExactly(
                    "editors/intellij: editors/intellij has no build.gradle.kts",
                    "editors/intellij/pom.xml: editors/ and docs/ have no Maven build");
        }

        @Test
        @DisplayName("reports editor and documentation entries declared as reactor modules")
        void reportsEditorReactorEntries() {
            final Repository repository = SyntheticRepository.in(this.directory)
                    .file("pom.xml", """
                            <project><modelVersion>4.0.0</modelVersion>
                            <artifactId>aether-nodes-parent</artifactId><packaging>pom</packaging>
                            <modules><module>editors/intellij</module><module>docs</module></modules>
                            </project>
                            """)
                    .file("editors/intellij/build.gradle.kts", "plugins { }\n")
                    .build();

            assertThat(editorAndDocsViolations(repository)).containsExactly(
                    "pom.xml: the root POM lists docs, but editors/ and docs/ are outside the reactor",
                    "pom.xml: the root POM lists editors/intellij, but editors/ and docs/ are outside the reactor");
        }

        @Test
        @DisplayName("reports a VS Code template without its package manifest")
        void reportsMissingVscodeManifest() throws IOException {
            final Repository repository = SyntheticRepository.in(this.directory)
                    .module("aether-nodes-core")
                    .build();
            Files.createDirectories(this.directory.resolve("editors/vscode"));

            assertThat(editorAndDocsViolations(repository)).containsExactly(
                    "editors/vscode: editors/vscode has no package.json");
        }

        @Test
        @Tag("git")
        @DisplayName("skips an exported repository without a git checkout")
        void skipsOutsideGitCheckout() {
            final SyntheticRepository.Builder builder = IntStream.range(0, 1_000).boxed().reduce(
                    SyntheticRepository.in(this.directory).module("aether-nodes-examples"),
                    (final SyntheticRepository.Builder current, final Integer index) -> current.file(
                            "aether-nodes-examples/src/main/java/p/" + "x".repeat(150) + index + ".java",
                            "class A { }\n"),
                    (final SyntheticRepository.Builder first, final SyntheticRepository.Builder second) -> first);
            final Repository repository = builder.build();

            assertThatThrownBy(() -> gitIgnoredCandidates(repository)).isInstanceOf(TestAbortedException.class);
        }

        @Test
        @Tag("git")
        @DisplayName("reports an ignored source path when git is available")
        void reportsIgnoredSourcePath() throws IOException, InterruptedException {
            final Repository repository = SyntheticRepository.in(this.directory)
                    .module("aether-nodes-examples")
                    .file(".gitignore", "logs/\n")
                    .file("aether-nodes-examples/src/main/java/p/logs/A.java", "class A {}\n")
                    .file("aether-nodes-examples/src/main/java/p/build/B.java", "class B {}\n")
                    .build();
            final Process process;
            try {
                process = new ProcessBuilder("git", "init").directory(this.directory.toFile()).start();
            } catch (final IOException exception) {
                Assumptions.assumeTrue(false, "git is not available");
                return;
            }
            assertThat(process.waitFor(60, TimeUnit.SECONDS)).isTrue();
            assertThat(process.exitValue()).isZero();

            assertThat(gitIgnoredCandidates(repository)).containsExactly(
                    "aether-nodes-examples/src/main/java/p/logs/A.java");
        }

        @Test
        @Tag("git")
        @DisplayName("passes over the exclusions of one machine and over paths that .gitignore takes back")
        void passesOverLocalExclusions() throws IOException, InterruptedException {
            final Repository repository = SyntheticRepository.in(this.directory)
                    .module("aether-nodes-examples")
                    .file(".gitignore", "*.java\n!A.java\n!B.java\n")
                    .file("aether-nodes-examples/src/main/java/p/logs/A.java", "class A {}\n")
                    .file("aether-nodes-examples/src/main/java/p/build/B.java", "class B {}\n")
                    .build();
            final Process process;
            try {
                process = new ProcessBuilder("git", "init").directory(this.directory.toFile()).start();
            } catch (final IOException exception) {
                Assumptions.assumeTrue(false, "git is not available");
                return;
            }
            assertThat(process.waitFor(60, TimeUnit.SECONDS)).isTrue();
            assertThat(process.exitValue()).isZero();

            final Path exclude = this.directory.resolve(".git/info/exclude");
            Files.createDirectories(exclude.getParent());
            Files.writeString(exclude, "logs/\n", StandardCharsets.UTF_8);

            assertThat(gitIgnoredCandidates(repository)).isEmpty();
        }
    }
}
