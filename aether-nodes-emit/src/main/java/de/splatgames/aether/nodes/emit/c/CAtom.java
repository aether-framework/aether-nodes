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

package de.splatgames.aether.nodes.emit.c;

import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Holds a side-effect-free C variable or integer literal accepted by arithmetic emitters.
 *
 * <h2>Usage and evaluation</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=cArithmetic :
 * final CAtom a = CAtom.variable("a");
 * final CAtom b = CAtom.variable("b");
 * final CAtom count = CAtom.literal(CIntType.INT32, 33);
 * return String.join("\n",
 *         "int32_t sum = " + CArithmetic.wrappingAdd(CIntType.INT32, a, b) + ";",
 *         "int32_t quotient = " + CArithmetic.divide(CIntType.INT32, a, b) + ";",
 *         "int32_t shifted = " + CArithmetic.shiftLeft(CIntType.INT32, a, count) + ";");
 * }
 * <!-- @formatter:on -->
 *
 * <p>An atom may be evaluated more than once by a defined-behaviour helper. Callers therefore evaluate every effectful
 * guest subexpression into a temporary in guest order and pass only the temporary's atom. Variables are expected to
 * have an integer type; the atom deliberately does not carry type metadata.
 *
 * <p>Instances are immutable and thread-safe. Equality includes both the atom kind and exact text.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see CArithmetic
 */
public final class CAtom {

    /**
     * Exact generated C text.
     */
    @NotNull
    private final String text;

    /**
     * Whether the text denotes a variable rather than an integer literal.
     */
    private final boolean variable;

    /**
     * Creates a validated immutable atom.
     *
     * @param text the exact generated C text
     * @param variable whether the text denotes a variable
     */
    private CAtom(@NotNull final String text, final boolean variable) {
        this.text = text;
        this.variable = variable;
    }

    /**
     * Creates an atom for a portable, non-reserved C identifier.
     *
     * @param identifier the exact variable identifier
     * @return a new variable atom
     * @throws NullPointerException if {@code identifier} is {@code null}
     * @throws IllegalArgumentException if {@code identifier} is invalid or reserved
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public static CAtom variable(@NotNull final String identifier) {
        Objects.requireNonNull(identifier, "identifier");
        if (!CNames.isValidIdentifier(identifier) || CNames.isReserved(identifier)) {
            throw new IllegalArgumentException(printable(identifier)
                    + " is not a valid, non-reserved C identifier");
        }
        return new CAtom(identifier, true);
    }

    /**
     * Creates an atom for an integer value in an exact-width type.
     *
     * <p>The generated text has the same contract and prelude requirement as
     * {@link CLiterals#integer(CIntType, long)}.
     *
     * @param type the exact-width literal type
     * @param value the signed value, or the raw unsigned pattern for {@link CIntType#UINT64}
     * @return a new literal atom
     * @throws NullPointerException if {@code type} is {@code null}
     * @throws IllegalArgumentException if {@code value} is outside the type's range
     */
    @NotNull
    @Contract(value = "_, _ -> new", pure = true)
    public static CAtom literal(@NotNull final CIntType type, final long value) {
        return new CAtom(CLiterals.integer(Objects.requireNonNull(type, "type"), value), false);
    }

    /**
     * Returns the exact C source fragment represented by the atom.
     *
     * @return the variable identifier or integer literal expression
     */
    @NotNull
    @Contract(pure = true)
    public String text() {
        return this.text;
    }

    /**
     * Reports whether the atom denotes a variable.
     *
     * @return {@code true} for {@link #variable(String)}; {@code false} for
     *         {@link #literal(CIntType, long)}
     */
    @Contract(pure = true)
    public boolean isVariable() {
        return this.variable;
    }

    /**
     * Compares atom kind and exact generated text.
     *
     * @param other the candidate value
     * @return whether both values have the same kind and text
     */
    @Override
    public boolean equals(@Nullable final Object other) {
        return this == other || other instanceof CAtom atom
                && this.variable == atom.variable && this.text.equals(atom.text);
    }

    /**
     * Returns the stable hash derived from text and atom kind.
     *
     * @return {@code text.hashCode() * 31 + (isVariable ? 1 : 0)}
     */
    @Override
    public int hashCode() {
        return this.text.hashCode() * 31 + (this.variable ? 1 : 0);
    }

    /**
     * Returns the exact generated text for convenient concatenation into surrounding source.
     *
     * @return the same value as {@link #text()}
     */
    @NotNull
    @Override
    public String toString() {
        return this.text;
    }

    /**
     * Escapes non-printable UTF-16 code units for a bounded, single-line contract message.
     *
     * @param value the rejected Java text
     * @return text with each non-ASCII-printable code unit rendered as {@code \\uXXXX}
     */
    @NotNull
    private static String printable(@NotNull final String value) {
        final StringBuilder result = new StringBuilder();
        for (int index = 0; index < value.length(); index++) {
            final char character = value.charAt(index);
            if (character >= 0x20 && character <= 0x7E) {
                result.append(character);
            } else {
                result.append("\\u");
                for (int shift = 12; shift >= 0; shift -= 4) {
                    final int digit = character >>> shift & 0xF;
                    result.append((char) (digit < 10 ? '0' + digit : 'A' + digit - 10));
                }
            }
        }
        return result.toString();
    }
}
