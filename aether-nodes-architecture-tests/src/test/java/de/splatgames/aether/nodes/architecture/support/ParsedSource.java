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

import com.sun.source.doctree.DocCommentTree;
import com.sun.source.doctree.DocTree;
import com.sun.source.tree.ClassTree;
import com.sun.source.tree.CompilationUnitTree;
import com.sun.source.tree.ExpressionTree;
import com.sun.source.tree.Tree;
import com.sun.source.util.DocSourcePositions;
import com.sun.source.util.DocTrees;
import com.sun.source.util.TreePath;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import javax.tools.Diagnostic;
import java.util.Objects;

/**
 * Couples one parsed compilation unit with source metadata and JavaDoc services.
 *
 * <p>The compiler owns the underlying trees. A value remains valid only during the
 * {@link JavaSources#forEach(Repository, java.util.function.Predicate, java.util.function.Consumer)} callback that
 * supplied it. Instances are confined to that callback thread.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class ParsedSource {

    /**
     * Repository source metadata.
     */
    private final SourceFile file;

    /**
     * Parsed compilation unit.
     */
    private final CompilationUnitTree unit;

    /**
     * JavaDoc tree service tied to the current compiler task.
     */
    private final DocTrees docTrees;

    /**
     * Creates a callback-scoped parsed source.
     *
     * @param file repository source metadata
     * @param unit parsed compilation unit
     * @param docTrees JavaDoc service for the compiler task
     */
    ParsedSource(@NotNull final SourceFile file, @NotNull final CompilationUnitTree unit,
                 @NotNull final DocTrees docTrees) {
        this.file = Objects.requireNonNull(file, "file");
        this.unit = Objects.requireNonNull(unit, "unit");
        this.docTrees = Objects.requireNonNull(docTrees, "docTrees");
    }

    /**
     * Returns repository metadata for the parsed source.
     *
     * @return source metadata
     */
    @NotNull
    public SourceFile file() {
        return this.file;
    }

    /**
     * Returns the parsed compilation unit.
     *
     * @return compiler syntax tree
     */
    @NotNull
    public CompilationUnitTree unit() {
        return this.unit;
    }

    /**
     * Returns JavaDoc services associated with the parser task.
     *
     * @return task-scoped JavaDoc service
     */
    @NotNull
    public DocTrees docTrees() {
        return this.docTrees;
    }

    /**
     * Returns the declared package name.
     *
     * @return dotted package name, or the empty string for the unnamed package
     */
    @NotNull
    public String packageName() {
        final ExpressionTree packageTree = this.unit.getPackageName();
        if (packageTree == null) {
            return "";
        }
        final String name = JavaNames.qualifiedName(packageTree);
        return name == null ? "" : name;
    }

    /**
     * Returns the one-based line containing the start of a syntax tree.
     *
     * @param tree syntax tree in this compilation unit
     * @return one-based line, or {@code 0} when the compiler reports no position
     * @throws NullPointerException if {@code tree} is {@code null}
     */
    public long line(@NotNull final Tree tree) {
        Objects.requireNonNull(tree, "tree");
        final long position = this.docTrees.getSourcePositions().getStartPosition(this.unit, tree);
        return position == Diagnostic.NOPOS ? 0 : this.unit.getLineMap().getLineNumber(position);
    }

    /**
     * Returns the one-based line containing the start of a JavaDoc tree.
     *
     * @param comment enclosing JavaDoc comment
     * @param tree JavaDoc tree within the comment
     * @return one-based line, or {@code 0} when the compiler reports no position
     * @throws NullPointerException if either parameter is {@code null}
     */
    public long line(@NotNull final DocCommentTree comment, @NotNull final DocTree tree) {
        Objects.requireNonNull(comment, "comment");
        Objects.requireNonNull(tree, "tree");
        final DocSourcePositions positions = this.docTrees.getSourcePositions();
        final long position = positions.getStartPosition(this.unit, comment, tree);
        return position == Diagnostic.NOPOS ? 0 : this.unit.getLineMap().getLineNumber(position);
    }

    /**
     * Returns the JavaDoc comment attached to a declaration path.
     *
     * @param path declaration or package path
     * @return attached comment, or {@code null} when absent
     * @throws NullPointerException if {@code path} is {@code null}
     */
    @Nullable
    public DocCommentTree docComment(@NotNull final TreePath path) {
        Objects.requireNonNull(path, "path");
        return this.docTrees.getDocCommentTree(path);
    }

    /**
     * Returns the qualified name of the first top-level type.
     *
     * @return qualified type name, or the empty string when the unit declares no top-level type
     */
    @NotNull
    public String topLevelTypeName() {
        for (final Tree declaration : this.unit.getTypeDecls()) {
            if (declaration instanceof final ClassTree type) {
                final String simple = type.getSimpleName().toString();
                final String packageName = this.packageName();
                return packageName.isEmpty() ? simple : packageName + "." + simple;
            }
        }
        return "";
    }
}
