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

package de.splatgames.aether.nodes.wasm.internal;

import de.splatgames.aether.nodes.wasm.type.AbsHeapType;
import de.splatgames.aether.nodes.wasm.type.ArrayType;
import de.splatgames.aether.nodes.wasm.type.CompositeType;
import de.splatgames.aether.nodes.wasm.type.FuncType;
import de.splatgames.aether.nodes.wasm.type.StructType;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Defines the fixed abstract heap-type lattice and the abstract classification of defined composite types.
 *
 * <p>The stateless operations are thread-safe. They do not resolve type indices or declared supertype chains; callers
 * combine the kind relation here with their own canonical defined-type metadata.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class HeapLattice {

    /**
     * Prevents construction of the stateless lattice.
     */
    private HeapLattice() {
    }

    /**
     * Classifies the composite kind carried by a defined type index.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public enum DefinedKind {
        /**
         * A defined function type.
         */
        FUNC,
        /**
         * A defined structure type.
         */
        STRUCT,
        /**
         * A defined array type.
         */
        ARRAY;

        /**
         * Classifies one composite type.
         *
         * @param type the composite to classify
         * @return the matching defined kind
         * @throws NullPointerException if {@code type} is {@code null}
         */
        @NotNull
        public static DefinedKind of(@NotNull final CompositeType type) {
            Objects.requireNonNull(type, "type");
            return switch (type) {
                case final FuncType _ -> FUNC;
                case final StructType _ -> STRUCT;
                case final ArrayType _ -> ARRAY;
            };
        }
    }

    /**
     * Tests the standardized relation between two abstract heap types.
     *
     * @param sub the candidate abstract subtype
     * @param sup the candidate abstract supertype
     * @return {@code true} when {@code sub} is a subtype of {@code sup}
     * @throws NullPointerException if an argument is {@code null}
     */
    public static boolean matchesAbstract(@NotNull final AbsHeapType sub,
            @NotNull final AbsHeapType sup) {
        Objects.requireNonNull(sub, "sub");
        Objects.requireNonNull(sup, "sup");
        if (sub == sup) {
            return true;
        }
        return switch (sub) {
            case ANY, FUNC, EXTERN, EXN -> false;
            case EQ -> sup == AbsHeapType.ANY;
            case I31, STRUCT, ARRAY -> sup == AbsHeapType.EQ || sup == AbsHeapType.ANY;
            case NONE -> sup == AbsHeapType.ANY
                    || sup == AbsHeapType.EQ
                    || sup == AbsHeapType.I31
                    || sup == AbsHeapType.STRUCT
                    || sup == AbsHeapType.ARRAY;
            case NOFUNC -> sup == AbsHeapType.FUNC;
            case NOEXTERN -> sup == AbsHeapType.EXTERN;
            case NOEXN -> sup == AbsHeapType.EXN;
        };
    }

    /**
     * Tests whether a defined composite kind belongs below an abstract heap type.
     *
     * @param sub the defined composite kind
     * @param sup the candidate abstract supertype
     * @return {@code true} when every indexed type of {@code sub} belongs below {@code sup}
     * @throws NullPointerException if an argument is {@code null}
     */
    public static boolean definedMatchesAbstract(@NotNull final DefinedKind sub,
            @NotNull final AbsHeapType sup) {
        Objects.requireNonNull(sub, "sub");
        Objects.requireNonNull(sup, "sup");
        return switch (sub) {
            case FUNC -> sup == AbsHeapType.FUNC;
            case STRUCT -> sup == AbsHeapType.STRUCT || sup == AbsHeapType.EQ || sup == AbsHeapType.ANY;
            case ARRAY -> sup == AbsHeapType.ARRAY || sup == AbsHeapType.EQ || sup == AbsHeapType.ANY;
        };
    }

    /**
     * Tests whether an abstract bottom type belongs below one indexed composite kind.
     *
     * @param sub the candidate abstract subtype
     * @param sup the indexed composite kind
     * @return {@code true} when {@code sub} is the bottom of the hierarchy containing {@code sup}
     * @throws NullPointerException if an argument is {@code null}
     */
    public static boolean abstractMatchesDefined(@NotNull final AbsHeapType sub,
            @NotNull final DefinedKind sup) {
        Objects.requireNonNull(sub, "sub");
        Objects.requireNonNull(sup, "sup");
        return switch (sup) {
            case FUNC -> sub == AbsHeapType.NOFUNC;
            case STRUCT, ARRAY -> sub == AbsHeapType.NONE;
        };
    }

    /**
     * Returns the hierarchy root used to validate casts involving an abstract heap type.
     *
     * @param type the abstract heap type
     * @return {@code any}, {@code func}, {@code extern} or {@code exn}
     * @throws NullPointerException if {@code type} is {@code null}
     */
    @NotNull
    public static AbsHeapType top(@NotNull final AbsHeapType type) {
        Objects.requireNonNull(type, "type");
        return switch (type) {
            case ANY, EQ, I31, STRUCT, ARRAY, NONE -> AbsHeapType.ANY;
            case FUNC, NOFUNC -> AbsHeapType.FUNC;
            case EXTERN, NOEXTERN -> AbsHeapType.EXTERN;
            case EXN, NOEXN -> AbsHeapType.EXN;
        };
    }

    /**
     * Returns the hierarchy root used to validate casts involving a defined composite kind.
     *
     * @param kind the defined composite kind
     * @return {@code func} for functions or {@code any} for aggregate types
     * @throws NullPointerException if {@code kind} is {@code null}
     */
    @NotNull
    public static AbsHeapType top(@NotNull final DefinedKind kind) {
        Objects.requireNonNull(kind, "kind");
        return switch (kind) {
            case FUNC -> AbsHeapType.FUNC;
            case STRUCT, ARRAY -> AbsHeapType.ANY;
        };
    }
}
