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

package de.splatgames.aether.nodes.ide;

import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.nodes.syntax.SyntaxTree;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Carries one immutable source text and its lossless syntax tree.
 *
 * <p>The value is memoized by {@link IdeQueries#PARSE}, which never backdates results. It intentionally carries neither
 * a source map nor diagnostics. The tree is attached to the file's root unit in the host lineage; after an edit sweeps
 * that unit, the returned tree remains immutable but its unit can no longer be located in that host.
 *
 * <p>Syntax trees use identity equality. Two parsed files are therefore equal only when their texts are equal and they
 * hold the same tree object. Hashing uses text alone so no runtime identity enters a deterministic hash.
 *
 * <h2>Thread safety</h2>
 * Instances are immutable and thread-safe.
 *
 * @param text the exact text covered by the tree
 * @param tree the lossless tree attached to the host's root source unit
 * @author Erik Pförtner
 * @since 0.1.0
 * @see SyntaxProvider
 */
public record ParsedFile(@NotNull SourceText text, @NotNull SyntaxTree tree) {

    /**
     * Validates component presence and lossless text length.
     *
     * @throws NullPointerException if {@code text} or {@code tree} is {@code null}
     * @throws IllegalArgumentException if the tree text length differs from the source text length
     */
    @SuppressWarnings("RequireJavadocComplete")
    public ParsedFile {
        Objects.requireNonNull(text, "text");
        Objects.requireNonNull(tree, "tree");
        if (tree.textLength() != text.length()) {
            throw new IllegalArgumentException("tree text length " + tree.textLength()
                    + " differs from source text length " + text.length());
        }
    }

    /**
     * Compares source text structurally and syntax trees by identity.
     *
     * @param object the value to compare
     * @return {@code true} when the text is equal and the exact same tree is held
     */
    @Override
    @Contract(value = "null -> false", pure = true)
    public boolean equals(@Nullable final Object object) {
        return this == object || (object instanceof ParsedFile other
                && this.text.equals(other.text)
                && this.tree == other.tree);
    }

    /**
     * Hashes only the structural source text to avoid syntax-tree identity hashes.
     *
     * @return the deterministic source-text hash
     */
    @Override
    @Contract(pure = true)
    public int hashCode() {
        return this.text.hashCode();
    }

    /**
     * Returns a bounded summary without rendering source or tree contents.
     *
     * @return the source name and UTF-16 length
     */
    @NotNull
    @Override
    @Contract(pure = true)
    public String toString() {
        return "ParsedFile[" + this.text.name() + ", " + this.text.length() + " chars]";
    }
}
