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

package de.splatgames.aether.nodes.ide.structure;

import de.splatgames.aether.nodes.source.text.TextRange;
import org.jetbrains.annotations.CheckReturnValue;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.Debug;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Describes one named document element and its nested children.
 *
 * <p>The selection range identifies the name and must lie within the complete symbol range. Every child range must also
 * lie within the parent range. Equality and hashing walk nested symbols without recursion, so deeply nested language
 * structures remain safe on small thread stacks.
 *
 * <h2>Thread safety</h2>
 * Instances are immutable and thread-safe. Builders are mutable and confined to one thread.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see SymbolProvider
 */
@Debug.Renderer(text = "toString()", childrenArray = "children().toArray()", hasChildren = "!children().isEmpty()")
public final class DocumentSymbol {

    /**
     * Non-blank display name.
     */
    @NotNull
    private final String name;

    /**
     * Optional display detail.
     */
    @Nullable
    private final String detail;

    /**
     * Stable symbol category.
     */
    @NotNull
    private final SymbolKind kind;

    /**
     * Whether the declaration is deprecated.
     */
    private final boolean deprecated;

    /**
     * Complete source range.
     */
    @NotNull
    private final TextRange range;

    /**
     * Name selection range contained by the complete range.
     */
    @NotNull
    private final TextRange selectionRange;

    /**
     * Immutable children in document order.
     */
    @NotNull
    private final List<DocumentSymbol> children;

    /**
     * Cached deterministic structural hash.
     */
    private final int hashCode;

    /**
     * Captures one validated builder snapshot and computes its cached hash.
     *
     * @param builder the validated builder state
     */
    private DocumentSymbol(@NotNull final Builder builder) {
        this.name = builder.name;
        this.detail = builder.detail;
        this.kind = builder.kind;
        this.deprecated = builder.deprecated;
        this.range = builder.range;
        this.selectionRange = builder.selectionRange;
        this.children = List.copyOf(builder.children);

        int hash = 1;
        hash = 31 * hash + this.name.hashCode();
        hash = 31 * hash + (this.detail == null ? 0 : this.detail.hashCode());
        hash = 31 * hash + this.kind.ordinal();
        hash = 31 * hash + (this.deprecated ? 1231 : 1237);
        hash = 31 * hash + (31 * this.range.start() + this.range.end());
        hash = 31 * hash + (31 * this.selectionRange.start() + this.selectionRange.end());
        for (final DocumentSymbol child : this.children) {
            hash = 31 * hash + child.hashCode;
        }
        this.hashCode = hash;
    }

    /**
     * Starts a builder with all required symbol data.
     *
     * @param name the non-blank display name
     * @param kind the symbol category
     * @param range the complete source range
     * @param selectionRange the name selection range
     * @return a new builder with no detail, no deprecation and no children
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code name} is empty or consists only of white space
     */
    @NotNull
    @Contract("_, _, _, _ -> new")
    public static Builder builder(@NotNull final String name, @NotNull final SymbolKind kind,
                                  @NotNull final TextRange range, @NotNull final TextRange selectionRange) {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(range, "range");
        Objects.requireNonNull(selectionRange, "selectionRange");
        if (name.isBlank()) {
            throw new IllegalArgumentException("a symbol name must not be empty or white space");
        }
        return new Builder(name, kind, range, selectionRange);
    }

    /**
     * Returns the non-blank symbol display name.
     *
     * @return the exact name supplied to the builder
     */
    @NotNull
    @Contract(pure = true)
    public String name() {
        return this.name;
    }

    /**
     * Returns optional signature or type detail.
     *
     * @return the configured detail, or {@code null}
     */
    @Nullable
    @Contract(pure = true)
    public String detail() {
        return this.detail;
    }

    /**
     * Returns the symbol category.
     *
     * @return the configured closed-set category
     */
    @NotNull
    @Contract(pure = true)
    public SymbolKind kind() {
        return this.kind;
    }

    /**
     * Reports whether clients should present the symbol as deprecated.
     *
     * @return the configured deprecation flag
     */
    @Contract(pure = true)
    public boolean deprecated() {
        return this.deprecated;
    }

    /**
     * Returns the complete source range represented by the symbol.
     *
     * @return the containing half-open UTF-16 range
     */
    @NotNull
    @Contract(pure = true)
    public TextRange range() {
        return this.range;
    }

    /**
     * Returns the source range that selects the symbol name.
     *
     * @return a range contained by {@link #range()}
     */
    @NotNull
    @Contract(pure = true)
    public TextRange selectionRange() {
        return this.selectionRange;
    }

    /**
     * Returns nested symbols in document order.
     *
     * @return an immutable child list
     */
    @NotNull
    @Unmodifiable
    @Contract(pure = true)
    public List<DocumentSymbol> children() {
        return this.children;
    }

    /**
     * Compares the complete symbol trees iteratively.
     *
     * @param other the candidate value
     * @return {@code true} when all scalar fields and ordered children are equal
     */
    @Override
    @SuppressWarnings("ReferenceEquality")
    public boolean equals(@Nullable final Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof DocumentSymbol rightRoot) || this.hashCode != rightRoot.hashCode) {
            return false;
        }
        final ArrayDeque<DocumentSymbol> leftStack = new ArrayDeque<>();
        final ArrayDeque<DocumentSymbol> rightStack = new ArrayDeque<>();
        leftStack.push(this);
        rightStack.push(rightRoot);
        while (!leftStack.isEmpty()) {
            final DocumentSymbol left = leftStack.pop();
            final DocumentSymbol right = rightStack.pop();
            if (left == right) {
                continue;
            }
            if (left.hashCode != right.hashCode
                    || left.deprecated != right.deprecated
                    || left.kind != right.kind
                    || !left.name.equals(right.name)
                    || !Objects.equals(left.detail, right.detail)
                    || !left.range.equals(right.range)
                    || !left.selectionRange.equals(right.selectionRange)
                    || left.children.size() != right.children.size()) {
                return false;
            }
            for (int index = left.children.size() - 1; index >= 0; index--) {
                leftStack.push(left.children.get(index));
                rightStack.push(right.children.get(index));
            }
        }
        return true;
    }

    /**
     * Returns the cached deterministic structural hash.
     *
     * @return the scalar-and-child hash independent of enum identity
     */
    @Override
    public int hashCode() {
        return this.hashCode;
    }

    /**
     * Returns a bounded one-symbol summary without recursively rendering children.
     *
     * @return the first 64 name units, category, range and child count
     */
    @NotNull
    @Override
    public String toString() {
        final String renderedName = this.name.length() <= 64 ? this.name : this.name.substring(0, 64);
        return "DocumentSymbol[name=" + renderedName + ", kind=" + this.kind + ", range=["
                + this.range.start() + ", " + this.range.end() + "), children=" + this.children.size() + "]";
    }

    /**
     * Builds one immutable document symbol.
     *
     * <p>Repeated scalar configuration replaces the prior value. Child calls append in call order. The builder remains
     * usable after a build and each build captures a separate immutable child list.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public static final class Builder {

        /**
         * Required validated name.
         */
        @NotNull
        private final String name;

        /**
         * Required symbol category.
         */
        @NotNull
        private final SymbolKind kind;

        /**
         * Required complete range.
         */
        @NotNull
        private final TextRange range;

        /**
         * Required selection range.
         */
        @NotNull
        private final TextRange selectionRange;

        /**
         * Optional detail.
         */
        @Nullable
        private String detail;

        /**
         * Optional deprecation flag.
         */
        private boolean deprecated;

        /**
         * Mutable children in append order.
         */
        @NotNull
        private final List<DocumentSymbol> children = new ArrayList<>();

        /**
         * Starts from validated required values.
         *
         * @param name the non-blank symbol name
         * @param kind the symbol category
         * @param range the complete range
         * @param selectionRange the name selection range
         */
        private Builder(@NotNull final String name, @NotNull final SymbolKind kind,
                        @NotNull final TextRange range, @NotNull final TextRange selectionRange) {
            this.name = name;
            this.kind = kind;
            this.range = range;
            this.selectionRange = selectionRange;
        }

        /**
         * Replaces the optional display detail.
         *
         * @param detail the display detail, or {@code null} to clear it
         * @return this builder
         */
        @NotNull
        @Contract(value = "_ -> this", mutates = "this")
        public Builder detail(@Nullable final String detail) {
            this.detail = detail;
            return this;
        }

        /**
         * Replaces the deprecation flag.
         *
         * @param deprecated whether clients should mark the symbol deprecated
         * @return this builder
         */
        @NotNull
        @Contract(value = "_ -> this", mutates = "this")
        public Builder deprecated(final boolean deprecated) {
            this.deprecated = deprecated;
            return this;
        }

        /**
         * Appends one nested symbol.
         *
         * @param child the nested symbol
         * @return this builder
         * @throws NullPointerException if {@code child} is {@code null}
         */
        @NotNull
        @Contract(value = "_ -> this", mutates = "this")
        public Builder child(@NotNull final DocumentSymbol child) {
            this.children.add(Objects.requireNonNull(child, "child"));
            return this;
        }

        /**
         * Appends a snapshot of nested symbols in list order.
         *
         * @param children the child symbols to append
         * @return this builder
         * @throws NullPointerException if the list or an element is {@code null}
         */
        @NotNull
        @Contract(value = "_ -> this", mutates = "this")
        public Builder children(@NotNull final List<DocumentSymbol> children) {
            final List<DocumentSymbol> copy = List.copyOf(Objects.requireNonNull(children, "children"));
            this.children.addAll(copy);
            return this;
        }

        /**
         * Validates containment and captures an immutable symbol.
         *
         * @return a new immutable symbol
         * @throws IllegalArgumentException if the selection range or a child range lies outside the complete range
         */
        @NotNull
        @CheckReturnValue
        @Contract("-> new")
        public DocumentSymbol build() {
            if (!this.range.contains(this.selectionRange)) {
                throw new IllegalArgumentException(
                        "selection range " + this.selectionRange + " is outside symbol range " + this.range);
            }
            for (final DocumentSymbol child : this.children) {
                if (!this.range.contains(child.range)) {
                    throw new IllegalArgumentException(
                            "child range " + child.range + " is outside symbol range " + this.range);
                }
            }
            return new DocumentSymbol(this);
        }
    }
}
