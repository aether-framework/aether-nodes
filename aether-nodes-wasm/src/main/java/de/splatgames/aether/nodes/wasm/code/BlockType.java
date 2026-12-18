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

package de.splatgames.aether.nodes.wasm.code;

import de.splatgames.aether.nodes.wasm.handle.TypeHandle;
import de.splatgames.aether.nodes.wasm.type.NumType;
import de.splatgames.aether.nodes.wasm.type.RefType;
import de.splatgames.aether.nodes.wasm.type.ValType;
import de.splatgames.aether.nodes.wasm.type.VecType;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Describes the parameter and result shape encoded on a structured WebAssembly instruction.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=wasmCodeBuilder :
 * final WasmModuleBuilder module = WasmModuleBuilder.create();
 * final FuncHandle sum = module.function("sum",
 *         FuncType.of(List.of(NumType.I32), List.of(NumType.I32)), code -> {
 *             final Local n = code.param(0);
 *             final Local total = code.newLocal(NumType.I32, "total");
 *             code.block(BlockType.empty(), exit -> exit.loop(BlockType.empty(), again -> again
 *                     .localGet(n).i32Eqz().brIf(exit.breakLabel())
 *                     .localGet(total).localGet(n).i32Add().localSet(total)
 *                     .localGet(n).i32Const(1).i32Sub().localSet(n)
 *                     .br(again.breakLabel())));
 *             code.localGet(total);
 *         });
 * module.exportFunction("sum", sum);
 * return HexFormat.ofDelimiter(" ").formatHex(module.build().bytes());
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Contract</h2>
 * {@link Empty} denotes {@code [] -> []}; {@link Single} denotes no parameters and one result; {@link Typed} refers to
 * the complete function type associated with a symbolic module type. The code builder resolves symbolic handles and
 * validates feature requirements when the block type is used. The permitted set is frozen and no additional
 * implementations will be added.
 *
 * <h2>Thread safety</h2>
 * Every implementation is immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see CodeBuilder
 */
public sealed interface BlockType permits BlockType.Empty, BlockType.Single, BlockType.Typed {

    /**
     * Represents an empty block signature.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    enum Empty implements BlockType {
        /**
         * The shared empty block type.
         */
        INSTANCE;

        /**
         * Returns the bounded empty-result spelling.
         *
         * @return {@code (empty)}
         */
        @NotNull
        @Override
        public String toString() {
            return "(empty)";
        }
    }

    /**
     * Represents a block with no parameters and one result.
     *
     * @param type the non-bottom result type
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Single(@NotNull ValType type) implements BlockType {

        /**
         * Rejects an absent or stack-only result type.
         *
         * @throws NullPointerException if {@code type} is {@code null}
         * @throws IllegalArgumentException if {@code type} is the stack-only bottom marker
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Single {
            Objects.requireNonNull(type, "type");
            if (type == ValType.Bottom.INSTANCE) {
                throw new IllegalArgumentException("bot is not a valid block result type");
            }
        }

        /**
         * Compares the result type structurally.
         *
         * @param other the candidate value
         * @return {@code true} for another single-result block type with an equal result
         */
        @Override
        public boolean equals(@Nullable final Object other) {
            return this == other || other instanceof Single single && type().equals(single.type());
        }

        /**
         * Hashes the result without using enum identity.
         *
         * <p>The vocabulary intentionally mirrors the package-private
         * {@code de.splatgames.aether.nodes.wasm.type.TypeHashes.valType} method.
         *
         * @return the deterministic result-type hash
         */
        @Override
        public int hashCode() {
            return switch (type()) {
                case final NumType number -> 0x10 + number.ordinal();
                case final VecType ignored -> 0x20;
                case final RefType reference -> reference.hashCode();
                case ValType.Bottom.INSTANCE -> throw new AssertionError("bottom was rejected by the constructor");
            };
        }

        /**
         * Returns the bounded text-format result group.
         *
         * @return text in the form {@code (result i32)}
         */
        @NotNull
        @Override
        public String toString() {
            return "(result " + type() + ')';
        }
    }

    /**
     * Refers to a module function type used as the block signature.
     *
     * @param type the symbolic module type handle
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Typed(@NotNull TypeHandle type) implements BlockType {

        /**
         * Rejects an absent symbolic type.
         *
         * @throws NullPointerException if {@code type} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Typed {
            Objects.requireNonNull(type, "type");
        }

        /**
         * Returns the bounded text-format type use.
         *
         * @return text in the form {@code (type $name)}
         */
        @NotNull
        @Override
        public String toString() {
            return '(' + type().toString() + ')';
        }
    }

    /**
     * Returns the shared empty block type.
     *
     * @return the shared {@link Empty#INSTANCE}
     */
    @NotNull
    @Contract(pure = true)
    static BlockType empty() {
        return Empty.INSTANCE;
    }

    /**
     * Creates a no-parameter, single-result block type.
     *
     * @param result the non-bottom result type
     * @return a new single-result block type
     * @throws NullPointerException if {@code result} is {@code null}
     * @throws IllegalArgumentException if {@code result} is the stack-only bottom marker
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    static BlockType of(@NotNull final ValType result) {
        return new Single(result);
    }

    /**
     * Creates a block type backed by a symbolic module function type.
     *
     * @param type the symbolic module type
     * @return a new type-index block type
     * @throws NullPointerException if {@code type} is {@code null}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    static BlockType of(@NotNull final TypeHandle type) {
        return new Typed(type);
    }
}
