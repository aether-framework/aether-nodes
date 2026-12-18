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

import de.splatgames.aether.nodes.architecture.support.Findings;
import de.splatgames.aether.nodes.architecture.support.JavaNames;
import de.splatgames.aether.nodes.architecture.support.JavaSources;
import de.splatgames.aether.nodes.architecture.support.ParsedSource;
import de.splatgames.aether.nodes.architecture.support.Pom;
import de.splatgames.aether.nodes.architecture.support.References;
import de.splatgames.aether.nodes.architecture.support.References.Reference;
import de.splatgames.aether.nodes.architecture.support.Repository;
import de.splatgames.aether.nodes.architecture.support.SourceFile;
import de.splatgames.aether.nodes.architecture.support.SourceSet;
import de.splatgames.aether.nodes.architecture.support.SyntheticRepository;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Enforces the bans on dependencies, annotation processors and imported packages.
 *
 * <p>The check is a denylist: a dependency that is not banned needs no entry here.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class BannedDependencyTest {

    /**
     * Banned dependency and annotation-processor coordinates.
     */
    private static final List<DeniedCoordinate> DENIED_COORDINATES = List.of(
            DeniedCoordinate.group("org.ow2.asm", "ASM"),
            DeniedCoordinate.exactGroup("org.javassist", "Javassist"),
            DeniedCoordinate.exactGroup("javassist", "Javassist"),
            DeniedCoordinate.group("net.bytebuddy", "Byte Buddy"),
            DeniedCoordinate.exactGroup("cglib", "cglib"),
            DeniedCoordinate.artifact("com.dylibso.chicory", "compiler", "Chicory compiler"),
            DeniedCoordinate.group("net.jqwik", "jqwik"),
            DeniedCoordinate.group("org.eclipse.lsp4j", "LSP4J"),
            DeniedCoordinate.group("org.graalvm", "GraalVM"),
            DeniedCoordinate.group("com.oracle.truffle", "Truffle"),
            DeniedCoordinate.group("com.google.code.gson", "Gson"),
            DeniedCoordinate.group("com.fasterxml.jackson", "Jackson"),
            DeniedCoordinate.group("com.google.guava", "Guava"),
            DeniedCoordinate.group("org.projectlombok", "Lombok"),
            DeniedCoordinate.group("org.mockito", "Mockito"),
            DeniedCoordinate.group("org.easymock", "EasyMock"),
            DeniedCoordinate.group("org.slf4j", "SLF4J"),
            DeniedCoordinate.group("ch.qos.logback", "Logback"),
            DeniedCoordinate.group("org.apache.logging.log4j", "Log4j"),
            DeniedCoordinate.exactGroup("commons-logging", "Commons Logging"),
            DeniedCoordinate.group("org.jboss.logging", "JBoss Logging"),
            DeniedCoordinate.group("info.picocli", "picocli"),
            DeniedCoordinate.artifact("com.beust", "jcommander", "JCommander"));

    /**
     * Imported package bans and their diagnostic labels.
     */
    private static final List<DeniedPackage> DENIED_PACKAGES = List.of(
            new DeniedPackage("org.objectweb.asm", "ASM"),
            new DeniedPackage("javassist", "Javassist"),
            new DeniedPackage("net.bytebuddy", "Byte Buddy"),
            new DeniedPackage("net.sf.cglib", "cglib"),
            new DeniedPackage("net.jqwik", "jqwik"),
            new DeniedPackage("org.eclipse.lsp4j", "LSP4J"),
            new DeniedPackage("com.oracle.truffle", "Truffle"),
            new DeniedPackage("org.graalvm", "GraalVM"),
            new DeniedPackage("com.google.gson", "Gson"),
            new DeniedPackage("com.fasterxml.jackson", "Jackson"),
            new DeniedPackage("com.google.common", "Guava"),
            new DeniedPackage("com.google.thirdparty", "Guava"),
            new DeniedPackage("lombok", "Lombok"),
            new DeniedPackage("org.mockito", "Mockito"),
            new DeniedPackage("org.easymock", "EasyMock"),
            new DeniedPackage("org.slf4j", "SLF4J"),
            new DeniedPackage("ch.qos.logback", "Logback"),
            new DeniedPackage("org.apache.logging.log4j", "Log4j"),
            new DeniedPackage("org.apache.commons.logging", "Commons Logging"),
            new DeniedPackage("org.jboss.logging", "JBoss Logging"),
            new DeniedPackage("java.util.logging", "java.util.logging"),
            new DeniedPackage("picocli", "picocli"),
            new DeniedPackage("com.beust.jcommander", "JCommander"));

    /**
     * Java or Kotlin import declaration used by editor-source checks.
     */
    private static final Pattern EDITOR_IMPORT = Pattern.compile("^\\s*import\\s+(?:static\\s+)?([\\w.]+)");

    /**
     * Report for the real repository, initialized before test methods run.
     */
    @NotNull
    private Report report = Report.empty();

    /**
     * Scans the real repository once for all component assertions.
     */
    @BeforeAll
    void scanRepository() {
        this.report = scan(Repository.current());
    }

    @Test
    @DisplayName("no declared dependency is a banned coordinate")
    void noDependencyIsBanned() {
        assertThat(this.report.declaredDependencies()).as("banned dependencies").isEmpty();
    }

    @Test
    @DisplayName("no annotation processor path is a banned coordinate")
    void noAnnotationProcessorIsBanned() {
        assertThat(this.report.annotationProcessors()).as("banned annotation processors").isEmpty();
    }

    @Test
    @DisplayName("Java sources do not import denied or module-scoped libraries")
    void importsAreApproved() {
        assertThat(this.report.imports()).as("banned imports").isEmpty();
    }

    @Test
    @DisplayName("editor builds and sources do not use denied libraries")
    void editorDependenciesAreApproved() {
        assertThat(this.report.editorBuilds()).as("editor dependency violations").isEmpty();
    }

    /**
     * Scans all dependency surfaces of a repository.
     *
     * @param repository repository to inspect
     * @return immutable component report
     * @throws NullPointerException if {@code repository} is {@code null}
     */
    @NotNull
    static Report scan(@NotNull final Repository repository) {
        Objects.requireNonNull(repository, "repository");
        final Findings declaredDependencies = Findings.create();
        final Findings annotationProcessors = Findings.create();
        final Findings imports = Findings.create();
        final Findings editorBuilds = Findings.create();
        checkPoms(repository, declaredDependencies, annotationProcessors);
        JavaSources.forEach(
                repository,
                (@NotNull final SourceFile file) -> true,
                (@NotNull final ParsedSource source) -> checkImports(source, imports));
        checkEditors(repository, editorBuilds);
        return new Report(
                declaredDependencies.list(),
                annotationProcessors.list(),
                imports.list(),
                editorBuilds.list());
    }

    /**
     * Checks dependencies and processor paths in the root and every existing module POM.
     *
     * @param repository repository to inspect
     * @param dependencies dependency findings
     * @param processors processor findings
     */
    private static void checkPoms(@NotNull final Repository repository,
                                  @NotNull final Findings dependencies,
                                  @NotNull final Findings processors) {
        checkPom(repository.rootPom(), "pom.xml", dependencies, processors);
        for (final String module : repository.existingModules()) {
            final String location = module + "/pom.xml";
            checkPom(Pom.read(repository.moduleDirectory(module).resolve("pom.xml")), location,
                    dependencies, processors);
        }
    }

    /**
     * Checks one parsed POM against the coordinate bans.
     *
     * @param pom parsed POM
     * @param location repository-relative POM path
     * @param dependencies dependency findings
     * @param processors processor findings
     */
    private static void checkPom(@NotNull final Pom pom, @NotNull final String location,
                                 @NotNull final Findings dependencies, @NotNull final Findings processors) {
        for (final Pom.Dependency dependency : pom.dependencies()) {
            final String coordinate = dependency.groupId() + ":" + dependency.artifactId();
            if (dependency.groupId().contains("${") || dependency.artifactId().contains("${")) {
                dependencies.add(location, 0, "dependency coordinates " + coordinate + " must be literal");
                continue;
            }
            if ("system".equals(dependency.scope())) {
                dependencies.add(location, 0, coordinate + " uses system scope");
                continue;
            }
            final String denied = deniedCoordinateLabel(dependency.groupId(), dependency.artifactId());
            if (denied != null) {
                dependencies.add(location, 0, coordinate + " is banned (" + denied + ")");
            }
        }
        for (final Pom.Coordinate processor : pom.annotationProcessorPaths()) {
            final String denied = deniedCoordinateLabel(processor.groupId(), processor.artifactId());
            if (denied != null) {
                processors.add(location, 0, "annotation processor " + processor.groupId() + ":"
                        + processor.artifactId() + " is banned (" + denied + ")");
            }
        }
    }

    /**
     * Finds an explicit denylist label for one coordinate.
     *
     * @param groupId dependency group id
     * @param artifactId dependency artifact id
     * @return denylist label, or {@code null} when the coordinate is not explicitly denied
     */
    @Nullable
    private static String deniedCoordinateLabel(@NotNull final String groupId,
                                                 @NotNull final String artifactId) {
        for (final DeniedCoordinate denial : DENIED_COORDINATES) {
            if (denial.matches(groupId, artifactId)) {
                return denial.label();
            }
        }
        return null;
    }

    /**
     * Checks imported and fully qualified package references in one Java source.
     *
     * @param source parsed source
     * @param findings destination findings
     */
    private static void checkImports(@NotNull final ParsedSource source, @NotNull final Findings findings) {
        for (final Reference reference : References.collect(source)) {
            final String message = importViolation(
                    reference.packageName(), source.file().module(), source.file().set());
            if (message != null) {
                findings.add(source, reference.tree(), message);
            }
        }
    }

    /**
     * Returns the violation for a package in a module/source-set context.
     *
     * @param packageName imported package
     * @param module source module
     * @param sourceSet source set
     * @return violation text, or {@code null} when allowed
     */
    @Nullable
    private static String importViolation(@NotNull final String packageName, @NotNull final String module,
                                          @NotNull final SourceSet sourceSet) {
        for (final DeniedPackage denial : DENIED_PACKAGES) {
            if (JavaNames.isWithin(packageName, denial.prefix())) {
                return packageName + " belongs to the banned library " + denial.label();
            }
        }
        if (JavaNames.isWithin(packageName, "com.dylibso.chicory.compiler")
                || JavaNames.isWithin(packageName, "com.dylibso.chicory.experimental")) {
            return packageName + " belongs to the banned library Chicory compiler";
        }
        if (JavaNames.isWithin(packageName, "com.dylibso.chicory")) {
            final boolean packageAllowed = JavaNames.isWithin(packageName, "com.dylibso.chicory.wasm")
                    || JavaNames.isWithin(packageName, "com.dylibso.chicory.runtime")
                    || JavaNames.isWithin(packageName, "com.dylibso.chicory.tools.wasm");
            if (!"aether-nodes-wasm".equals(module) || sourceSet != SourceSet.TEST || !packageAllowed) {
                return packageName + " is only allowed in aether-nodes-wasm tests";
            }
        }
        if (JavaNames.isWithin(packageName, "org.openjdk.jmh")
                && !"aether-nodes-benchmarks".equals(module)) {
            return packageName + " is only allowed in aether-nodes-benchmarks";
        }
        if (JavaNames.isWithin(packageName, "org.apache.maven")
                && !"aether-nodes-maven-plugin".equals(module)) {
            return packageName + " is only allowed in aether-nodes-maven-plugin";
        }
        return null;
    }

    /**
     * Checks the optional IntelliJ editor build and source tree when present.
     *
     * @param repository repository to inspect
     * @param findings destination findings
     */
    private static void checkEditors(@NotNull final Repository repository, @NotNull final Findings findings) {
        final Path build = repository.root().resolve("editors/intellij/build.gradle.kts");
        if (Files.isRegularFile(build)) {
            final List<String> lines = readLines(build);
            for (int index = 0; index < lines.size(); index++) {
                final String line = lines.get(index);
                for (final DeniedCoordinate denial : DENIED_COORDINATES) {
                    if (denial.editorPattern().matcher(line).find()) {
                        findings.add(repository.relative(build), index + 1L,
                                denial.displayCoordinate() + " is banned (" + denial.label() + ")");
                    }
                }
            }
        }
        final Path sourceRoot = repository.root().resolve("editors/intellij/src");
        for (final Path file : repository.walk(sourceRoot, (final Path candidate) -> {
            final String name = candidate.getFileName().toString();
            return name.endsWith(".java") || name.endsWith(".kt");
        })) {
            final List<String> lines = readLines(file);
            for (int index = 0; index < lines.size(); index++) {
                final Matcher matcher = EDITOR_IMPORT.matcher(lines.get(index));
                if (matcher.find()) {
                    final String packageName = JavaNames.packageOf(matcher.group(1));
                    final String message = importViolation(packageName, "editors/intellij", SourceSet.MAIN);
                    if (message != null) {
                        findings.add(repository.relative(file), index + 1L, message);
                    }
                }
            }
        }
    }

    /**
     * Reads UTF-8 lines from an editor build or source file.
     *
     * @param file file to read
     * @return file lines
     * @throws UncheckedIOException if reading fails
     */
    @NotNull
    private static List<String> readLines(@NotNull final Path file) {
        try {
            return Files.readAllLines(file, StandardCharsets.UTF_8);
        } catch (final IOException exception) {
            throw new UncheckedIOException("cannot read " + file, exception);
        }
    }

    /**
     * Groups independently asserted dependency-ban findings.
     *
     * @param declaredDependencies denied or unapproved POM dependencies
     * @param annotationProcessors unapproved annotation processor paths
     * @param imports denied or misplaced imported packages
     * @param editorBuilds denied dependencies and imports in editor inputs
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Report(@NotNull List<String> declaredDependencies, @NotNull List<String> annotationProcessors,
                  @NotNull List<String> imports, @NotNull List<String> editorBuilds) {

        /**
         * Returns an empty initialization value for the test lifecycle field.
         *
         * @return empty report
         */
        @NotNull
        static Report empty() {
            return new Report(List.of(), List.of(), List.of(), List.of());
        }
    }

    /**
     * Defines one denied Maven coordinate rule and its editor-build syntax.
     *
     * @param groupId denied group or group prefix
     * @param artifactId exact artifact, or {@code null} for a group rule
     * @param prefix whether subgroups are denied for a group rule
     * @param label human-readable library label
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record DeniedCoordinate(@NotNull String groupId, @Nullable String artifactId, boolean prefix,
                                    @NotNull String label) {

        /**
         * Creates a group-prefix rule.
         *
         * @param groupId denied group prefix
         * @param label library label
         * @return denylist rule
         */
        @NotNull
        static DeniedCoordinate group(@NotNull final String groupId, @NotNull final String label) {
            return new DeniedCoordinate(groupId, null, true, label);
        }

        /**
         * Creates an exact-group rule covering every artifact.
         *
         * @param groupId denied exact group
         * @param label library label
         * @return denylist rule
         */
        @NotNull
        static DeniedCoordinate exactGroup(@NotNull final String groupId, @NotNull final String label) {
            return new DeniedCoordinate(groupId, null, false, label);
        }

        /**
         * Creates an exact coordinate rule.
         *
         * @param groupId exact group
         * @param artifactId exact artifact
         * @param label library label
         * @return denylist rule
         */
        @NotNull
        static DeniedCoordinate artifact(@NotNull final String groupId, @NotNull final String artifactId,
                                         @NotNull final String label) {
            return new DeniedCoordinate(groupId, artifactId, false, label);
        }

        /**
         * Tests a dependency coordinate against the rule.
         *
         * @param group actual group id
         * @param artifact actual artifact id
         * @return {@code true} when denied
         */
        boolean matches(@NotNull final String group, @NotNull final String artifact) {
            if (this.artifactId != null) {
                return this.groupId.equals(group) && this.artifactId.equals(artifact);
            }
            return this.groupId.equals(group) || (this.prefix && group.startsWith(this.groupId + "."));
        }

        /**
         * Builds the dependency-notation pattern used by Gradle source text.
         *
         * @return compiled line-search pattern
         */
        @NotNull
        Pattern editorPattern() {
            final String coordinate;
            if (this.artifactId == null) {
                final String suffix = this.prefix ? "(?:\\.[\\w-]+)*" : "";
                coordinate = Pattern.quote(this.groupId) + suffix + ":";
            } else {
                coordinate = Pattern.quote(this.groupId + ":" + this.artifactId);
            }
            return Pattern.compile("(?<![\\w.-])" + coordinate);
        }

        /**
         * Returns the coordinate text used in editor findings.
         *
         * @return group or exact group-and-artifact text
         */
        @NotNull
        String displayCoordinate() {
            return this.artifactId == null ? this.groupId : this.groupId + ":" + this.artifactId;
        }
    }

    /**
     * Defines one imported-package prefix ban.
     *
     * @param prefix denied package prefix
     * @param label human-readable library label
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record DeniedPackage(@NotNull String prefix, @NotNull String label) {
    }

    /**
     * Verifies the checker against isolated repository trees.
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
        @DisplayName("rejects a denied dependency even in an otherwise allowed module and scope")
        void rejectsDeniedDependency() {
            final Repository repository = SyntheticRepository.in(this.directory)
                    .module("aether-nodes-wasm", """
                            <dependencies><dependency><groupId>com.dylibso.chicory</groupId>
                            <artifactId>compiler</artifactId><scope>test</scope></dependency></dependencies>
                            """)
                    .build();

            assertThat(scan(repository).declaredDependencies()).containsExactly(
                    "aether-nodes-wasm/pom.xml: com.dylibso.chicory:compiler is banned (Chicory compiler)");
        }

        @Test
        @DisplayName("accepts build-plugin dependencies because project dependencies are the checked surface")
        void ignoresBuildPluginDependencies() {
            final Repository repository = SyntheticRepository.in(this.directory)
                    .module("aether-nodes-json", """
                            <build><plugins><plugin><dependencies><dependency>
                            <groupId>org.ow2.asm</groupId><artifactId>asm</artifactId>
                            </dependency></dependencies></plugin></plugins></build>
                            """)
                    .build();

            assertThat(scan(repository).declaredDependencies()).isEmpty();
        }

        @Test
        @DisplayName("ignores denied coordinates named only inside dependency exclusions")
        void ignoresDependencyExclusions() {
            final Repository repository = SyntheticRepository.in(this.directory)
                    .module("aether-nodes-json", """
                            <dependencies><dependency><groupId>org.assertj</groupId>
                            <artifactId>assertj-core</artifactId><scope>test</scope>
                            <exclusions><exclusion><groupId>net.bytebuddy</groupId>
                            <artifactId>byte-buddy</artifactId></exclusion></exclusions></dependency></dependencies>
                            """)
                    .build();

            assertThat(scan(repository).declaredDependencies()).isEmpty();
        }

        @Test
        @DisplayName("rejects a denied test dependency by its library label")
        void rejectsMockitoDependency() {
            final Repository repository = SyntheticRepository.in(this.directory)
                    .module("aether-nodes-json", """
                            <dependencies><dependency><groupId>org.mockito</groupId>
                            <artifactId>mockito-core</artifactId><scope>test</scope></dependency></dependencies>
                            """)
                    .build();

            assertThat(scan(repository).declaredDependencies()).containsExactly(
                    "aether-nodes-json/pom.xml: org.mockito:mockito-core is banned (Mockito)");
        }

        @Test
        @DisplayName("rejects a banned annotation processor")
        void rejectsLombokProcessor() {
            final Repository repository = SyntheticRepository.in(this.directory)
                    .module("aether-nodes-json", """
                            <build><plugins><plugin><configuration><annotationProcessorPaths><path>
                            <groupId>org.projectlombok</groupId><artifactId>lombok</artifactId>
                            </path></annotationProcessorPaths></configuration></plugin></plugins></build>
                            """)
                    .build();

            assertThat(scan(repository).annotationProcessors()).containsExactly(
                    "aether-nodes-json/pom.xml: annotation processor org.projectlombok:lombok is banned (Lombok)");
        }

        @Test
        @DisplayName("rejects an imported logging package")
        void rejectsDeniedImport() {
            final Repository repository = SyntheticRepository.in(this.directory)
                    .module("aether-nodes-json")
                    .file("aether-nodes-json/src/main/java/de/splatgames/aether/nodes/json/A.java", """
                            package de.splatgames.aether.nodes.json;
                            import org.slf4j.Logger;
                            final class A { Logger logger; }
                            """)
                    .build();

            assertThat(scan(repository).imports()).containsExactly(
                    "aether-nodes-json/src/main/java/de/splatgames/aether/nodes/json/A.java:2: "
                            + "org.slf4j belongs to the banned library SLF4J");
        }

        @Test
        @DisplayName("allows Chicory's wasm parser only in wasm test sources")
        void scopesChicoryImports() {
            final Repository repository = SyntheticRepository.in(this.directory)
                    .module("aether-nodes-wasm")
                    .file("aether-nodes-wasm/src/test/java/de/splatgames/aether/nodes/wasm/WTest.java", """
                            package de.splatgames.aether.nodes.wasm;
                            import com.dylibso.chicory.wasm.Parser;
                            final class WTest { Parser parser; }
                            """)
                    .build();

            assertThat(scan(repository).imports()).isEmpty();
        }

        @Test
        @DisplayName("rejects Chicory runtime packages from wasm production sources")
        void rejectsChicoryFromWasmMain() {
            final Repository repository = SyntheticRepository.in(this.directory)
                    .module("aether-nodes-wasm")
                    .file("aether-nodes-wasm/src/main/java/de/splatgames/aether/nodes/wasm/W.java", """
                            package de.splatgames.aether.nodes.wasm;
                            import com.dylibso.chicory.wasm.Parser;
                            final class W { Parser parser; }
                            """)
                    .build();

            assertThat(scan(repository).imports()).containsExactly(
                    "aether-nodes-wasm/src/main/java/de/splatgames/aether/nodes/wasm/W.java:2: "
                            + "com.dylibso.chicory.wasm is only allowed in aether-nodes-wasm tests");
        }

        @Test
        @DisplayName("rejects Chicory experimental packages even from wasm tests")
        void rejectsExperimentalChicoryPackage() {
            final Repository repository = SyntheticRepository.in(this.directory)
                    .module("aether-nodes-wasm")
                    .file("aether-nodes-wasm/src/test/java/de/splatgames/aether/nodes/wasm/WTest.java", """
                            package de.splatgames.aether.nodes.wasm;
                            import com.dylibso.chicory.experimental.aot.Compiler;
                            final class WTest { Compiler compiler; }
                            """)
                    .build();

            assertThat(scan(repository).imports()).containsExactly(
                    "aether-nodes-wasm/src/test/java/de/splatgames/aether/nodes/wasm/WTest.java:2: "
                            + "com.dylibso.chicory.experimental.aot belongs to the banned library Chicory compiler");
        }

        @Test
        @DisplayName("accepts a dependency that no ban names, in any module and scope")
        void acceptsUnlistedDependency() {
            final Repository repository = SyntheticRepository.in(this.directory)
                    .module("aether-nodes-json", """
                            <dependencies><dependency><groupId>org.example</groupId>
                            <artifactId>library</artifactId></dependency></dependencies>
                            <build><plugins><plugin><configuration><annotationProcessorPaths><path>
                            <groupId>org.example</groupId><artifactId>processor</artifactId>
                            </path></annotationProcessorPaths></configuration></plugin></plugins></build>
                            """)
                    .build();

            assertThat(scan(repository).declaredDependencies()).isEmpty();
            assertThat(scan(repository).annotationProcessors()).isEmpty();
        }

        @Test
        @DisplayName("accepts the JUnit BOM import in parent dependency management")
        void acceptsParentJunitBom() {
            final Repository repository = SyntheticRepository.in(this.directory)
                    .rootPomExtra("""
                            <dependencyManagement><dependencies><dependency><groupId>org.junit</groupId>
                            <artifactId>junit-bom</artifactId><type>pom</type><scope>import</scope>
                            </dependency></dependencies></dependencyManagement>
                            """)
                    .build();

            assertThat(scan(repository).declaredDependencies()).isEmpty();
        }

        @Test
        @DisplayName("rejects denied coordinates in an optional IntelliJ build")
        void checksEditorBuild() {
            final Repository repository = SyntheticRepository.in(this.directory)
                    .module("aether-nodes-examples")
                    .file("editors/intellij/build.gradle.kts", """
                            plugins {
                            }
                            implementation("org.eclipse.lsp4j:org.eclipse.lsp4j:0.23.1")
                            """)
                    .build();

            assertThat(scan(repository).editorBuilds()).containsExactly(
                    "editors/intellij/build.gradle.kts:3: org.eclipse.lsp4j is banned (LSP4J)");
        }
    }
}
