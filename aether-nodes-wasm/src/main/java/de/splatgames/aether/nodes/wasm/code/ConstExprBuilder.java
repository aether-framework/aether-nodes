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

import de.splatgames.aether.nodes.wasm.handle.FuncHandle;
import de.splatgames.aether.nodes.wasm.handle.GlobalHandle;
import de.splatgames.aether.nodes.wasm.handle.TypeHandle;
import de.splatgames.aether.nodes.wasm.WasmBuildException;
import de.splatgames.aether.nodes.wasm.type.HeapType;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Range;

/**
 * Builds and checks one WebAssembly constant expression.
 *
 * <p>Each method appends one instruction and applies its documented stack effect immediately. When the surrounding
 * declaration callback returns, exactly one value must remain and must match that declaration's required type. Handle
 * operands are resolved symbolically when the module is built, so imports remain open until a function body begins.
 *
 * <h2>Aggregate constants</h2>
 * With garbage collection enabled, structure and array constructors may compose scalar constants, references and
 * earlier aggregate results. Default constructors require defaultable storage, and fixed arrays consume exactly their
 * number of element operands without allocating in proportion to an unchecked count.
 *
 * <h2>Visibility</h2>
 * Immutable imported globals are visible to every constant expression. A global initializer and segment expression may
 * also read immutable defined globals that already exist at the call; a table initializer may not. Reading a defined
 * global requires the garbage-collection feature. Mutable globals are never constant.
 *
 * <h2>Lifecycle and thread safety</h2>
 * A builder is confined to the module builder's owner thread and is open only during its callback. A call from another
 * thread throws {@link WasmBuildException}; a call after the callback returns or throws
 * {@link IllegalStateException}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.NonExtendable
public interface ConstExprBuilder {

    /**
     * Appends {@code i32.const}, changing the stack from {@code []} to {@code [i32]}.
     *
     * @param value the signed 32-bit constant
     * @return this builder
     * @throws WasmBuildException if the builder is called from another thread
     * @throws IllegalStateException if the expression callback has ended
     */
    @NotNull
    @Contract("_ -> this")
    ConstExprBuilder i32Const(final int value);

    /**
     * Appends {@code i64.const}, changing the stack from {@code []} to {@code [i64]}.
     *
     * @param value the signed 64-bit constant
     * @return this builder
     * @throws WasmBuildException if the builder is called from another thread
     * @throws IllegalStateException if the expression callback has ended
     */
    @NotNull
    @Contract("_ -> this")
    ConstExprBuilder i64Const(final long value);

    /**
     * Appends {@code f32.const} from raw IEEE 754 bits without floating-point conversion.
     *
     * @param rawBits the four encoded payload bytes represented as an integer
     * @return this builder after changing {@code []} to {@code [f32]}
     * @throws WasmBuildException if the builder is called from another thread
     * @throws IllegalStateException if the expression callback has ended
     */
    @NotNull
    @Contract("_ -> this")
    ConstExprBuilder f32ConstBits(final int rawBits);

    /**
     * Appends {@code f64.const} from raw IEEE 754 bits without floating-point conversion.
     *
     * @param rawBits the eight encoded payload bytes represented as a long
     * @return this builder after changing {@code []} to {@code [f64]}
     * @throws WasmBuildException if the builder is called from another thread
     * @throws IllegalStateException if the expression callback has ended
     */
    @NotNull
    @Contract("_ -> this")
    ConstExprBuilder f64ConstBits(final long rawBits);

    /**
     * Appends {@code v128.const} from two little-endian halves.
     *
     * @param low bytes zero through seven in little-endian order
     * @param high bytes eight through fifteen in little-endian order
     * @return this builder after changing {@code []} to {@code [v128]}
     * @throws WasmBuildException if SIMD is disabled or the builder is called from another thread
     * @throws IllegalStateException if the expression callback has ended
     */
    @NotNull
    @Contract("_, _ -> this")
    ConstExprBuilder v128Const(final long low, final long high);

    /**
     * Appends {@code ref.null}, producing a nullable reference to the supplied heap type.
     *
     * @param type the heap type of the null reference
     * @return this builder after pushing {@code (ref null type)}
     * @throws NullPointerException if {@code type} is {@code null}
     * @throws WasmBuildException if the handle is foreign or undefined, a required feature is disabled or the builder
     *         is called from another thread
     * @throws IllegalStateException if the expression callback has ended
     */
    @NotNull
    @Contract("_ -> this")
    ConstExprBuilder refNull(@NotNull final HeapType type);

    /**
     * Appends {@code ref.func}, producing a non-null reference to the function's interned type.
     *
     * @param function the referenced function
     * @return this builder after pushing the typed function reference
     * @throws NullPointerException if {@code function} is {@code null}
     * @throws WasmBuildException if the function is foreign or unknown, reference types are disabled or the builder is
     *         called from another thread
     * @throws IllegalStateException if the expression callback has ended
     */
    @NotNull
    @Contract("_ -> this")
    ConstExprBuilder refFunc(@NotNull final FuncHandle function);

    /**
     * Appends {@code global.get}, producing the declared value type of an immutable visible global.
     *
     * @param global the immutable global to read
     * @return this builder after pushing the global value
     * @throws NullPointerException if {@code global} is {@code null}
     * @throws WasmBuildException if the global is foreign, unknown, mutable or not visible, a defined-global read lacks
     *         the garbage-collection feature, or the builder is called from another thread
     * @throws IllegalStateException if the expression callback has ended
     */
    @NotNull
    @Contract("_ -> this")
    ConstExprBuilder globalGet(@NotNull final GlobalHandle global);

    /**
     * Appends {@code i32.add}, changing {@code [i32 i32]} to {@code [i32]}.
     *
     * @return this builder
     * @throws WasmBuildException if the operand stack does not match, extended constants are disabled or the builder is
     *         called from another thread
     * @throws IllegalStateException if the expression callback has ended
     */
    @NotNull
    @Contract("-> this")
    ConstExprBuilder i32Add();

    /**
     * Appends {@code i32.sub}, changing {@code [i32 i32]} to {@code [i32]}.
     *
     * @return this builder
     * @throws WasmBuildException if the operand stack does not match, extended constants are disabled or the builder is
     *         called from another thread
     * @throws IllegalStateException if the expression callback has ended
     */
    @NotNull
    @Contract("-> this")
    ConstExprBuilder i32Sub();

    /**
     * Appends {@code i32.mul}, changing {@code [i32 i32]} to {@code [i32]}.
     *
     * @return this builder
     * @throws WasmBuildException if the operand stack does not match, extended constants are disabled or the builder is
     *         called from another thread
     * @throws IllegalStateException if the expression callback has ended
     */
    @NotNull
    @Contract("-> this")
    ConstExprBuilder i32Mul();

    /**
     * Appends {@code i64.add}, changing {@code [i64 i64]} to {@code [i64]}.
     *
     * @return this builder
     * @throws WasmBuildException if the operand stack does not match, extended constants are disabled or the builder is
     *         called from another thread
     * @throws IllegalStateException if the expression callback has ended
     */
    @NotNull
    @Contract("-> this")
    ConstExprBuilder i64Add();

    /**
     * Appends {@code i64.sub}, changing {@code [i64 i64]} to {@code [i64]}.
     *
     * @return this builder
     * @throws WasmBuildException if the operand stack does not match, extended constants are disabled or the builder is
     *         called from another thread
     * @throws IllegalStateException if the expression callback has ended
     */
    @NotNull
    @Contract("-> this")
    ConstExprBuilder i64Sub();

    /**
     * Appends {@code i64.mul}, changing {@code [i64 i64]} to {@code [i64]}.
     *
     * @return this builder
     * @throws WasmBuildException if the operand stack does not match, extended constants are disabled or the builder is
     *         called from another thread
     * @throws IllegalStateException if the expression callback has ended
     */
    @NotNull
    @Contract("-> this")
    ConstExprBuilder i64Mul();

    /**
     * Appends {@code struct.new}, consuming the structure fields and producing a non-null indexed reference.
     *
     * @param type the structure type
     * @return this builder
     * @throws NullPointerException if {@code type} is {@code null}
     * @throws WasmBuildException if the type is foreign, undefined or not a structure, garbage collection is disabled,
     *         the operands do not match, or the builder is called from another thread
     * @throws IllegalStateException if the expression callback has ended
     */
    @ApiStatus.Experimental
    @NotNull
    @Contract("_ -> this")
    ConstExprBuilder structNew(@NotNull final TypeHandle type);

    /**
     * Appends {@code struct.new_default}, producing a non-null indexed reference when every field is defaultable.
     *
     * @param type the structure type
     * @return this builder
     * @throws NullPointerException if {@code type} is {@code null}
     * @throws WasmBuildException if the type is foreign, undefined, not a structure or has a non-defaultable field,
     *         garbage collection is disabled, or the builder is called from another thread
     * @throws IllegalStateException if the expression callback has ended
     */
    @ApiStatus.Experimental
    @NotNull
    @Contract("_ -> this")
    ConstExprBuilder structNewDefault(@NotNull final TypeHandle type);

    /**
     * Appends {@code array.new}, consuming an element and an {@code i32} length and producing an indexed reference.
     *
     * @param type the array type
     * @return this builder
     * @throws NullPointerException if {@code type} is {@code null}
     * @throws WasmBuildException if the type is foreign, undefined or not an array, garbage collection is disabled,
     *         the operands do not match, or the builder is called from another thread
     * @throws IllegalStateException if the expression callback has ended
     */
    @ApiStatus.Experimental
    @NotNull
    @Contract("_ -> this")
    ConstExprBuilder arrayNew(@NotNull final TypeHandle type);

    /**
     * Appends {@code array.new_default}, consuming an {@code i32} length and producing an indexed reference.
     *
     * @param type the array type whose element is defaultable
     * @return this builder
     * @throws NullPointerException if {@code type} is {@code null}
     * @throws WasmBuildException if the type is foreign, undefined, not an array or has a non-defaultable element,
     *         garbage collection is disabled, the operand does not match, or the builder is called from another thread
     * @throws IllegalStateException if the expression callback has ended
     */
    @ApiStatus.Experimental
    @NotNull
    @Contract("_ -> this")
    ConstExprBuilder arrayNewDefault(@NotNull final TypeHandle type);

    /**
     * Appends {@code array.new_fixed}, consuming {@code count} elements and producing an indexed reference.
     *
     * @param type the array type
     * @param count the number of element operands to consume
     * @return this builder
     * @throws NullPointerException if {@code type} is {@code null}
     * @throws IllegalArgumentException if {@code count} is negative
     * @throws WasmBuildException if the type is foreign, undefined or not an array, garbage collection is disabled,
     *         the operands do not match, or the builder is called from another thread
     * @throws IllegalStateException if the expression callback has ended
     */
    @ApiStatus.Experimental
    @NotNull
    @Contract("_, _ -> this")
    ConstExprBuilder arrayNewFixed(@NotNull final TypeHandle type,
            @Range(from = 0, to = Integer.MAX_VALUE) final int count);

    /**
     * Appends {@code ref.i31}, changing {@code [i32]} to {@code [(ref i31)]}.
     *
     * @return this builder
     * @throws WasmBuildException if garbage collection is disabled, the operand does not match or the builder is called
     *         from another thread
     * @throws IllegalStateException if the expression callback has ended
     */
    @ApiStatus.Experimental
    @NotNull
    @Contract("-> this")
    ConstExprBuilder refI31();

    /**
     * Appends {@code any.convert_extern}, preserving the operand's nullability while converting extern to any.
     *
     * @return this builder
     * @throws WasmBuildException if garbage collection is disabled, the operand is not an extern reference or the
     *         builder is called from another thread
     * @throws IllegalStateException if the expression callback has ended
     */
    @ApiStatus.Experimental
    @NotNull
    @Contract("-> this")
    ConstExprBuilder anyConvertExtern();

    /**
     * Appends {@code extern.convert_any}, preserving the operand's nullability while converting any to extern.
     *
     * @return this builder
     * @throws WasmBuildException if garbage collection is disabled, the operand is not an any reference or the builder
     *         is called from another thread
     * @throws IllegalStateException if the expression callback has ended
     */
    @ApiStatus.Experimental
    @NotNull
    @Contract("-> this")
    ConstExprBuilder externConvertAny();
}
