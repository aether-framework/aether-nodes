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

package de.splatgames.aether.nodes.wasm.internal.body;

import de.splatgames.aether.nodes.wasm.handle.FuncHandle;
import de.splatgames.aether.nodes.wasm.handle.GlobalHandle;
import de.splatgames.aether.nodes.wasm.handle.TypeHandle;
import de.splatgames.aether.nodes.wasm.type.HeapType;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Records one checked symbolic constant-expression operation for later index resolution.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public sealed interface ConstOp permits ConstOp.Simple, ConstOp.I32Const, ConstOp.I64Const, ConstOp.F32Const,
        ConstOp.F64Const, ConstOp.V128Const, ConstOp.RefNull, ConstOp.RefFunc, ConstOp.GlobalGet, ConstOp.Aggregate {

    /**
     * Stores a fixed opcode with an optional prefixed unsigned subopcode.
     *
     * @param prefix zero for a one-byte opcode, otherwise the prefix byte
     * @param code the opcode or unsigned prefixed subopcode
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Simple(int prefix, int code) implements ConstOp {
    }

    /**
     * Stores one signed {@code i32.const} immediate.
     *
     * @param value the signed value
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record I32Const(int value) implements ConstOp {
    }

    /**
     * Stores one signed {@code i64.const} immediate.
     *
     * @param value the signed value
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record I64Const(long value) implements ConstOp {
    }

    /**
     * Stores one raw {@code f32.const} bit pattern.
     *
     * @param bits the raw IEEE 754 bits
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record F32Const(int bits) implements ConstOp {
    }

    /**
     * Stores one raw {@code f64.const} bit pattern.
     *
     * @param bits the raw IEEE 754 bits
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record F64Const(long bits) implements ConstOp {
    }

    /**
     * Stores one raw {@code v128.const} bit pattern.
     *
     * @param low bytes zero through seven in little-endian order
     * @param high bytes eight through fifteen in little-endian order
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record V128Const(long low, long high) implements ConstOp {
    }

    /**
     * Stores one aggregate-construction subopcode and its symbolic type immediate.
     *
     * @param code {@code struct.new} ({@code 0}), {@code struct.new_default} ({@code 1}), {@code array.new}
     *             ({@code 6}), {@code array.new_default} ({@code 7}) or {@code array.new_fixed} ({@code 8})
     * @param type aggregate type handle
     * @param count fixed-array operand count, or {@code -1} for every other subopcode
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Aggregate(int code, @NotNull TypeHandle type, int count) implements ConstOp {

        /**
         * Requires a supported subopcode and its corresponding count form.
         *
         * @throws NullPointerException if {@code type} is {@code null}
         * @throws IllegalArgumentException if {@code code} or {@code count} is inconsistent
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Aggregate {
            Objects.requireNonNull(type, "type");
            if (code != 0 && code != 1 && code != 6 && code != 7 && code != 8) {
                throw new IllegalArgumentException("unsupported aggregate constant-expression subopcode: " + code);
            }
            if (code == 8 ? count < 0 : count != -1) {
                throw new IllegalArgumentException(
                        "aggregate subopcode " + code + " has an invalid operand count " + count);
            }
        }
    }

    /**
     * Stores one symbolic {@code ref.null} heap type.
     *
     * @param type the abstract or indexed heap type
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record RefNull(@NotNull HeapType type) implements ConstOp {

        /**
         * Requires the heap type.
         *
         * @throws NullPointerException if {@code type} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public RefNull {
            Objects.requireNonNull(type, "type");
        }
    }

    /**
     * Stores one symbolic {@code ref.func} target.
     *
     * @param function the referenced function
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record RefFunc(@NotNull FuncHandle function) implements ConstOp {

        /**
         * Requires the function handle.
         *
         * @throws NullPointerException if {@code function} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public RefFunc {
            Objects.requireNonNull(function, "function");
        }
    }

    /**
     * Stores one symbolic {@code global.get} target.
     *
     * @param global the referenced global
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record GlobalGet(@NotNull GlobalHandle global) implements ConstOp {

        /**
         * Requires the global handle.
         *
         * @throws NullPointerException if {@code global} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public GlobalGet {
            Objects.requireNonNull(global, "global");
        }
    }
}
