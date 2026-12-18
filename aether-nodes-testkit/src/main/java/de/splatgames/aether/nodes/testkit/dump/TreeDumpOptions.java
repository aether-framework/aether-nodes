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

package de.splatgames.aether.nodes.testkit.dump;

import de.splatgames.aether.nodes.syntax.TriviaDisplay;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Configures range and trivia presentation for {@link Dumps#tree}.
 *
 * <h2>Defaults and copies</h2>
 * {@link #defaults()} is a shared value with ranges enabled and trivia rendered as sibling lines. Every {@code with*}
 * operation creates a new value, including when the requested setting is unchanged. The boolean trivia form selects
 * only {@link TriviaDisplay#SIBLINGS} or {@link TriviaDisplay#HIDDEN}; callers select
 * {@link TriviaDisplay#ATTACHED} through the enum overload.
 *
 * <!-- @formatter:off -->
 * {@snippet lang=java id=treeWithoutRanges :
 * final TreeDumpOptions options = TreeDumpOptions.defaults()
 *         .withRanges(false)
 *         .withTrivia(false);
 * return Dumps.tree(tree, options);
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Equality and thread safety</h2>
 * Equality and hashing include both settings. Hashes use the trivia ordinal rather than enum identity and are stable
 * across JVM runs. Instances are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see TriviaDisplay
 */
public final class TreeDumpOptions {

    /**
     * Shared value carrying all documented defaults.
     */
    @NotNull
    private static final TreeDumpOptions DEFAULTS = new TreeDumpOptions(true, TriviaDisplay.SIBLINGS);

    /**
     * Whether every syntax line retains its half-open UTF-16 range.
     */
    private final boolean ranges;

    /**
     * Representation of trivia around significant tokens.
     */
    @NotNull
    private final TriviaDisplay trivia;

    /**
     * Stores one validated immutable option pair.
     *
     * @param ranges whether ranges remain in the dump
     * @param trivia the trivia representation
     * @throws NullPointerException if {@code trivia} is {@code null}
     */
    private TreeDumpOptions(final boolean ranges, @NotNull final TriviaDisplay trivia) {
        this.ranges = ranges;
        this.trivia = Objects.requireNonNull(trivia, "trivia");
    }

    /**
     * Returns ranges-on and sibling-trivia defaults.
     *
     * @return the same immutable default instance on every call
     */
    @NotNull
    @Contract(pure = true)
    public static TreeDumpOptions defaults() {
        return DEFAULTS;
    }

    /**
     * Creates options with range presentation replaced.
     *
     * @param ranges whether every node, token and trivia line retains its range
     * @return a new value, even when the setting is unchanged
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public TreeDumpOptions withRanges(final boolean ranges) {
        return new TreeDumpOptions(ranges, this.trivia);
    }

    /**
     * Creates options selecting sibling trivia or hidden trivia.
     *
     * <p>The boolean form cannot select {@link TriviaDisplay#ATTACHED}; use {@link #withTrivia(TriviaDisplay)} for that
     * representation.
     *
     * @param trivia whether trivia is rendered as sibling lines
     * @return a new value using {@link TriviaDisplay#SIBLINGS} when true, otherwise {@link TriviaDisplay#HIDDEN}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public TreeDumpOptions withTrivia(final boolean trivia) {
        return new TreeDumpOptions(this.ranges, trivia ? TriviaDisplay.SIBLINGS : TriviaDisplay.HIDDEN);
    }

    /**
     * Creates options with trivia presentation replaced.
     *
     * @param trivia the sibling, attached or hidden representation
     * @return a new value, even when the setting is unchanged
     * @throws NullPointerException if {@code trivia} is {@code null}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public TreeDumpOptions withTrivia(@NotNull final TriviaDisplay trivia) {
        return new TreeDumpOptions(this.ranges, Objects.requireNonNull(trivia, "trivia"));
    }

    /**
     * Reports whether half-open UTF-16 ranges remain in each syntax line.
     *
     * @return {@code true} when ranges are rendered
     */
    @Contract(pure = true)
    public boolean ranges() {
        return this.ranges;
    }

    /**
     * Returns the representation used for trivia around significant tokens.
     *
     * @return the sibling, attached or hidden representation
     */
    @NotNull
    @Contract(pure = true)
    public TriviaDisplay trivia() {
        return this.trivia;
    }

    /**
     * Compares both immutable settings.
     *
     * @param other the candidate value
     * @return {@code true} when range and trivia settings are equal
     */
    @Override
    public boolean equals(@Nullable final Object other) {
        return this == other || (other instanceof final TreeDumpOptions options
                && this.ranges == options.ranges
                && this.trivia == options.trivia);
    }

    /**
     * Hashes both settings without using enum identity.
     *
     * @return a deterministic structural hash distinct for all six current combinations
     */
    @Override
    @SuppressWarnings("EnumOrdinal")
    public int hashCode() {
        return 31 * (this.ranges ? 1231 : 1237) + this.trivia.ordinal();
    }

    /**
     * Returns a bounded representation naming both settings.
     *
     * @return text such as {@code TreeDumpOptions[ranges=true, trivia=SIBLINGS]}
     */
    @NotNull
    @Override
    public String toString() {
        return "TreeDumpOptions[ranges=" + this.ranges + ", trivia=" + this.trivia + ']';
    }
}
