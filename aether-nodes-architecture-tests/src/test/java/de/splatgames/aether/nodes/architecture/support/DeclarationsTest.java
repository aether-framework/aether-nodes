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

import com.sun.source.tree.ClassTree;
import com.sun.source.tree.MethodTree;
import com.sun.source.tree.Tree;
import com.sun.source.tree.VariableTree;
import com.sun.source.util.TreePath;
import com.sun.source.util.TreePathScanner;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies declaration descriptions and source-level publication visibility.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class DeclarationsTest {

    /**
     * Test-owned repository directory.
     */
    @TempDir
    @NotNull
    Path directory;

    @Test
    @DisplayName("publication follows enclosing type visibility and implicit interface members")
    void classifiesPublishedDeclarations() {
        final Map<String, Boolean> declarations = scan("""
                public class Outer {
                    protected static class Nested { }
                    public void api() { }
                    private void hidden() { }
                    public interface Contract {
                        Object value();
                        private void internal() { }
                    }
                }
                class Hidden { public class Nested { } }
                """);

        assertThat(declarations)
                .containsEntry("Outer/type Outer", true)
                .containsEntry("Outer.Nested/type Nested", true)
                .containsEntry("Outer/method api", true)
                .containsEntry("Outer/method hidden", false)
                .containsEntry("Outer.Contract/method value", true)
                .containsEntry("Outer.Contract/method internal", false)
                .containsEntry("Hidden.Nested/type Nested", false);
    }

    @Test
    @DisplayName("enum constants, record components and enum constructors receive stable descriptions")
    void describesSpecialMembers() {
        final Map<String, Boolean> declarations = scan("""
                public enum E { A; E() { } }
                public record R(int x) { }
                """);

        assertThat(declarations)
                .containsEntry("E/enum constant A", true)
                .containsEntry("E/constructor E", false)
                .containsEntry("R/record component x", true);
    }

    @Test
    @DisplayName("local, anonymous and enum-constant-body declarations are not member declarations")
    void excludesNonMemberDeclarations() {
        final Map<String, Boolean> declarations = scan("""
                public enum E {
                    A { void overrideOnly() { } };
                    public void api() {
                        class Local { void localMethod() { } }
                        Runnable anonymous = new Runnable() { @Override public void run() { } };
                    }
                }
                """);

        assertThat(declarations).containsExactlyInAnyOrderEntriesOf(Map.of(
                "E/type E", true,
                "E/enum constant A", true,
                "E/method api", true));
    }

    @Test
    @DisplayName("qualified type names contain package and outer names")
    void buildsQualifiedTypeNames() {
        final Map<String, Boolean> declarations = scan("""
                public class Outer { public class Inner { } }
                """);

        assertThat(declarations).containsKeys("Outer/type Outer", "Outer.Inner/type Inner");
    }

    /**
     * Scans declaration visibility for one synthetic source body.
     *
     * @param declaration source declarations after the package statement
     * @return declaration descriptions mapped to publication status
     */
    @NotNull
    private Map<String, Boolean> scan(@NotNull final String declaration) {
        final Repository repository = SyntheticRepository.in(this.directory)
                .module("aether-nodes-core")
                .file("aether-nodes-core/src/main/java/p/Outer.java", "package p;\n" + declaration)
                .build();
        final Map<String, Boolean> result = new LinkedHashMap<>();
        JavaSources.forEach(repository, (@NotNull final SourceFile file) -> true,
                (@NotNull final ParsedSource source) -> new TreePathScanner<Void, Void>() {
                    /* Records each member/top-level type and its direct members. */
                    @Override
                    @Nullable
                    public Void visitClass(@NotNull final ClassTree node, @Nullable final Void unused) {
                        final TreePath path = this.getCurrentPath();
                        if (Declarations.isMemberOrTopLevel(path)) {
                            final String typeName = Declarations.qualifiedTypeName(path, "")
                                    .replaceFirst("^\\.", "");
                            result.put(typeName + "/" + Declarations.describe(node, node),
                                    Declarations.isPublished(path));
                            for (final Tree member : node.getMembers()) {
                                if (member instanceof MethodTree || member instanceof VariableTree) {
                                    result.put(typeName + "/" + Declarations.describe(member, node),
                                            Declarations.isPublished(new TreePath(path, member)));
                                }
                            }
                        }
                        return super.visitClass(node, unused);
                    }
                }.scan(source.unit(), null));
        return Map.copyOf(result);
    }
}
