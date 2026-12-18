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

package de.splatgames.aether.nodes.syntax.anchor;

import de.splatgames.aether.nodes.kind.SyntaxKind;
import de.splatgames.aether.nodes.tree.internal.StringEscapes;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Objects;

/**
 * Identifies one syntax item by its path through enclosing items.
 *
 * <h2>Structure</h2>
 * Each step consists of a kind, an optional stable name and a zero-based disambiguator among earlier items with the
 * same kind and name in the same enclosing item. {@link #parent()} shares the enclosing path rather than copying it,
 * so all ids in one map require space proportional to the number of items. Kinds retain registry identity: ids whose
 * otherwise equal kinds come from different registries do not compare equal.
 *
 * <h2>Rendering</h2>
 * {@link #toString()} renders outermost steps first, separated by {@code /}. A simple non-empty name containing only
 * ASCII letters, digits, underscores, dots and hyphens is bare after {@code :}; every other non-null name is quoted and
 * escaped. A zero disambiguator is omitted, while later occurrences add {@code #1}, {@code #2} and so on. The rendering
 * is intended for logs and diagnostics and has no parser or persistence contract.
 *
 * <h2>Performance and thread safety</h2>
 * Equality and rendering walk the path iteratively, so deeply nested ids do not consume call-stack depth. The
 * deterministic hash is computed when an id is created and returned in constant time. Instances are immutable and
 * thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see AnchorMap
 * @see AnchorPolicy
 */
@ApiStatus.Experimental
public final class AnchorId {

    /**
     * Id of the innermost enclosing item, or {@code null} for a top-level item.
     */
    @Nullable
    private final AnchorId parent;

    /**
     * Kind of the item designated by the final path step.
     */
    @NotNull
    private final SyntaxKind kind;

    /**
     * Stable name of the final path step, or {@code null} for a positional item.
     */
    @Nullable
    private final String name;

    /**
     * Zero-based occurrence among equal kind-and-name items in one scope.
     */
    private final int disambiguator;

    /**
     * Deterministic structural hash cached for constant-time map lookup.
     */
    private final int hash;

    /**
     * Creates one validated path step while sharing its parent prefix.
     *
     * @param parent the enclosing item id, or {@code null} for a top-level item
     * @param kind the item kind
     * @param name the stable item name, or {@code null} for a positional item
     * @param disambiguator the zero-based same-name occurrence
     * @throws NullPointerException if {@code kind} is {@code null}
     * @throws IllegalArgumentException if {@code disambiguator} is negative
     */
    AnchorId(@Nullable final AnchorId parent, @NotNull final SyntaxKind kind,
             @Nullable final String name, final int disambiguator) {
        this.parent = parent;
        this.kind = Objects.requireNonNull(kind, "kind");
        this.name = name;
        if (disambiguator < 0) {
            throw new IllegalArgumentException("disambiguator must be non-negative: " + disambiguator);
        }
        this.disambiguator = disambiguator;
        this.hash = 31 * (parent == null ? 0 : parent.hash)
                + (31 * (31 * this.kind.id() + Objects.hashCode(name)) + disambiguator);
    }

    /**
     * Returns the id of the innermost enclosing item.
     *
     * @return the enclosing item id, or {@code null} for a top-level item
     */
    @Nullable
    @Contract(pure = true)
    public AnchorId parent() {
        return this.parent;
    }

    /**
     * Returns the item kind recorded by the final path step.
     *
     * @return the registry-owned item kind
     */
    @NotNull
    @Contract(pure = true)
    public SyntaxKind kind() {
        return this.kind;
    }

    /**
     * Returns the stable item name recorded by the final path step.
     *
     * @return the stable name, or {@code null} for a positional item
     */
    @Nullable
    @Contract(pure = true)
    public String name() {
        return this.name;
    }

    /**
     * Returns the occurrence among earlier items with the same kind and name in one scope.
     *
     * @return the zero-based same-name occurrence
     */
    @Contract(pure = true)
    public @Range(from = 0, to = Integer.MAX_VALUE) int disambiguator() {
        return this.disambiguator;
    }

    /**
     * Compares every path step without recursive calls.
     *
     * @param object the candidate id
     * @return {@code true} when both complete paths have equal kind identities, names and disambiguators
     */
    @Override
    public boolean equals(@Nullable final Object object) {
        if (this == object) {
            return true;
        }
        if (!(object instanceof AnchorId other) || this.hash != other.hash) {
            return false;
        }
        AnchorId left = this;
        AnchorId right = other;
        while (left != null && right != null) {
            if (!left.kind.equals(right.kind)
                    || !Objects.equals(left.name, right.name)
                    || left.disambiguator != right.disambiguator) {
                return false;
            }
            left = left.parent;
            right = right.parent;
        }
        return left == null && right == null;
    }

    /**
     * Returns the cached deterministic structural hash.
     *
     * @return the hash derived from every path step
     */
    @Override
    public int hashCode() {
        return this.hash;
    }

    /**
     * Renders the complete path in a deterministic, printable form.
     *
     * <p>The operation is iterative and linear in the number and rendered length of this id's steps. The result is not
     * a round-trip representation and is not accepted as input by the API.
     *
     * @return the outermost-first path rendering
     */
    @NotNull
    @Override
    public String toString() {
        final Deque<AnchorId> steps = new ArrayDeque<>();
        AnchorId cursor = this;
        while (cursor != null) {
            steps.push(cursor);
            cursor = cursor.parent;
        }
        final StringBuilder result = new StringBuilder();
        while (!steps.isEmpty()) {
            final AnchorId step = steps.pop();
            if (!result.isEmpty()) {
                result.append('/');
            }
            result.append(step.kind.name());
            if (step.name != null) {
                result.append(':');
                if (isBareName(step.name)) {
                    result.append(step.name);
                } else {
                    StringEscapes.appendQuoted(result, step.name);
                }
            }
            if (step.disambiguator != 0) {
                result.append('#').append(step.disambiguator);
            }
        }
        return result.toString();
    }

    /**
     * Reports whether a name can be rendered without quoting or escaping.
     *
     * @param value the non-null name to inspect
     * @return {@code true} for a non-empty sequence of ASCII letters, digits, underscores, dots and hyphens
     */
    @Contract(pure = true)
    private static boolean isBareName(@NotNull final String value) {
        if (value.isEmpty()) {
            return false;
        }
        for (int index = 0; index < value.length(); index++) {
            final char unit = value.charAt(index);
            if (!((unit >= 'A' && unit <= 'Z')
                    || (unit >= 'a' && unit <= 'z')
                    || (unit >= '0' && unit <= '9')
                    || unit == '_'
                    || unit == '.'
                    || unit == '-')) {
                return false;
            }
        }
        return true;
    }
}
