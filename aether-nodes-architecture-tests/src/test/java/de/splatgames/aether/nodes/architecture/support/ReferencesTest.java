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

package de.splatgames.aether.nodes.architecture.support;

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies import origins and conservative qualified-name collection.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ReferencesTest {

    /**
     * Test-owned repository directory.
     */
    @TempDir
    @NotNull
    Path directory;

    @Test
    @DisplayName("imports retain static and non-static origins")
    void collectsImports() {
        final ScanResult result = scan("""
                import java.util.List;
                import static java.util.Collections.emptyList;
                final class A { }
                """);

        assertThat(result.references())
                .extracting(References.Reference::qualifiedName, References.Reference::origin)
                .containsExactly(
                        org.assertj.core.groups.Tuple.tuple("java.util.List", References.Origin.IMPORT),
                        org.assertj.core.groups.Tuple.tuple(
                                "java.util.Collections.emptyList", References.Origin.STATIC_IMPORT));
    }

    @Test
    @DisplayName("qualified package chains are collected once with their package")
    void collectsQualifiedNames() {
        final ScanResult result = scan("""
                final class A {
                    Object value = java.util.List.of(1);
                }
                """);

        assertThat(result.references()).singleElement().satisfies((@NotNull final References.Reference reference) -> {
            assertThat(reference.qualifiedName()).isEqualTo("java.util.List.of");
            assertThat(reference.packageName()).isEqualTo("java.util");
            assertThat(reference.origin()).isEqualTo(References.Origin.QUALIFIED_NAME);
        });
    }

    @Test
    @DisplayName("variables and this-qualified expressions are not mistaken for packages")
    void suppressesExpressionChains() {
        final ScanResult result = scan("""
                final class A {
                    Object list;
                    Object x;
                    void m() { list.size(); this.x.toString(); }
                }
                """);

        assertThat(result.references()).isEmpty();
    }

    @Test
    @DisplayName("qualified annotations are collected as code references")
    void collectsQualifiedAnnotations() {
        final ScanResult result = scan("""
                final class A {
                    @org.jetbrains.annotations.NotNull Object value;
                }
                """);

        assertThat(result.references()).extracting(References.Reference::packageName)
                .containsExactly("org.jetbrains.annotations");
    }

    @Test
    @DisplayName("code identifiers exclude names occurring only in imports and JavaDoc")
    void collectsOnlyCodeIdentifiers() {
        final ScanResult result = scan("""
                import java.util.List;
                /** {@link List} */
                final class A { Object value; }
                """);

        assertThat(result.identifiers()).contains("Object").doesNotContain("List");
    }

    /**
     * Collects references and identifier names from one synthetic source declaration.
     *
     * @param declaration source text after the package statement
     * @return collected references and identifier names
     */
    @NotNull
    private ScanResult scan(@NotNull final String declaration) {
        final Repository repository = SyntheticRepository.in(this.directory)
                .module("aether-nodes-core")
                .file("aether-nodes-core/src/main/java/p/A.java", "package p;\n" + declaration)
                .build();
        final List<ScanResult> result = new ArrayList<>();
        JavaSources.forEach(repository, (@NotNull final SourceFile file) -> true,
                (@NotNull final ParsedSource source) -> result.add(
                        new ScanResult(References.collect(source), References.codeIdentifiers(source))));
        assertThat(result).hasSize(1);
        return result.getFirst();
    }

    /**
     * Retains reference values after the callback-scoped compiler trees are no longer inspected.
     *
     * @param references collected references
     * @param identifiers code identifier names
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record ScanResult(@NotNull List<References.Reference> references, @NotNull Set<String> identifiers) {
    }
}
