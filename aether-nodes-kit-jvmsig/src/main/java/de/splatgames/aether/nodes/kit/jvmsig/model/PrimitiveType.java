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

package de.splatgames.aether.nodes.kit.jvmsig.model;

import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;

import java.lang.constant.ClassDesc;
import java.lang.constant.ConstantDescs;
import java.util.Objects;

/**
 * Enumerates JVM primitive and void types.
 *
 * <p>{@link #VOID} is valid only as a method return type. Arrays, parameters, type arguments, bounds, and exception
 * types reject it. The constant set is closed forever; switches over it may be exhaustive.
 *
 * <p>The enum is immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see JvmType
 */
@SuppressWarnings("ImmutableEnumChecker")
public enum PrimitiveType implements JvmType {

    /**
     * The {@code boolean} type, represented by {@code Z}.
     */
    BOOLEAN('Z', 1, "boolean", ConstantDescs.CD_boolean),

    /**
     * The {@code byte} type, represented by {@code B}.
     */
    BYTE('B', 1, "byte", ConstantDescs.CD_byte),

    /**
     * The {@code char} type, represented by {@code C}.
     */
    CHAR('C', 1, "char", ConstantDescs.CD_char),

    /**
     * The {@code short} type, represented by {@code S}.
     */
    SHORT('S', 1, "short", ConstantDescs.CD_short),

    /**
     * The {@code int} type, represented by {@code I}.
     */
    INT('I', 1, "int", ConstantDescs.CD_int),

    /**
     * The {@code long} type, represented by {@code J} and occupying two parameter slots.
     */
    LONG('J', 2, "long", ConstantDescs.CD_long),

    /**
     * The {@code float} type, represented by {@code F}.
     */
    FLOAT('F', 1, "float", ConstantDescs.CD_float),

    /**
     * The {@code double} type, represented by {@code D} and occupying two parameter slots.
     */
    DOUBLE('D', 2, "double", ConstantDescs.CD_double),

    /**
     * The {@code void} return type, represented by {@code V} and occupying no parameter slots.
     */
    VOID('V', 0, "void", ConstantDescs.CD_void);

    /**
     * The single field-descriptor character.
     */
    private final char descriptorChar;

    /**
     * The number of local-variable slots occupied when used as a parameter.
     */
    private final int slots;

    /**
     * The exact Java source keyword.
     */
    @NotNull
    private final String keyword;

    /**
     * The constant API descriptor corresponding to the primitive.
     */
    @NotNull
    private final ClassDesc erasure;

    /**
     * Creates a primitive constant.
     *
     * @param descriptorChar the JVMS descriptor character
     * @param slots the parameter-slot width
     * @param keyword the Java source keyword
     * @param erasure the constant API descriptor
     */
    PrimitiveType(final char descriptorChar,
            final int slots,
            @NotNull final String keyword,
            @NotNull final ClassDesc erasure) {
        this.descriptorChar = descriptorChar;
        this.slots = slots;
        this.keyword = keyword;
        this.erasure = erasure;
    }

    /**
     * Returns the single JVMS descriptor character.
     *
     * @return {@code Z}, {@code B}, {@code C}, {@code S}, {@code I}, {@code J}, {@code F}, {@code D}, or {@code V}
     */
    @Contract(pure = true)
    public char descriptorChar() {
        return this.descriptorChar;
    }

    /**
     * Returns the number of parameter slots occupied by the primitive.
     *
     * @return {@code 0} for {@link #VOID}, {@code 2} for {@link #LONG} and {@link #DOUBLE}, otherwise {@code 1}
     */
    @Contract(pure = true)
    public @Range(from = 0, to = 2) int slots() {
        return this.slots;
    }

    /**
     * Returns the exact lower-case Java keyword.
     *
     * @return the keyword, such as {@code int} or {@code void}
     */
    @Contract(pure = true)
    @NotNull
    public String keyword() {
        return this.keyword;
    }

    /**
     * Finds a primitive by its exact Java keyword.
     *
     * <p>Matching is case-sensitive and does not trim whitespace. An unknown keyword returns {@code null}.
     *
     * @param keyword the candidate keyword
     * @return the matching primitive, or {@code null} when no primitive has the exact keyword
     * @throws NullPointerException if {@code keyword} is {@code null}
     */
    @Contract(pure = true)
    @Nullable
    public static PrimitiveType findByKeyword(@NotNull final String keyword) {
        Objects.requireNonNull(keyword, "keyword");
        return switch (keyword) {
            case "boolean" -> BOOLEAN;
            case "byte" -> BYTE;
            case "char" -> CHAR;
            case "short" -> SHORT;
            case "int" -> INT;
            case "long" -> LONG;
            case "float" -> FLOAT;
            case "double" -> DOUBLE;
            case "void" -> VOID;
            default -> null;
        };
    }

    /**
     * Returns the one-character descriptor string.
     *
     * @return the descriptor character as a string
     */
    @Override
    @Contract(pure = true)
    @NotNull
    public String descriptorString() {
        return String.valueOf(this.descriptorChar);
    }

    /**
     * Returns the constant API primitive descriptor.
     *
     * @return the primitive or void descriptor
     */
    @Override
    @Contract(pure = true)
    @NotNull
    public ClassDesc erasure() {
        return this.erasure;
    }

    /**
     * Returns the one-character primitive type signature.
     *
     * @return the same text as {@link #descriptorString()}
     */
    @Override
    @Contract(pure = true)
    @NotNull
    public String signatureString() {
        return String.valueOf(this.descriptorChar);
    }

    /**
     * Reports that primitive types contain no generic information.
     *
     * @return always {@code false}
     */
    @Override
    @Contract(pure = true)
    public boolean isGeneric() {
        return false;
    }
}
