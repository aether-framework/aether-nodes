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

package de.splatgames.aether.nodes.analysis;

import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Represents the exact text of a language identifier.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=analysisSymbols :
 * enum Ns implements Namespace {
 *     VALUE,
 *     FUNCTION {
 *         @Override
 *         public boolean allowsOverloads() {
 *             return true;
 *         }
 *     }
 * }
 * record Var(@NotNull Name name, @NotNull Namespace namespace) implements Symbol {
 * }
 * final Symbol value = new Var(Name.of("count"), Ns.VALUE);
 * final Symbol function = new Var(Name.of("count"), Ns.FUNCTION);
 * return function.namespace().displayName() + " " + value.name();
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Contract</h2>
 * Name text is non-empty but otherwise unrestricted. It may contain whitespace, controls or unpaired surrogates because
 * the language lexer, rather than the analysis toolkit, decides what constitutes an identifier. Equality and ordering
 * compare UTF-16 code units exactly. No case folding or Unicode normalisation is applied. {@link #of(String)} always
 * creates a new value; {@link Interner} supplies canonical identity when a caller needs it.
 *
 * <h2>Thread safety</h2>
 * Name values are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Symbol#name()
 */
public final class Name implements Comparable<Name> {

    /**
     * Exact identifier text.
     */
    @NotNull
    private final String text;

    /**
     * Cached hash of the exact identifier text.
     */
    private final int hash;

    /**
     * Creates a name after the public factory has validated its text.
     *
     * @param text the validated non-empty identifier text
     */
    private Name(@NotNull final String text) {
        this.text = text;
        this.hash = text.hashCode();
    }

    /**
     * Creates a name containing the supplied text exactly.
     *
     * @param text the non-empty identifier text
     * @return a new name containing {@code text}
     * @throws NullPointerException if {@code text} is {@code null}
     * @throws IllegalArgumentException if {@code text} is empty
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public static Name of(@NotNull final String text) {
        Objects.requireNonNull(text, "text");
        if (text.isEmpty()) {
            throw new IllegalArgumentException("name text must not be empty");
        }
        return new Name(text);
    }

    /**
     * Returns the exact identifier text.
     *
     * @return the non-empty, unnormalised text supplied at construction
     */
    @NotNull
    @Contract(pure = true)
    public String text() {
        return this.text;
    }

    /**
     * Compares names in {@link String#compareTo(String)} UTF-16 order.
     *
     * @param other the name to compare with
     * @return a negative value, zero or a positive value according to the exact text ordering
     * @throws NullPointerException if {@code other} is {@code null}
     */
    @Override
    @Contract(pure = true)
    public int compareTo(@NotNull final Name other) {
        return this.text.compareTo(Objects.requireNonNull(other, "other").text);
    }

    /**
     * Compares the exact text and its cached hash.
     *
     * @param other the candidate value, which may be {@code null}
     * @return {@code true} only for a name with identical UTF-16 text
     */
    @Override
    @Contract(value = "null -> false", pure = true)
    public boolean equals(@Nullable final Object other) {
        if (this == other) {
            return true;
        }
        return other instanceof Name name && this.hash == name.hash && this.text.equals(name.text);
    }

    /**
     * Returns the hash of the exact identifier text.
     *
     * @return the same value as {@link String#hashCode()} on {@link #text()}
     */
    @Override
    @Contract(pure = true)
    public int hashCode() {
        return this.hash;
    }

    /**
     * Returns the exact identifier text for diagnostics and debugging.
     *
     * @return the same value as {@link #text()}
     */
    @NotNull
    @Override
    @Contract(pure = true)
    public String toString() {
        return this.text;
    }
}
