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

package de.splatgames.aether.nodes.wasm.type;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Represents a nullable or non-null WebAssembly reference type.
 *
 * <p>Nullable abstract references render with their standard text-format shorthand. References to defined types retain
 * a symbolic handle, so comparison and rendering remain bounded even for recursive type groups. A reference is
 * defaultable exactly when it is nullable. Instances are immutable and thread-safe.
 *
 * @param nullable whether the null reference belongs to the type
 * @param heapType the abstract or module-defined heap type
 * @author Erik Pförtner
 * @since 0.1.0
 * @see HeapType
 */
public record RefType(boolean nullable, @NotNull HeapType heapType) implements ValType {

    /**
     * Nullable function reference shorthand.
     */
    @NotNull
    public static final RefType FUNCREF = new RefType(true, AbsHeapType.FUNC);
    /**
     * Nullable external reference shorthand.
     */
    @NotNull
    public static final RefType EXTERNREF = new RefType(true, AbsHeapType.EXTERN);
    /**
     * Nullable exception reference shorthand.
     */
    @NotNull
    public static final RefType EXNREF = new RefType(true, AbsHeapType.EXN);
    /**
     * Nullable top internal reference shorthand.
     */
    @NotNull
    public static final RefType ANYREF = new RefType(true, AbsHeapType.ANY);
    /**
     * Nullable equality-comparable reference shorthand.
     */
    @NotNull
    public static final RefType EQREF = new RefType(true, AbsHeapType.EQ);
    /**
     * Nullable unboxed 31-bit integer reference shorthand.
     */
    @NotNull
    public static final RefType I31REF = new RefType(true, AbsHeapType.I31);
    /**
     * Nullable structure reference shorthand.
     */
    @NotNull
    public static final RefType STRUCTREF = new RefType(true, AbsHeapType.STRUCT);
    /**
     * Nullable array reference shorthand.
     */
    @NotNull
    public static final RefType ARRAYREF = new RefType(true, AbsHeapType.ARRAY);
    /**
     * Null-only internal reference shorthand.
     */
    @NotNull
    public static final RefType NULLREF = new RefType(true, AbsHeapType.NONE);
    /**
     * Null-only function reference shorthand.
     */
    @NotNull
    public static final RefType NULLFUNCREF = new RefType(true, AbsHeapType.NOFUNC);
    /**
     * Null-only external reference shorthand.
     */
    @NotNull
    public static final RefType NULLEXTERNREF = new RefType(true, AbsHeapType.NOEXTERN);
    /**
     * Null-only exception reference shorthand.
     */
    @NotNull
    public static final RefType NULLEXNREF = new RefType(true, AbsHeapType.NOEXN);

    /**
     * Rejects an absent heap type.
     *
     * @throws NullPointerException if {@code heapType} is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public RefType {
        Objects.requireNonNull(heapType, "heapType");
    }

    /**
     * Reports whether null can initialize the reference.
     *
     * @return the {@link #nullable()} component
     */
    @Override
    public boolean isDefaultable() {
        return nullable();
    }

    /**
     * Compares nullability and the structural heap-type value.
     *
     * @param other the candidate value
     * @return {@code true} for another reference with equal components
     */
    @Override
    public boolean equals(@Nullable final Object other) {
        return this == other || other instanceof RefType reference
                && nullable() == reference.nullable()
                && heapType().equals(reference.heapType());
    }

    /**
     * Hashes the heap type and nullability without enum identity.
     *
     * @return {@code 31 * heapHash + nullableBit}
     */
    @Override
    public int hashCode() {
        return 31 * TypeHashes.heapType(heapType()) + (nullable() ? 1 : 0);
    }

    /**
     * Returns the bounded WebAssembly text-format spelling.
     *
     * @return a standard shorthand or a parenthesized {@code ref} type
     */
    @NotNull
    @Override
    public String toString() {
        if (nullable() && heapType() instanceof AbsHeapType abstractType) {
            return nullableShorthand(abstractType);
        }
        return nullable()
                ? "(ref null " + heapType() + ')'
                : "(ref " + heapType() + ')';
    }

    /**
     * Maps every nullable abstract heap type to its standard shorthand.
     *
     * @param type the abstract heap type
     * @return the lower-case shorthand ending in {@code ref}
     */
    @NotNull
    private static String nullableShorthand(@NotNull final AbsHeapType type) {
        return switch (type) {
            case NOEXN -> "nullexnref";
            case NOFUNC -> "nullfuncref";
            case NOEXTERN -> "nullexternref";
            case NONE -> "nullref";
            case FUNC -> "funcref";
            case EXTERN -> "externref";
            case ANY -> "anyref";
            case EQ -> "eqref";
            case I31 -> "i31ref";
            case STRUCT -> "structref";
            case ARRAY -> "arrayref";
            case EXN -> "exnref";
        };
    }
}
