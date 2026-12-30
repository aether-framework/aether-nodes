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

import com.sun.source.tree.ClassTree;
import com.sun.source.tree.MethodTree;
import com.sun.source.util.TreePathScanner;
import de.splatgames.aether.nodes.architecture.support.Declarations;
import de.splatgames.aether.nodes.architecture.support.Findings;
import de.splatgames.aether.nodes.architecture.support.JavaNames;
import de.splatgames.aether.nodes.architecture.support.JavaSources;
import de.splatgames.aether.nodes.architecture.support.ParsedSource;
import de.splatgames.aether.nodes.architecture.support.Repository;
import de.splatgames.aether.nodes.architecture.support.SourceSet;
import de.splatgames.aether.nodes.architecture.support.SyntheticRepository;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies that a value of the editor API cannot be changed by a call whose result nobody uses.
 *
 * <p>A {@code with} method returns a changed copy. Dropping that copy loses the change without any sign, and only
 * {@code @CheckReturnValue} makes tools report it.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class ChangedCopyTest {

    /**
     * Module whose published types follow the rule.
     */
    @NotNull
    private static final String MODULE = "aether-nodes-ide";

    @Test
    @DisplayName("every published with method of the editor API marks its result as needed")
    void copiesAreChecked() {
        assertThat(scan(Repository.current())).isEmpty();
    }

    @Test
    @DisplayName("an unmarked with method is found, a marked, a hidden and a foreign one is not")
    void findsUnmarkedCopies(@TempDir @NotNull final Path directory) {
        final Repository repository = SyntheticRepository.in(directory).module(MODULE)
                .file(MODULE + "/src/main/java/a/Value.java", """
                        package a;
                        public final class Value {
                            public Value withSize(final int size) { return this; }
                            @CheckReturnValue public Value withName(final String name) { return this; }
                            @org.jetbrains.annotations.CheckReturnValue \
                            public Value withKind(final int kind) { return this; }
                            Value withSecret(final int secret) { return this; }
                            public Other within(final int size) { return null; }
                        }
                        """)
                .build();

        assertThat(scan(repository)).singleElement().asString().contains("Value.java", "withSize");
    }

    /**
     * Finds published methods that return a changed copy of their own type without the marker.
     *
     * @param repository repository to scan
     * @return sorted findings
     */
    @NotNull
    private static List<String> scan(@NotNull final Repository repository) {
        final Findings findings = Findings.create();
        JavaSources.forEach(repository, file -> file.set() == SourceSet.MAIN && file.module().equals(MODULE),
                source -> new CopyScanner(source, findings).scan(source.unit(), null));
        return findings.list();
    }

    /**
     * Visits the methods of one source.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private static final class CopyScanner extends TreePathScanner<Void, Void> {

        /**
         * Source under inspection.
         */
        @NotNull
        private final ParsedSource source;

        /**
         * Receiver of the findings.
         */
        @NotNull
        private final Findings findings;

        /**
         * Creates a scanner for one source.
         *
         * @param source source to inspect
         * @param findings receiver of the findings
         */
        private CopyScanner(@NotNull final ParsedSource source, @NotNull final Findings findings) {
            this.source = source;
            this.findings = findings;
        }

        /**
         * Checks one method and goes on with its body.
         *
         * @param method method declaration
         * @param ignored unused argument
         * @return {@code null}
         */
        @Nullable
        @Override
        public Void visitMethod(@NotNull final MethodTree method, @Nullable final Void ignored) {
            if (method.getName().toString().matches("with[A-Z].*")
                    && this.getCurrentPath().getParentPath().getLeaf() instanceof final ClassTree type
                    && method.getReturnType() != null
                    && method.getReturnType().toString().endsWith(type.getSimpleName().toString())
                    && Declarations.isPublished(this.getCurrentPath())
                    && method.getModifiers().getAnnotations().stream()
                    .map(annotation -> JavaNames.qualifiedName(annotation.getAnnotationType()))
                    .noneMatch(name -> name != null && JavaNames.simpleName(name).equals("CheckReturnValue"))) {
                this.findings.add(this.source, method, type.getSimpleName() + "." + method.getName()
                        + " returns a changed copy without @CheckReturnValue");
            }
            return super.visitMethod(method, ignored);
        }
    }
}
