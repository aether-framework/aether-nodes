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

package de.splatgames.aether.nodes.preprocess.text;

import de.splatgames.aether.nodes.preprocess.text.internal.TextNames;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.List;

/**
 * Defines line-oriented directive recognition and optional opaque regions.
 *
 * <p>A line-start syntax skips only space and tab before its prefix. A column-zero syntax requires the prefix at the
 * physical line start. In both forms, a directive name must immediately follow the prefix and match
 * {@code [A-Za-z_][A-Za-z0-9_]*}. Opaque regions suppress directive recognition but not substitution. Region starts are
 * selected by earliest offset and then declaration order; the matching close of that selected region ends it.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=textDirectiveSyntax :
 * final TextDirectiveSyntax syntax = TextDirectiveSyntax.lineStart("@")
 *         .withOpaqueRegion("/" + "*", "*" + "/");
 * return syntax;
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Thread safety</h2>
 * Instances and their returned region lists are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see TextPreprocessor.Builder#directives(TextDirectiveSyntax)
 */
public final class TextDirectiveSyntax {

    /**
     * Stores the exact directive introducer.
     */
    @NotNull
    private final String prefix;

    /**
     * Records whether the introducer must occur at column zero.
     */
    private final boolean columnZero;

    /**
     * Stores opaque regions in declaration order.
     */
    @NotNull
    private final List<OpaqueRegion> opaqueRegions;

    /**
     * Creates an immutable validated syntax.
     *
     * @param prefix the exact directive introducer
     * @param columnZero whether leading horizontal space is forbidden
     * @param opaqueRegions the immutable declaration-ordered region list
     */
    private TextDirectiveSyntax(@NotNull final String prefix,
            final boolean columnZero,
            @NotNull final List<OpaqueRegion> opaqueRegions) {
        this.prefix = prefix;
        this.columnZero = columnZero;
        this.opaqueRegions = opaqueRegions;
    }

    /**
     * Creates syntax that accepts the prefix after optional spaces and tabs.
     *
     * @param prefix the non-empty, single-line directive introducer
     * @return a new syntax without opaque regions
     * @throws NullPointerException if {@code prefix} is {@code null}
     * @throws IllegalArgumentException if the prefix is invalid or starts with space or tab
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public static TextDirectiveSyntax lineStart(@NotNull final String prefix) {
        return create(prefix, false);
    }

    /**
     * Creates syntax that accepts the prefix only at physical column zero.
     *
     * @param prefix the non-empty, single-line directive introducer
     * @return a new syntax without opaque regions
     * @throws NullPointerException if {@code prefix} is {@code null}
     * @throws IllegalArgumentException if the prefix is invalid or starts with space or tab
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public static TextDirectiveSyntax columnZero(@NotNull final String prefix) {
        return create(prefix, true);
    }

    /**
     * Returns an independent syntax with one opaque region appended.
     *
     * <p>Duplicate pairs are accepted and harmless. Existing declaration order is retained.
     *
     * @param open the non-empty, single-line opening delimiter
     * @param close the non-empty, single-line closing delimiter
     * @return a new syntax with the appended region
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if a delimiter contains a line terminator or unpaired surrogate
     */
    @NotNull
    @Contract(value = "_, _ -> new", pure = true)
    public TextDirectiveSyntax withOpaqueRegion(@NotNull final String open, @NotNull final String close) {
        final OpaqueRegion region = new OpaqueRegion(open, close);
        final ArrayList<OpaqueRegion> regions = new ArrayList<>(this.opaqueRegions.size() + 1);
        regions.addAll(this.opaqueRegions);
        regions.add(region);
        return new TextDirectiveSyntax(this.prefix, this.columnZero, List.copyOf(regions));
    }

    /**
     * Returns the exact directive introducer.
     *
     * @return the validated non-empty prefix
     */
    @NotNull
    @Contract(pure = true)
    public String prefix() {
        return this.prefix;
    }

    /**
     * Reports whether the prefix is restricted to physical column zero.
     *
     * @return {@code true} for {@link #columnZero(String)}, otherwise {@code false}
     */
    @Contract(pure = true)
    public boolean isColumnZero() {
        return this.columnZero;
    }

    /**
     * Returns opaque regions in declaration order.
     *
     * @return the immutable region list
     */
    @NotNull
    @Contract(pure = true)
    public @Unmodifiable List<OpaqueRegion> opaqueRegions() {
        return this.opaqueRegions;
    }

    /**
     * Compares the prefix, column rule, and declaration-ordered regions.
     *
     * @param other the candidate value
     * @return {@code true} when every syntax component is equal
     */
    @Override
    public boolean equals(@Nullable final Object other) {
        return other instanceof TextDirectiveSyntax syntax
                && this.columnZero == syntax.columnZero
                && this.prefix.equals(syntax.prefix)
                && this.opaqueRegions.equals(syntax.opaqueRegions);
    }

    /**
     * Hashes every syntax component, including the column rule.
     *
     * @return a deterministic structural hash
     */
    @Override
    public int hashCode() {
        int result = this.prefix.hashCode();
        result = 31 * result + Boolean.hashCode(this.columnZero);
        return 31 * result + this.opaqueRegions.hashCode();
    }

    /**
     * Returns a bounded syntax summary without dumping configured delimiters.
     *
     * @return the prefix length, column rule, and opaque-region count
     */
    @NotNull
    @Override
    public String toString() {
        return "TextDirectiveSyntax[prefix=" + this.prefix.length() + " chars, columnZero=" + this.columnZero
                + ", opaqueRegions=" + this.opaqueRegions.size() + ']';
    }

    /**
     * Validates a prefix and constructs an empty-region syntax.
     *
     * @param prefix the proposed directive prefix
     * @param columnZero whether leading horizontal space is forbidden
     * @return a new syntax
     * @throws NullPointerException if {@code prefix} is {@code null}
     * @throws IllegalArgumentException if the prefix violates the syntax contract
     */
    @NotNull
    private static TextDirectiveSyntax create(@NotNull final String prefix, final boolean columnZero) {
        final String checked = TextNames.requireSyntaxString("prefix", prefix);
        if (TextNames.isHorizontalSpace(checked.charAt(0))) {
            throw new IllegalArgumentException("prefix must not start with space or tab");
        }
        return new TextDirectiveSyntax(checked, columnZero, List.of());
    }

    /**
     * Describes one exact opaque-region delimiter pair.
     *
     * <p>Both delimiters are non-empty, contain no line terminator, and contain only paired surrogate code units.
     * Instances are immutable and thread-safe.
     *
     * @param open the opening delimiter
     * @param close the closing delimiter
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record OpaqueRegion(@NotNull String open, @NotNull String close) {

        /**
         * Validates both syntax strings.
         *
         * @throws NullPointerException if a component is {@code null}
         * @throws IllegalArgumentException if a component is empty, contains a line terminator, or has an unpaired
         *         surrogate
         */
        @SuppressWarnings("RequireJavadocComplete")
        public OpaqueRegion {
            TextNames.requireSyntaxString("open", open);
            TextNames.requireSyntaxString("close", close);
        }

        /**
         * Returns a bounded delimiter summary.
         *
         * @return the two delimiter lengths
         */
        @NotNull
        @Override
        public String toString() {
            return "OpaqueRegion[open=" + this.open.length() + " chars, close=" + this.close.length() + " chars]";
        }
    }
}
