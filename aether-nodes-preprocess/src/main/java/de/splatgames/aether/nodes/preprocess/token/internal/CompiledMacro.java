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

package de.splatgames.aether.nodes.preprocess.token.internal;

import de.splatgames.aether.nodes.kind.SyntaxKind;
import de.splatgames.aether.nodes.source.hygiene.HygieneMode;
import de.splatgames.aether.nodes.preprocess.token.MacroDefinition;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.Span;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;
import java.util.Objects;

/**
 * Holds a session-local, validated replacement-list program for one declarative macro.
 *
 * <p>Only significant source tokens have body entries. Items refer to those entries by ordinal and encode parameter,
 * paste, stringize and optional-group operations. Optional groups may contain one non-nested item list.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class CompiledMacro {

    /**
     * Identifies the declarative macro shape.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public enum Kind {
        /**
         * Object-like replacement.
         */
        OBJECT_MACRO,
        /**
         * Parenthesized function-like replacement.
         */
        FUNCTION_MACRO
    }

    /**
     * Identifies one replacement-list operation.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public enum ItemKind {
        /**
         * Literal body token.
         */
        TOKEN,
        /**
         * Macro parameter reference.
         */
        PARAMETER,
        /**
         * Token-paste operator.
         */
        PASTE,
        /**
         * Stringized parameter reference.
         */
        STRINGIZE,
        /**
         * Optional variadic group.
         */
        GROUP,
        /**
         * Stringized optional variadic group.
         */
        STRINGIZE_GROUP
    }

    /**
     * Original immutable definition.
     */
    @NotNull private final MacroDefinition definition;
    /**
     * Compiled macro shape.
     */
    @NotNull private final Kind kind;
    /**
     * Stable session-local source sequence.
     */
    private final int sequence;
    /**
     * Usable definition span, or {@code null}.
     */
    @Nullable private final Span definitionSpan;
    /**
     * Significant replacement-list tokens.
     */
    @NotNull private final List<BodyToken> body;
    /**
     * Top-level replacement-list program.
     */
    @NotNull private final List<Item> items;
    /**
     * Named parameter count.
     */
    private final int namedParameters;
    /**
     * Whether an additional variadic parameter exists.
     */
    private final boolean variadic;
    /**
     * Parameter pre-expansion requirements.
     */
    @NotNull private final boolean[] needsExpanded;
    /**
     * Required pre-expansions in deterministic first-use order.
     */
    @NotNull private final int[] expandOrder;

    /**
     * Creates a compiled replacement-list program.
     *
     * @param definition original immutable definition
     * @param kind declarative macro shape
     * @param sequence stable session-local source sequence
     * @param definitionSpan usable definition span, or {@code null}
     * @param body significant body tokens
     * @param items top-level replacement-list program
     * @param namedParameters named parameter count
     * @param variadic whether an additional variadic parameter exists
     * @param needsExpanded parameter pre-expansion requirements
     * @param expandOrder pre-expansion order
     * @throws NullPointerException if a reference argument is {@code null}
     */
    CompiledMacro(@NotNull final MacroDefinition definition,
            @NotNull final Kind kind,
            final int sequence,
            @Nullable final Span definitionSpan,
            @NotNull final List<BodyToken> body,
            @NotNull final List<Item> items,
            final int namedParameters,
            final boolean variadic,
            @NotNull final boolean[] needsExpanded,
            @NotNull final int[] expandOrder) {
        this.definition = Objects.requireNonNull(definition, "definition");
        this.kind = Objects.requireNonNull(kind, "kind");
        this.sequence = sequence;
        this.definitionSpan = definitionSpan;
        this.body = List.copyOf(Objects.requireNonNull(body, "body"));
        this.items = List.copyOf(Objects.requireNonNull(items, "items"));
        this.namedParameters = namedParameters;
        this.variadic = variadic;
        this.needsExpanded = Objects.requireNonNull(needsExpanded, "needsExpanded").clone();
        this.expandOrder = Objects.requireNonNull(expandOrder, "expandOrder").clone();
    }

    /**
     * Returns the original immutable definition.
     *
     * @return original definition
     */
    @NotNull
    public MacroDefinition definition() {
        return this.definition;
    }

    /**
     * Returns the declarative macro shape.
     *
     * @return macro shape
     */
    @NotNull
    public Kind kind() {
        return this.kind;
    }

    /**
     * Returns the stable session-local source sequence.
     *
     * @return source sequence
     */
    public int sequence() {
        return this.sequence;
    }

    /**
     * Returns the usable definition span.
     *
     * @return usable definition span, or {@code null}
     */
    @Nullable
    public Span definitionSpan() {
        return this.definitionSpan;
    }

    /**
     * Returns the significant replacement-list tokens.
     *
     * @return replacement-list tokens
     */
    @NotNull
    public @Unmodifiable List<BodyToken> body() {
        return this.body;
    }

    /**
     * Returns the top-level replacement-list program.
     *
     * @return replacement-list program
     */
    @NotNull
    public @Unmodifiable List<Item> items() {
        return this.items;
    }

    /**
     * Returns the number of named parameters.
     *
     * @return named parameter count
     */
    public int namedParameters() {
        return this.namedParameters;
    }

    /**
     * Reports whether an additional variadic parameter exists.
     *
     * @return whether the macro is variadic
     */
    public boolean variadic() {
        return this.variadic;
    }

    /**
     * Returns the total parameter count, including a variadic parameter.
     *
     * @return total parameter count
     */
    public int parameterCount() {
        return this.namedParameters + (this.variadic ? 1 : 0);
    }

    /**
     * Reports whether one parameter must be pre-expanded.
     *
     * @param parameterIndex zero-based parameter index
     * @return {@code true} when substitution needs its expanded form
     * @throws IndexOutOfBoundsException if the parameter index is invalid
     */
    public boolean needsExpanded(final int parameterIndex) {
        Objects.checkIndex(parameterIndex, this.needsExpanded.length);
        return this.needsExpanded[parameterIndex];
    }

    /**
     * Returns the deterministic parameter pre-expansion order.
     *
     * @return a defensive copy of parameter indices
     */
    @NotNull
    public int[] expandOrder() {
        return this.expandOrder.clone();
    }

    /**
     * Returns the definition's hygiene mode.
     *
     * @return configured hygiene mode
     */
    @NotNull
    public HygieneMode hygiene() {
        return this.definition.hygiene();
    }

    /**
     * Describes one significant replacement-list token and its authoritative spelling.
     *
     * @param kind syntax kind
     * @param text exact token spelling
     * @param flags retained lexer flags
     * @param spaceBefore whether a separating gap precedes this token
     * @param spellingUnit live spelling unit
     * @param spellingStart spelling start offset
     * @param spellingEnd spelling end offset
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record BodyToken(@NotNull SyntaxKind kind,
            @NotNull String text,
            int flags,
            boolean spaceBefore,
            @NotNull SourceUnit spellingUnit,
            int spellingStart,
            int spellingEnd) {

        /**
         * Validates immutable body-token data.
         *
         * @throws NullPointerException if a reference component is {@code null}
         * @throws IndexOutOfBoundsException if spelling coordinates are invalid
         */
        @SuppressWarnings("RequireJavadocComplete")
        public BodyToken {
            Objects.requireNonNull(kind, "kind");
            Objects.requireNonNull(text, "text");
            Objects.requireNonNull(spellingUnit, "spellingUnit");
            spellingUnit.span(spellingStart, spellingEnd);
        }

        /**
         * Returns the authoritative spelling span.
         *
         * @return a live source span
         */
        @NotNull
        public Span spellingSpan() {
            return this.spellingUnit.span(this.spellingStart, this.spellingEnd);
        }
    }

    /**
     * Describes one compiled replacement-list operation.
     *
     * @param kind operation kind
     * @param bodyIndex significant body-token ordinal associated with the operation
     * @param parameterIndex parameter index for parameter operations, otherwise {@code -1}
     * @param groupItems non-nested group contents for group operations, otherwise an empty list
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Item(@NotNull ItemKind kind,
            int bodyIndex,
            int parameterIndex,
            @NotNull @Unmodifiable List<Item> groupItems) {

        /**
         * Validates immutable operation data.
         *
         * @throws NullPointerException if a reference component is {@code null}
         * @throws IllegalArgumentException if group contents disagree with the operation kind
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Item {
            Objects.requireNonNull(kind, "kind");
            groupItems = List.copyOf(Objects.requireNonNull(groupItems, "groupItems"));
            final boolean group = kind == ItemKind.GROUP || kind == ItemKind.STRINGIZE_GROUP;
            if (!group && !groupItems.isEmpty()) {
                throw new IllegalArgumentException("only group items may contain a nested item list");
            }
        }

        /**
         * Creates a non-group operation.
         *
         * @param kind operation kind
         * @param bodyIndex associated body-token ordinal
         * @param parameterIndex parameter index, or {@code -1}
         * @return one immutable operation
         */
        @NotNull
        static Item simple(@NotNull final ItemKind kind, final int bodyIndex, final int parameterIndex) {
            return new Item(kind, bodyIndex, parameterIndex, List.of());
        }

        /**
         * Creates an optional-group operation.
         *
         * @param kind {@link ItemKind#GROUP} or {@link ItemKind#STRINGIZE_GROUP}
         * @param bodyIndex optional-name body-token ordinal
         * @param groupItems compiled contents
         * @return one immutable operation
         */
        @NotNull
        static Item group(@NotNull final ItemKind kind, final int bodyIndex,
                          @NotNull final List<Item> groupItems) {
            return new Item(kind, bodyIndex, -1, groupItems);
        }
    }
}
