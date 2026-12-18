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

import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;

/**
 * Represents an immutable WebAssembly function parameter and result type.
 *
 * <p>Input lists are copied before validation and returned as unmodifiable values. The stack-only
 * {@link ValType.Bottom} marker is rejected from both positions. Arity limits are host-profile concerns and are checked
 * by builders and validators rather than by the value itself.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=wasmFunctionType :
 * final FuncType add = FuncType.of(List.of(NumType.I32, NumType.I32), List.of(NumType.I64));
 * final FuncType callback = FuncType.of(List.of(RefType.FUNCREF), List.of());
 * return add + " | " + callback;
 * }
 * <!-- @formatter:on -->
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param params the ordered function parameter types
 * @param results the ordered function result types
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ValType
 */
public record FuncType(@NotNull @Unmodifiable List<ValType> params,
        @NotNull @Unmodifiable List<ValType> results) implements CompositeType {

    /**
     * Shared function type with no parameters and no results.
     */
    @NotNull
    private static final FuncType EMPTY = new FuncType(List.of(), List.of());

    /**
     * Copies both lists and rejects the stack-only bottom marker from declared positions.
     *
     * @throws NullPointerException if a list or one of its elements is {@code null}
     * @throws IllegalArgumentException if a parameter or result is {@link ValType.Bottom}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public FuncType {
        params = List.copyOf(params);
        results = List.copyOf(results);
        rejectBottom(params, "parameter");
        rejectBottom(results, "result");
    }

    /**
     * Creates a function type from ordered parameter and result lists.
     *
     * @param params the ordered parameter types, copied before return
     * @param results the ordered result types, copied before return
     * @return a new immutable function type
     * @throws NullPointerException if a list or one of its elements is {@code null}
     * @throws IllegalArgumentException if a parameter or result is {@link ValType.Bottom}
     */
    @NotNull
    @Contract(pure = true)
    public static FuncType of(@NotNull final List<ValType> params, @NotNull final List<ValType> results) {
        return new FuncType(params, results);
    }

    /**
     * Returns the shared function type with no parameters and no results.
     *
     * @return the immutable empty function type
     */
    @NotNull
    @Contract(pure = true)
    public static FuncType empty() {
        return EMPTY;
    }

    /**
     * Compares parameter and result sequences structurally and in order.
     *
     * @param other the candidate value
     * @return {@code true} for another function type with equal sequences
     */
    @Override
    public boolean equals(@Nullable final Object other) {
        return this == other || other instanceof FuncType function
                && params().equals(function.params())
                && results().equals(function.results());
    }

    /**
     * Hashes both sequences with the deterministic value-type vocabulary.
     *
     * @return {@code 31 * paramsHash + resultsHash}
     */
    @Override
    public int hashCode() {
        return 31 * TypeHashes.valTypes(params()) + TypeHashes.valTypes(results());
    }

    /**
     * Returns the bounded WebAssembly text-format function type.
     *
     * @return text beginning with {@code (func} and containing non-empty parameter and result groups
     */
    @NotNull
    @Override
    public String toString() {
        final StringBuilder result = new StringBuilder("(func");
        appendTypes(result, "param", params());
        appendTypes(result, "result", results());
        return result.append(')').toString();
    }

    /**
     * Rejects bottom after the caller's list has been copied.
     *
     * @param types the immutable copied list
     * @param role the singular role named in an actionable exception
     * @throws IllegalArgumentException if one element is {@link ValType.Bottom}
     */
    private static void rejectBottom(@NotNull final List<ValType> types, @NotNull final String role) {
        int index = 0;
        for (final ValType type : types) {
            if (type == ValType.Bottom.INSTANCE) {
                throw new IllegalArgumentException(
                        "function type " + role + ' ' + index + " is the stack-only bottom type");
            }
            index++;
        }
    }

    /**
     * Appends one non-empty text-format type group in encounter order.
     *
     * @param target the output under construction
     * @param keyword the group keyword
     * @param types the immutable ordered types
     */
    private static void appendTypes(@NotNull final StringBuilder target, @NotNull final String keyword,
                                    @NotNull final List<ValType> types) {
        if (types.isEmpty()) {
            return;
        }
        target.append(" (").append(keyword);
        for (final ValType type : types) {
            target.append(' ').append(type);
        }
        target.append(')');
    }
}
