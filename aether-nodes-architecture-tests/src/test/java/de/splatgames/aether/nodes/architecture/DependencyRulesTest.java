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

import de.splatgames.aether.nodes.architecture.support.CorePackages;
import de.splatgames.aether.nodes.architecture.support.Findings;
import de.splatgames.aether.nodes.architecture.support.JavaNames;
import de.splatgames.aether.nodes.architecture.support.JavaSources;
import de.splatgames.aether.nodes.architecture.support.ModuleMap;
import de.splatgames.aether.nodes.architecture.support.ModuleMap.ModuleSpec;
import de.splatgames.aether.nodes.architecture.support.ParsedSource;
import de.splatgames.aether.nodes.architecture.support.Pom;
import de.splatgames.aether.nodes.architecture.support.References;
import de.splatgames.aether.nodes.architecture.support.References.Reference;
import de.splatgames.aether.nodes.architecture.support.Repository;
import de.splatgames.aether.nodes.architecture.support.SourceSet;
import de.splatgames.aether.nodes.architecture.support.SyntheticRepository;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.io.TempDir;

import java.lang.module.ModuleDescriptor;
import java.nio.file.Path;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Enforces module arrows, package encapsulation and the package graph of core sources.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class DependencyRulesTest {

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
    @DisplayName("source references follow the allowed reactor module arrows")
    void moduleArrowsFollowTheMap() {
        assertThat(this.report.moduleArrows()).as("module-arrow violations").isEmpty();
    }

    @Test
    @DisplayName("modules do not reference another module's internal packages")
    void internalsStayInsideTheirModule() {
        assertThat(this.report.foreignInternals()).as("foreign internal-package references").isEmpty();
    }

    @Test
    @DisplayName("core uses only exported java.base packages and JetBrains annotations")
    void coreUsesItsAllowedJdkSurface() {
        assertThat(this.report.coreJdkSurface()).as("core JDK-surface violations").isEmpty();
    }

    @Test
    @DisplayName("core package references follow the direct package graph")
    void corePackagesFollowTheGraph() {
        assertThat(this.report.corePackageDag()).as("core package-graph violations").isEmpty();
    }

    @Test
    @DisplayName("declared Nodes dependencies follow the module map")
    void pomsFollowTheModuleMap() {
        assertThat(this.report.declaredDependencies()).as("declared Nodes dependency violations").isEmpty();
    }

    /**
     * Scans dependency rules over one repository with a single Java parser pass.
     *
     * @param repository repository to inspect
     * @return immutable component report
     * @throws NullPointerException if {@code repository} is {@code null}
     */
    @NotNull
    static Report scan(@NotNull final Repository repository) {
        Objects.requireNonNull(repository, "repository");
        final Findings moduleArrows = Findings.create();
        final Findings foreignInternals = Findings.create();
        final Findings coreJdkSurface = Findings.create();
        final Findings corePackageDag = Findings.create();
        final Findings declaredDependencies = Findings.create();
        final Set<String> unknownModules = new LinkedHashSet<>();
        final Set<String> baseExports = javaBaseExports();

        JavaSources.forEach(repository, (final var file) -> true, (final ParsedSource source) -> {
            final String module = source.file().module();
            final ModuleSpec specification = ModuleMap.find(module);
            if (specification == null) {
                if (unknownModules.add(module)) {
                    moduleArrows.add(module + "/pom.xml", 0, "module " + module + " is not in the module map");
                }
                return;
            }
            final List<Reference> references = References.collect(source);
            checkModuleReferences(source, references, moduleArrows, foreignInternals);
            if ("aether-nodes-core".equals(module) && source.file().set() == SourceSet.MAIN) {
                checkCoreJdkSurface(source, references, baseExports, coreJdkSurface);
                checkCorePackageGraph(source, references, corePackageDag);
            }
        });
        checkDeclaredDependencies(repository, declaredDependencies);
        return new Report(
                moduleArrows.list(),
                foreignInternals.list(),
                coreJdkSurface.list(),
                corePackageDag.list(),
                declaredDependencies.list());
    }

    /**
     * Checks module ownership and internal-package isolation for one source.
     *
     * @param source parsed source
     * @param references collected references
     * @param moduleArrows module-arrow findings
     * @param foreignInternals encapsulation findings
     */
    private static void checkModuleReferences(@NotNull final ParsedSource source,
                                              @NotNull final List<Reference> references,
                                              @NotNull final Findings moduleArrows,
                                              @NotNull final Findings foreignInternals) {
        final String module = source.file().module();
        final Set<String> allowed = source.file().set() == SourceSet.MAIN
                ? ModuleMap.allowedMain(module) : ModuleMap.allowedTest(module);
        final String sourceKind = source.file().set() == SourceSet.MAIN ? "main" : "test";
        for (final Reference reference : references) {
            final String owner = ModuleMap.ownerOf(reference.packageName());
            if (owner == null) {
                continue;
            }
            if (!allowed.contains(owner)) {
                moduleArrows.add(source, reference.tree(), module + " " + sourceKind + " source references "
                        + reference.packageName() + " of " + owner + ", which " + module + " may not depend on");
            }
            if (!module.equals(owner) && JavaNames.isInternal(reference.packageName())) {
                foreignInternals.add(source, reference.tree(), module + " references internal package "
                        + reference.packageName() + " of " + owner);
            }
        }
    }

    /**
     * Checks references made by one production source in the core module.
     *
     * @param source parsed core source
     * @param references collected references
     * @param baseExports unqualified exports of {@code java.base}
     * @param findings destination findings
     */
    private static void checkCoreJdkSurface(@NotNull final ParsedSource source,
                                            @NotNull final List<Reference> references,
                                            @NotNull final Set<String> baseExports,
                                            @NotNull final Findings findings) {
        for (final Reference reference : references) {
            final String packageName = reference.packageName();
            if (ModuleMap.ownerOf(packageName) == null
                    && !baseExports.contains(packageName)
                    && !JavaNames.isWithin(packageName, "org.jetbrains.annotations")) {
                findings.add(source, reference.tree(), "core references " + packageName
                        + ", which is neither an exported package of java.base nor org.jetbrains.annotations");
            }
        }
    }

    /**
     * Checks one core source against direct package dependency edges.
     *
     * @param source parsed core source
     * @param references collected references
     * @param findings destination findings
     */
    private static void checkCorePackageGraph(@NotNull final ParsedSource source,
                                              @NotNull final List<Reference> references,
                                              @NotNull final Findings findings) {
        final String sourcePackage = source.packageName();
        final String sourceNode = CorePackages.nodeOf(sourcePackage);
        if (sourceNode == null) {
            if (source.unit().getPackage() == null) {
                findings.add(source.file().relativePath(), 0,
                        sourcePackage + " is not a package of the core package map");
            } else {
                findings.add(source, source.unit().getPackage(),
                        sourcePackage + " is not a package of the core package map");
            }
            return;
        }
        for (final Reference reference : references) {
            if (!"aether-nodes-core".equals(ModuleMap.ownerOf(reference.packageName()))) {
                continue;
            }
            final String targetNode = CorePackages.nodeOf(reference.packageName());
            if (targetNode == null) {
                findings.add(source, reference.tree(), "references " + reference.packageName()
                        + ", which is not a package of the core package map");
            } else if (!sourceNode.equals(targetNode)
                    && !CorePackages.allowedTargets(sourceNode).contains(targetNode)) {
                findings.add(source, reference.tree(), sourceNode + " may not depend on " + targetNode);
            }
        }
    }

    /**
     * Checks direct Nodes dependencies declared by every known existing module.
     *
     * @param repository repository to inspect
     * @param findings destination findings
     */
    private static void checkDeclaredDependencies(@NotNull final Repository repository,
                                                  @NotNull final Findings findings) {
        for (final String module : repository.existingModules()) {
            if (ModuleMap.find(module) == null) {
                continue;
            }
            final Pom pom = Pom.read(repository.moduleDirectory(module).resolve("pom.xml"));
            for (final Pom.Dependency dependency : pom.dependencies()) {
                if (dependency.section() != Pom.Section.DEPENDENCIES
                        || !"de.splatgames.aether.nodes".equals(dependency.groupId())) {
                    continue;
                }
                final String artifact = dependency.artifactId();
                if (ModuleMap.find(artifact) == null) {
                    findings.add(module + "/pom.xml", 0,
                            module + " declares a dependency on unknown module " + artifact);
                    continue;
                }
                final Set<String> allowed = "test".equals(dependency.scope())
                        ? ModuleMap.allowedTest(module) : ModuleMap.allowedMain(module);
                if (!allowed.contains(artifact)) {
                    findings.add(module + "/pom.xml", 0, module + " declares a " + dependency.scope()
                            + " dependency on " + artifact + ", which the module map does not allow");
                }
            }
        }
    }

    /**
     * Computes the unqualified exported package surface of {@code java.base}.
     *
     * @return immutable package set
     */
    @NotNull
    private static Set<String> javaBaseExports() {
        final Module base = ModuleLayer.boot().findModule("java.base")
                .orElseThrow(() -> new IllegalStateException("java.base is not in the boot layer"));
        return base.getDescriptor().exports().stream()
                .filter((final ModuleDescriptor.Exports export) -> !export.isQualified())
                .map(ModuleDescriptor.Exports::source)
                .collect(java.util.stream.Collectors.toUnmodifiableSet());
    }

    /**
     * Groups independently asserted dependency-rule findings.
     *
     * @param moduleArrows forbidden cross-module references
     * @param foreignInternals references to another module's internal package
     * @param coreJdkSurface references outside core's permitted JDK surface
     * @param corePackageDag forbidden direct core-package edges
     * @param declaredDependencies forbidden POM dependency arrows
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Report(@NotNull List<String> moduleArrows, @NotNull List<String> foreignInternals,
                  @NotNull List<String> coreJdkSurface, @NotNull List<String> corePackageDag,
                  @NotNull List<String> declaredDependencies) {

        /**
         * Returns an empty initialization value for the test lifecycle field.
         *
         * @return empty report
         */
        @NotNull
        static Report empty() {
            return new Report(List.of(), List.of(), List.of(), List.of(), List.of());
        }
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
        @DisplayName("rejects a forbidden direct edge in the core package graph")
        void rejectsForbiddenCorePackageEdge() {
            final Repository repository = SyntheticRepository.in(this.directory)
                    .module("aether-nodes-core")
                    .file("aether-nodes-core/src/main/java/de/splatgames/aether/nodes/lex/Lexer.java", """
                            package de.splatgames.aether.nodes.lex;
                            import de.splatgames.aether.nodes.syntax.SyntaxNode;
                            final class Lexer { SyntaxNode node; }
                            """)
                    .build();

            assertThat(scan(repository).corePackageDag()).containsExactly(
                    "aether-nodes-core/src/main/java/de/splatgames/aether/nodes/lex/Lexer.java:2: "
                            + "de.splatgames.aether.nodes.lex may not depend on "
                            + "de.splatgames.aether.nodes.syntax");
        }

        @Test
        @DisplayName("allows syntax internals to use the parse package")
        void allowsConfiguredCorePackageEdge() {
            final Repository repository = SyntheticRepository.in(this.directory)
                    .module("aether-nodes-core")
                    .file("aether-nodes-core/src/main/java/de/splatgames/aether/nodes/syntax/internal/X.java", """
                            package de.splatgames.aether.nodes.syntax.internal;
                            import de.splatgames.aether.nodes.parse.SyntaxSink;
                            final class X { SyntaxSink sink; }
                            """)
                    .build();

            assertThat(scan(repository).corePackageDag()).isEmpty();
        }

        @Test
        @DisplayName("rejects a core package absent from the package map")
        void rejectsUnknownCorePackage() {
            final Repository repository = SyntheticRepository.in(this.directory)
                    .module("aether-nodes-core")
                    .file("aether-nodes-core/src/main/java/de/splatgames/aether/nodes/foo/A.java", """
                            package de.splatgames.aether.nodes.foo;
                            final class A { }
                            """)
                    .build();

            assertThat(scan(repository).corePackageDag()).containsExactly(
                    "aether-nodes-core/src/main/java/de/splatgames/aether/nodes/foo/A.java:1: "
                            + "de.splatgames.aether.nodes.foo is not a package of the core package map");
        }

        @Test
        @DisplayName("rejects a JDK package outside the exported java.base surface in core")
        void rejectsNonBaseJdkPackage() {
            final Repository repository = SyntheticRepository.in(this.directory)
                    .module("aether-nodes-core")
                    .file("aether-nodes-core/src/main/java/de/splatgames/aether/nodes/A.java", """
                            package de.splatgames.aether.nodes;
                            import java.awt.Point;
                            final class A { Point point; }
                            """)
                    .build();

            assertThat(scan(repository).coreJdkSurface()).containsExactly(
                    "aether-nodes-core/src/main/java/de/splatgames/aether/nodes/A.java:2: core references java.awt, "
                            + "which is neither an exported package of java.base nor org.jetbrains.annotations");
        }

        @Test
        @DisplayName("accepts an exported ClassFile API package in core")
        void acceptsExportedClassFilePackage() {
            final Repository repository = SyntheticRepository.in(this.directory)
                    .module("aether-nodes-core")
                    .file("aether-nodes-core/src/main/java/de/splatgames/aether/nodes/A.java", """
                            package de.splatgames.aether.nodes;
                            import java.lang.classfile.ClassFile;
                            final class A { ClassFile value; }
                            """)
                    .build();

            assertThat(scan(repository).coreJdkSurface()).isEmpty();
        }

        @Test
        @DisplayName("rejects a module reference outside the transitive arrow closure")
        void rejectsForbiddenModuleReference() {
            final Repository repository = SyntheticRepository.in(this.directory)
                    .module("aether-nodes-format")
                    .file("aether-nodes-format/src/main/java/de/splatgames/aether/nodes/format/F.java", """
                            package de.splatgames.aether.nodes.format;
                            import de.splatgames.aether.nodes.ide.Editor;
                            final class F { Editor editor; }
                            """)
                    .build();

            assertThat(scan(repository).moduleArrows()).containsExactly(
                    "aether-nodes-format/src/main/java/de/splatgames/aether/nodes/format/F.java:2: "
                            + "aether-nodes-format main source references de.splatgames.aether.nodes.ide of "
                            + "aether-nodes-ide, which aether-nodes-format may not depend on");
        }

        @Test
        @DisplayName("allows testkit references from non-core test sources")
        void allowsTestkitFromTests() {
            final Repository repository = SyntheticRepository.in(this.directory)
                    .module("aether-nodes-json")
                    .file("aether-nodes-json/src/test/java/de/splatgames/aether/nodes/json/JTest.java", """
                            package de.splatgames.aether.nodes.json;
                            import de.splatgames.aether.nodes.testkit.Snapshots;
                            final class JTest { Snapshots snapshots; }
                            """)
                    .build();

            assertThat(scan(repository).moduleArrows()).isEmpty();
        }

        @Test
        @DisplayName("rejects testkit references from core test sources")
        void rejectsTestkitFromCoreTests() {
            final Repository repository = SyntheticRepository.in(this.directory)
                    .module("aether-nodes-core")
                    .file("aether-nodes-core/src/test/java/de/splatgames/aether/nodes/C.java", """
                            package de.splatgames.aether.nodes;
                            import de.splatgames.aether.nodes.testkit.Snapshots;
                            final class C { Snapshots snapshots; }
                            """)
                    .build();

            assertThat(scan(repository).moduleArrows()).containsExactly(
                    "aether-nodes-core/src/test/java/de/splatgames/aether/nodes/C.java:2: aether-nodes-core test "
                            + "source references de.splatgames.aether.nodes.testkit of aether-nodes-testkit, which "
                            + "aether-nodes-core may not depend on");
        }

        @Test
        @DisplayName("rejects internal package references owned by another module")
        void rejectsForeignInternalPackage() {
            final Repository repository = SyntheticRepository.in(this.directory)
                    .module("aether-nodes-lsp")
                    .file("aether-nodes-lsp/src/main/java/de/splatgames/aether/nodes/lsp/L.java", """
                            package de.splatgames.aether.nodes.lsp;
                            import de.splatgames.aether.nodes.syntax.internal.Green;
                            final class L { Green green; }
                            """)
                    .build();

            assertThat(scan(repository).foreignInternals()).containsExactly(
                    "aether-nodes-lsp/src/main/java/de/splatgames/aether/nodes/lsp/L.java:2: aether-nodes-lsp "
                            + "references internal package de.splatgames.aether.nodes.syntax.internal of "
                            + "aether-nodes-core");
        }

        @Test
        @DisplayName("allows a core package to reference its own internal descendants")
        void allowsOwnInternalPackage() {
            final Repository repository = SyntheticRepository.in(this.directory)
                    .module("aether-nodes-core")
                    .file("aether-nodes-core/src/main/java/de/splatgames/aether/nodes/syntax/S.java", """
                            package de.splatgames.aether.nodes.syntax;
                            import de.splatgames.aether.nodes.syntax.internal.Green;
                            final class S { Green green; }
                            """)
                    .build();

            assertThat(scan(repository).foreignInternals()).isEmpty();
        }

        @Test
        @DisplayName("checks fully qualified cross-module names without imports")
        void checksQualifiedModuleReference() {
            final Repository repository = SyntheticRepository.in(this.directory)
                    .module("aether-nodes-format")
                    .file("aether-nodes-format/src/main/java/de/splatgames/aether/nodes/format/F.java", """
                            package de.splatgames.aether.nodes.format;
                            final class F { de.splatgames.aether.nodes.ide.Editor editor; }
                            """)
                    .build();

            assertThat(scan(repository).moduleArrows()).containsExactly(
                    "aether-nodes-format/src/main/java/de/splatgames/aether/nodes/format/F.java:2: "
                            + "aether-nodes-format main source references de.splatgames.aether.nodes.ide of "
                            + "aether-nodes-ide, which aether-nodes-format may not depend on");
        }

        @Test
        @DisplayName("reports an existing source module absent from the module map once")
        void reportsUnknownSourceModule() {
            final Repository repository = SyntheticRepository.in(this.directory)
                    .module("aether-nodes-foo")
                    .file("aether-nodes-foo/src/main/java/example/A.java", """
                            package example;
                            final class A { }
                            """)
                    .build();

            assertThat(scan(repository).moduleArrows()).containsExactly(
                    "aether-nodes-foo/pom.xml: module aether-nodes-foo is not in the module map");
        }

        @Test
        @DisplayName("rejects a compile dependency absent from the module closure")
        void rejectsForbiddenDeclaredDependency() {
            final Repository repository = SyntheticRepository.in(this.directory)
                    .module("aether-nodes-format", """
                            <dependencies><dependency>
                            <groupId>de.splatgames.aether.nodes</groupId>
                            <artifactId>aether-nodes-ide</artifactId>
                            </dependency></dependencies>
                            """)
                    .build();

            assertThat(scan(repository).declaredDependencies()).containsExactly(
                    "aether-nodes-format/pom.xml: aether-nodes-format declares a compile dependency on "
                            + "aether-nodes-ide, which the module map does not allow");
        }

        @Test
        @DisplayName("allows a declared test dependency on testkit outside core")
        void allowsTestkitDeclaredDependency() {
            final Repository repository = SyntheticRepository.in(this.directory)
                    .module("aether-nodes-format", """
                            <dependencies><dependency>
                            <groupId>de.splatgames.aether.nodes</groupId>
                            <artifactId>aether-nodes-testkit</artifactId><scope>test</scope>
                            </dependency></dependencies>
                            """)
                    .build();

            assertThat(scan(repository).declaredDependencies()).isEmpty();
        }
    }
}
