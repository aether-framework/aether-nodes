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

import com.sun.source.tree.AnnotationTree;
import com.sun.source.tree.ClassTree;
import com.sun.source.tree.IdentifierTree;
import com.sun.source.tree.MemberSelectTree;
import com.sun.source.tree.MethodTree;
import com.sun.source.tree.Tree;
import com.sun.source.tree.TypeParameterTree;
import com.sun.source.tree.VariableTree;
import com.sun.source.util.TreePath;
import com.sun.source.util.TreePathScanner;
import com.sun.source.util.TreeScanner;
import de.splatgames.aether.nodes.architecture.support.Declarations;
import de.splatgames.aether.nodes.architecture.support.Findings;
import de.splatgames.aether.nodes.architecture.support.JavaNames;
import de.splatgames.aether.nodes.architecture.support.JavaSources;
import de.splatgames.aether.nodes.architecture.support.ModuleMap;
import de.splatgames.aether.nodes.architecture.support.ModuleMap.ModuleSpec;
import de.splatgames.aether.nodes.architecture.support.ParsedSource;
import de.splatgames.aether.nodes.architecture.support.References;
import de.splatgames.aether.nodes.architecture.support.References.Origin;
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

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Rejects internal implementation types exposed by published source signatures.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class ApiLeakTest {

    /**
     * Report for the real repository, initialized before test methods run.
     */
    @NotNull
    private Report report = new Report(List.of());

    /**
     * Scans the real repository once.
     */
    @BeforeAll
    void scanRepository() {
        this.report = scan(Repository.current());
    }

    @Test
    @DisplayName("published signatures do not expose internal implementation packages")
    void publishedSignaturesDoNotLeakInternals() {
        assertThat(this.report.leaks()).as("published API leaks").isEmpty();
    }

    /**
     * Scans published production sources for internal types in API signatures.
     *
     * @param repository repository to inspect
     * @return immutable leak report
     * @throws NullPointerException if {@code repository} is {@code null}
     */
    @NotNull
    static Report scan(@NotNull final Repository repository) {
        Objects.requireNonNull(repository, "repository");
        final Findings leaks = Findings.create();
        JavaSources.forEach(repository, ApiLeakTest::isPublishedMainSource,
                (@NotNull final ParsedSource source) -> scanSource(source, leaks));
        return new Report(leaks.list());
    }

    /**
     * Selects production sources owned by published modules with source roots.
     *
     * @param file candidate source
     * @return {@code true} when API-leak checking applies
     */
    private static boolean isPublishedMainSource(@NotNull final SourceFile file) {
        if (file.set() != SourceSet.MAIN || !ModuleMap.hasSources(file.module())) {
            return false;
        }
        final ModuleSpec module = ModuleMap.find(file.module());
        return module != null && module.published();
    }

    /**
     * Checks published declarations in one non-internal source package.
     *
     * @param source parsed source
     * @param findings destination findings
     */
    private static void scanSource(@NotNull final ParsedSource source, @NotNull final Findings findings) {
        if (JavaNames.isInternal(source.packageName())) {
            return;
        }
        final Map<String, String> importedInternals = importedInternals(source);
        new TreePathScanner<Void, Void>() {
            /**
             * Checks a published type's inheritance and type-parameter bounds.
             *
             * @param node type declaration
             * @param unused scanner context
             * @return scan continuation result
             */
            @Override
            @Nullable
            public Void visitClass(@NotNull final ClassTree node, @Nullable final Void unused) {
                final TreePath path = this.getCurrentPath();
                if (Declarations.isMemberOrTopLevel(path) && Declarations.isPublished(path)) {
                    final List<Tree> signature = new ArrayList<>();
                    if (node.getExtendsClause() != null) {
                        signature.add(node.getExtendsClause());
                    }
                    signature.addAll(node.getImplementsClause());
                    addBounds(node.getTypeParameters(), signature);
                    addLeaks(source, node, node, signature, importedInternals, findings);
                }
                return super.visitClass(node, unused);
            }

            /**
             * Checks return, parameter, bound and throws types of a published method or constructor.
             *
             * @param node method or constructor declaration
             * @param unused scanner context
             * @return scan continuation result
             */
            @Override
            @Nullable
            public Void visitMethod(@NotNull final MethodTree node, @Nullable final Void unused) {
                final TreePath path = this.getCurrentPath();
                final TreePath parent = path.getParentPath();
                if (parent != null && parent.getLeaf() instanceof final ClassTree enclosing
                        && Declarations.isPublished(path)) {
                    final List<Tree> signature = new ArrayList<>();
                    if (node.getReturnType() != null) {
                        signature.add(node.getReturnType());
                    }
                    for (final VariableTree parameter : node.getParameters()) {
                        signature.add(parameter.getType());
                    }
                    addBounds(node.getTypeParameters(), signature);
                    signature.addAll(node.getThrows());
                    addLeaks(source, node, enclosing, signature, importedInternals, findings);
                }
                return super.visitMethod(node, unused);
            }

            /**
             * Checks the declared type of a published field or record component.
             *
             * @param node variable declaration
             * @param unused scanner context
             * @return scan continuation result
             */
            @Override
            @Nullable
            public Void visitVariable(@NotNull final VariableTree node, @Nullable final Void unused) {
                final TreePath path = this.getCurrentPath();
                final TreePath parent = path.getParentPath();
                if (parent != null && parent.getLeaf() instanceof final ClassTree enclosing
                        && Declarations.isPublished(path)) {
                    addLeaks(source, node, enclosing, List.of(node.getType()), importedInternals, findings);
                }
                return super.visitVariable(node, unused);
            }
        }.scan(source.unit(), null);
    }

    /**
     * Builds simple-name mappings for single-type imports from internal packages.
     *
     * @param source parsed source
     * @return insertion-ordered import map
     */
    @NotNull
    private static Map<String, String> importedInternals(@NotNull final ParsedSource source) {
        final Map<String, String> result = new LinkedHashMap<>();
        for (final Reference reference : References.collect(source)) {
            if ((reference.origin() == Origin.IMPORT || reference.origin() == Origin.STATIC_IMPORT)
                    && !reference.qualifiedName().endsWith(".*")
                    && JavaNames.isInternal(reference.packageName())) {
                result.put(JavaNames.simpleName(reference.qualifiedName()), reference.qualifiedName());
            }
        }
        return result;
    }

    /**
     * Adds type-parameter bound trees to a declaration signature.
     *
     * @param parameters type parameters
     * @param signature destination signature trees
     */
    private static void addBounds(@NotNull final List<? extends TypeParameterTree> parameters,
                                  @NotNull final List<Tree> signature) {
        for (final TypeParameterTree parameter : parameters) {
            signature.addAll(parameter.getBounds());
        }
    }

    /**
     * Finds distinct internal names in signature trees and adds declaration-located findings.
     *
     * @param source parsed source
     * @param declaration declaration carrying the finding location
     * @param enclosing enclosing type, or the declaration itself for a type
     * @param signature signature subtrees
     * @param importedInternals simple-name import map
     * @param findings destination findings
     */
    private static void addLeaks(@NotNull final ParsedSource source, @NotNull final Tree declaration,
                                 @NotNull final ClassTree enclosing, @NotNull final List<Tree> signature,
                                 @NotNull final Map<String, String> importedInternals,
                                 @NotNull final Findings findings) {
        final Set<String> exposed = new LinkedHashSet<>();
        final TreeScanner<Void, Void> scanner = new TreeScanner<>() {
            /**
             * Resolves an imported simple internal name.
             *
             * @param node identifier in a signature
             * @param unused scanner context
             * @return always {@code null}
             */
            @Override
            @Nullable
            public Void visitIdentifier(@NotNull final IdentifierTree node, @Nullable final Void unused) {
                final String qualified = importedInternals.get(node.getName().toString());
                if (qualified != null) {
                    exposed.add(qualified);
                }
                return super.visitIdentifier(node, unused);
            }

            /**
             * Excludes type-use annotations because annotations are not part of the checked API signature.
             *
             * @param node annotation attached to a signature type
             * @param unused scanner context
             * @return always {@code null}
             */
            @Override
            @Nullable
            public Void visitAnnotation(@NotNull final AnnotationTree node, @Nullable final Void unused) {
                return null;
            }

            /**
             * Resolves an outermost qualified type chain without duplicating its simple-name prefix.
             *
             * @param node member-select chain
             * @param unused scanner context
             * @return always {@code null}
             */
            @Override
            @Nullable
            public Void visitMemberSelect(@NotNull final MemberSelectTree node, @Nullable final Void unused) {
                final String name = JavaNames.qualifiedName(node);
                if (name == null) {
                    return super.visitMemberSelect(node, unused);
                }
                final String packageName = JavaNames.packageOf(name);
                if (JavaNames.isInternal(packageName)) {
                    exposed.add(name);
                    return null;
                }
                final int separator = name.indexOf('.');
                final String first = separator < 0 ? name : name.substring(0, separator);
                final String imported = importedInternals.get(first);
                if (imported != null) {
                    exposed.add(separator < 0 ? imported : imported + name.substring(separator));
                    return null;
                }
                return super.visitMemberSelect(node, unused);
            }
        };
        for (final Tree tree : signature) {
            scanner.scan(tree, null);
        }
        final String description = Declarations.describe(declaration, enclosing);
        for (final String qualified : exposed) {
            findings.add(source, declaration, description + " exposes " + qualified + " from an internal package");
        }
    }

    /**
     * Groups API-leak findings.
     *
     * @param leaks internal types exposed from published signatures
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Report(@NotNull List<String> leaks) {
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
        @DisplayName("rejects an imported internal type in a public method signature")
        void rejectsImportedInternalReturnType() {
            final Repository repository = SyntheticRepository.in(this.directory)
                    .module("aether-nodes-json")
                    .file("aether-nodes-json/src/main/java/de/splatgames/aether/nodes/json/Api.java", """
                            package de.splatgames.aether.nodes.json;
                            import de.splatgames.aether.nodes.json.internal.Frame;
                            public class Api { public Frame frame() { return null; } }
                            """)
                    .build();

            assertThat(scan(repository).leaks()).containsExactly(
                    "aether-nodes-json/src/main/java/de/splatgames/aether/nodes/json/Api.java:3: "
                            + "method frame exposes de.splatgames.aether.nodes.json.internal.Frame "
                            + "from an internal package");
        }

        @Test
        @DisplayName("ignores an internal type used only in a method body")
        void ignoresMethodBodyUse() {
            final Repository repository = SyntheticRepository.in(this.directory)
                    .module("aether-nodes-json")
                    .file("aether-nodes-json/src/main/java/de/splatgames/aether/nodes/json/Api.java", """
                            package de.splatgames.aether.nodes.json;
                            import de.splatgames.aether.nodes.json.internal.Frame;
                            public class Api { public void read() { Frame frame = null; } }
                            """)
                    .build();

            assertThat(scan(repository).leaks()).isEmpty();
        }

        @Test
        @DisplayName("ignores internal annotation types attached to a public signature")
        void ignoresSignatureAnnotations() {
            final Repository repository = SyntheticRepository.in(this.directory)
                    .module("aether-nodes-json")
                    .file("aether-nodes-json/src/main/java/de/splatgames/aether/nodes/json/Api.java", """
                            package de.splatgames.aether.nodes.json;
                            import de.splatgames.aether.nodes.json.internal.Marker;
                            public class Api { public @Marker String value() { return ""; } }
                            """)
                    .build();

            assertThat(scan(repository).leaks()).isEmpty();
        }

        @Test
        @DisplayName("ignores an internal type exposed only by a private method")
        void ignoresPrivateMethodSignature() {
            final Repository repository = SyntheticRepository.in(this.directory)
                    .module("aether-nodes-json")
                    .file("aether-nodes-json/src/main/java/de/splatgames/aether/nodes/json/Api.java", """
                            package de.splatgames.aether.nodes.json;
                            import de.splatgames.aether.nodes.json.internal.Frame;
                            public class Api { private Frame frame() { return null; } }
                            """)
                    .build();

            assertThat(scan(repository).leaks()).isEmpty();
        }

        @Test
        @DisplayName("rejects an internal generic argument in a public return type")
        void rejectsInternalGenericArgument() {
            final Repository repository = SyntheticRepository.in(this.directory)
                    .module("aether-nodes-json")
                    .file("aether-nodes-json/src/main/java/de/splatgames/aether/nodes/json/Api.java", """
                            package de.splatgames.aether.nodes.json;
                            import de.splatgames.aether.nodes.json.internal.Frame;
                            import java.util.List;
                            public class Api { public List<Frame> frames() { return null; } }
                            """)
                    .build();

            assertThat(scan(repository).leaks()).containsExactly(
                    "aether-nodes-json/src/main/java/de/splatgames/aether/nodes/json/Api.java:4: "
                            + "method frames exposes de.splatgames.aether.nodes.json.internal.Frame "
                            + "from an internal package");
        }

        @Test
        @DisplayName("rejects an internal superclass of a public type")
        void rejectsInternalSuperclass() {
            final Repository repository = SyntheticRepository.in(this.directory)
                    .module("aether-nodes-json")
                    .file("aether-nodes-json/src/main/java/de/splatgames/aether/nodes/json/Api.java", """
                            package de.splatgames.aether.nodes.json;
                            import de.splatgames.aether.nodes.json.internal.Base;
                            public class Api extends Base { }
                            """)
                    .build();

            assertThat(scan(repository).leaks()).containsExactly(
                    "aether-nodes-json/src/main/java/de/splatgames/aether/nodes/json/Api.java:3: "
                            + "type Api exposes de.splatgames.aether.nodes.json.internal.Base from an internal "
                            + "package");
        }

        @Test
        @DisplayName("ignores permits clauses naming internal implementations")
        void ignoresPermitsClause() {
            final Repository repository = SyntheticRepository.in(this.directory)
                    .module("aether-nodes-json")
                    .file("aether-nodes-json/src/main/java/de/splatgames/aether/nodes/json/Api.java", """
                            package de.splatgames.aether.nodes.json;
                            public sealed interface Api
                                    permits de.splatgames.aether.nodes.json.internal.Implementation { }
                            """)
                    .build();

            assertThat(scan(repository).leaks()).isEmpty();
        }

        @Test
        @DisplayName("ignores public declarations inside an internal source package")
        void ignoresInternalSourcePackage() {
            final Repository repository = SyntheticRepository.in(this.directory)
                    .module("aether-nodes-json")
                    .file("aether-nodes-json/src/main/java/de/splatgames/aether/nodes/json/internal/Api.java", """
                            package de.splatgames.aether.nodes.json.internal;
                            public class Api { public Frame frame() { return null; } }
                            """)
                    .build();

            assertThat(scan(repository).leaks()).isEmpty();
        }

        @Test
        @DisplayName("checks implicitly public interface methods")
        void checksImplicitInterfaceMethod() {
            final Repository repository = SyntheticRepository.in(this.directory)
                    .module("aether-nodes-json")
                    .file("aether-nodes-json/src/main/java/de/splatgames/aether/nodes/json/Api.java", """
                            package de.splatgames.aether.nodes.json;
                            import de.splatgames.aether.nodes.json.internal.Frame;
                            public interface Api { Frame frame(); }
                            """)
                    .build();

            assertThat(scan(repository).leaks()).containsExactly(
                    "aether-nodes-json/src/main/java/de/splatgames/aether/nodes/json/Api.java:3: "
                            + "method frame exposes de.splatgames.aether.nodes.json.internal.Frame "
                            + "from an internal package");
        }
    }
}
