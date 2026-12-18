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

import de.splatgames.aether.nodes.wasm.WasmBuildException;
import de.splatgames.aether.nodes.wasm.code.ConstExprBuilder;
import de.splatgames.aether.nodes.wasm.feature.WasmFeature;
import de.splatgames.aether.nodes.wasm.handle.FuncHandle;
import de.splatgames.aether.nodes.wasm.handle.GlobalHandle;
import de.splatgames.aether.nodes.wasm.handle.TypeHandle;
import de.splatgames.aether.nodes.wasm.internal.module.TypeRegistry;
import de.splatgames.aether.nodes.wasm.type.AbsHeapType;
import de.splatgames.aether.nodes.wasm.type.ArrayType;
import de.splatgames.aether.nodes.wasm.type.CompositeType;
import de.splatgames.aether.nodes.wasm.type.FieldType;
import de.splatgames.aether.nodes.wasm.type.FuncType;
import de.splatgames.aether.nodes.wasm.type.HeapType;
import de.splatgames.aether.nodes.wasm.type.Mutability;
import de.splatgames.aether.nodes.wasm.type.NumType;
import de.splatgames.aether.nodes.wasm.type.RefType;
import de.splatgames.aether.nodes.wasm.type.StorageType;
import de.splatgames.aether.nodes.wasm.type.StructType;
import de.splatgames.aether.nodes.wasm.type.ValType;
import de.splatgames.aether.nodes.wasm.type.VecType;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

/**
 * Checks and records one symbolic WebAssembly constant expression.
 *
 * <p>The mutable encoder belongs to the thread that creates it. Closing precedes thread checking so a spent callback
 * always fails consistently, regardless of the calling thread.
 *
 * <p>Its instruction typing mirrors {@code CodeValidator}; a rule changed in one is changed in the other.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class ConstExprEncoder implements ConstExprBuilder {

    /**
     * Module services used for features, types and symbolic declarations.
     */
    @NotNull
    private final ConstContext context;

    /**
     * Human-readable expression name included in failures.
     */
    @NotNull
    private final String subject;

    /**
     * Required final value type.
     */
    @NotNull
    private final ValType expected;

    /**
     * Whether module-defined globals are visible in this expression context.
     */
    private final boolean definedGlobalsVisible;

    /**
     * Thread that owns this callback-scoped encoder.
     */
    @NotNull
    private final Thread owner;

    /**
     * Checked symbolic operations in instruction order.
     */
    @NotNull
    private final List<ConstOp> ops = new ArrayList<>();

    /**
     * Current operand stack from bottom to top.
     */
    @NotNull
    private final List<ValType> stack = new ArrayList<>();

    /**
     * Function references in operation order, including duplicates.
     */
    @NotNull
    private final List<FuncHandle> referencedFunctions = new ArrayList<>();

    /**
     * Whether the callback may no longer use this encoder.
     */
    private boolean closed;

    /**
     * Creates an empty constant-expression encoder owned by the current thread.
     *
     * @param context module services for checking symbolic declarations
     * @param subject human-readable expression name for failures
     * @param expected required result type
     * @param definedGlobalsVisible whether module-defined globals may be read
     * @throws NullPointerException if a reference argument is {@code null}
     */
    public ConstExprEncoder(@NotNull final ConstContext context,
            @NotNull final String subject,
            @NotNull final ValType expected,
            final boolean definedGlobalsVisible) {
        this.context = Objects.requireNonNull(context, "context");
        this.subject = Objects.requireNonNull(subject, "subject");
        this.expected = Objects.requireNonNull(expected, "expected");
        this.definedGlobalsVisible = definedGlobalsVisible;
        this.owner = Thread.currentThread();
    }

    /**
     * Records an {@code i32.const} operation.
     *
     * @param value the signed constant
     * @return this builder
     */
    @NotNull
    @Override
    public ConstExprBuilder i32Const(final int value) {
        requireOpenAndOwner();
        this.ops.add(new ConstOp.I32Const(value));
        this.stack.add(NumType.I32);
        return this;
    }

    /**
     * Records an {@code i64.const} operation.
     *
     * @param value the signed constant
     * @return this builder
     */
    @NotNull
    @Override
    public ConstExprBuilder i64Const(final long value) {
        requireOpenAndOwner();
        this.ops.add(new ConstOp.I64Const(value));
        this.stack.add(NumType.I64);
        return this;
    }

    /**
     * Records an {@code f32.const} raw bit pattern.
     *
     * @param bits the raw IEEE 754 bits
     * @return this builder
     */
    @NotNull
    @Override
    public ConstExprBuilder f32ConstBits(final int bits) {
        requireOpenAndOwner();
        this.ops.add(new ConstOp.F32Const(bits));
        this.stack.add(NumType.F32);
        return this;
    }

    /**
     * Records an {@code f64.const} raw bit pattern.
     *
     * @param bits the raw IEEE 754 bits
     * @return this builder
     */
    @NotNull
    @Override
    public ConstExprBuilder f64ConstBits(final long bits) {
        requireOpenAndOwner();
        this.ops.add(new ConstOp.F64Const(bits));
        this.stack.add(NumType.F64);
        return this;
    }

    /**
     * Records a {@code v128.const} raw bit pattern.
     *
     * @param low bytes zero through seven in little-endian order
     * @param high bytes eight through fifteen in little-endian order
     * @return this builder
     */
    @NotNull
    @Override
    public ConstExprBuilder v128Const(final long low, final long high) {
        requireOpenAndOwner();
        requireFeature("v128.const", WasmFeature.SIMD);
        this.ops.add(new ConstOp.V128Const(low, high));
        this.stack.add(VecType.V128);
        return this;
    }

    /**
     * Records a typed null reference.
     *
     * @param type the abstract or indexed heap type
     * @return this builder
     * @throws NullPointerException if {@code type} is {@code null}
     */
    @NotNull
    @Override
    public ConstExprBuilder refNull(@NotNull final HeapType type) {
        requireOpenAndOwner();
        Objects.requireNonNull(type, "type");
        this.context.types().requireHeapType(type, this.subject);
        this.ops.add(new ConstOp.RefNull(type));
        this.stack.add(new RefType(true, type));
        return this;
    }

    /**
     * Records a symbolic function reference.
     *
     * @param function the target function
     * @return this builder
     * @throws NullPointerException if {@code function} is {@code null}
     */
    @NotNull
    @Override
    public ConstExprBuilder refFunc(@NotNull final FuncHandle function) {
        requireOpenAndOwner();
        Objects.requireNonNull(function, "function");
        requireFeature("ref.func", WasmFeature.REFERENCE_TYPES);
        final TypeHandle type = this.context.functionTypeHandle(function);
        this.ops.add(new ConstOp.RefFunc(function));
        this.stack.add(new RefType(false, new HeapType.Indexed(type)));
        this.referencedFunctions.add(function);
        return this;
    }

    /**
     * Records a symbolic global read after checking constant-expression visibility.
     *
     * @param global the global to read
     * @return this builder
     * @throws NullPointerException if {@code global} is {@code null}
     */
    @NotNull
    @Override
    public ConstExprBuilder globalGet(@NotNull final GlobalHandle global) {
        requireOpenAndOwner();
        Objects.requireNonNull(global, "global");
        final boolean imported = this.context.isImportedGlobal(global);
        if (global.type().mutability() == Mutability.VAR) {
            throw WasmBuildException.of(
                    "global.get of the mutable " + global + " is not constant");
        }
        if (!imported && !this.definedGlobalsVisible) {
            throw WasmBuildException.of(
                    this.subject + " may read only imported globals, but " + global + " is defined in the module");
        }
        if (!imported) {
            requireFeature("global.get of the defined global " + global + " in " + this.subject, WasmFeature.GC);
        }
        this.ops.add(new ConstOp.GlobalGet(global));
        this.stack.add(global.type().type());
        return this;
    }

    /**
     * Records extended constant-expression integer addition.
     *
     * @return this builder
     */
    @NotNull
    @Override
    public ConstExprBuilder i32Add() {
        return binary("i32.add", 0x6A, NumType.I32);
    }

    /**
     * Records extended constant-expression integer subtraction.
     *
     * @return this builder
     */
    @NotNull
    @Override
    public ConstExprBuilder i32Sub() {
        return binary("i32.sub", 0x6B, NumType.I32);
    }

    /**
     * Records extended constant-expression integer multiplication.
     *
     * @return this builder
     */
    @NotNull
    @Override
    public ConstExprBuilder i32Mul() {
        return binary("i32.mul", 0x6C, NumType.I32);
    }

    /**
     * Records extended constant-expression long integer addition.
     *
     * @return this builder
     */
    @NotNull
    @Override
    public ConstExprBuilder i64Add() {
        return binary("i64.add", 0x7C, NumType.I64);
    }

    /**
     * Records extended constant-expression long integer subtraction.
     *
     * @return this builder
     */
    @NotNull
    @Override
    public ConstExprBuilder i64Sub() {
        return binary("i64.sub", 0x7D, NumType.I64);
    }

    /**
     * Records extended constant-expression long integer multiplication.
     *
     * @return this builder
     */
    @NotNull
    @Override
    public ConstExprBuilder i64Mul() {
        return binary("i64.mul", 0x7E, NumType.I64);
    }

    /**
     * Records structure construction after consuming its fields in declaration order.
     *
     * @param type the structure type
     * @return this builder
     * @throws NullPointerException if {@code type} is {@code null}
     */
    @NotNull
    @Override
    public ConstExprBuilder structNew(@NotNull final TypeHandle type) {
        requireOpenAndOwner();
        Objects.requireNonNull(type, "type");
        requireFeature("struct.new", WasmFeature.GC);
        final StructType structure = requireStruct(type, "struct.new");
        final List<ValType> fields = new ArrayList<>(structure.fields().size());
        for (final FieldType field : structure.fields()) {
            fields.add(TypeRegistry.unpack(field.storage()));
        }
        consume("struct.new", fields);
        this.ops.add(new ConstOp.Aggregate(0, type, -1));
        this.stack.add(ref(type));
        return this;
    }

    /**
     * Records default structure construction after checking each field.
     *
     * @param type the structure type
     * @return this builder
     * @throws NullPointerException if {@code type} is {@code null}
     */
    @NotNull
    @Override
    public ConstExprBuilder structNewDefault(@NotNull final TypeHandle type) {
        requireOpenAndOwner();
        Objects.requireNonNull(type, "type");
        requireFeature("struct.new_default", WasmFeature.GC);
        final StructType structure = requireStruct(type, "struct.new_default");
        for (int index = 0; index < structure.fields().size(); index++) {
            final StorageType storage = structure.fields().get(index).storage();
            if (!TypeRegistry.isDefaultable(storage)) {
                throw WasmBuildException.of(
                        "struct.new_default requires defaultable fields, but field " + index + " of " + type
                                + " has the type " + storage + " in " + this.subject);
            }
        }
        this.ops.add(new ConstOp.Aggregate(1, type, -1));
        this.stack.add(ref(type));
        return this;
    }

    /**
     * Records array construction from one element and an {@code i32} length.
     *
     * @param type the array type
     * @return this builder
     * @throws NullPointerException if {@code type} is {@code null}
     */
    @NotNull
    @Override
    public ConstExprBuilder arrayNew(@NotNull final TypeHandle type) {
        requireOpenAndOwner();
        Objects.requireNonNull(type, "type");
        requireFeature("array.new", WasmFeature.GC);
        final ArrayType array = requireArray(type, "array.new");
        consume("array.new", List.of(TypeRegistry.unpack(array.element().storage()), NumType.I32));
        this.ops.add(new ConstOp.Aggregate(6, type, -1));
        this.stack.add(ref(type));
        return this;
    }

    /**
     * Records default array construction from an {@code i32} length.
     *
     * @param type the array type
     * @return this builder
     * @throws NullPointerException if {@code type} is {@code null}
     */
    @NotNull
    @Override
    public ConstExprBuilder arrayNewDefault(@NotNull final TypeHandle type) {
        requireOpenAndOwner();
        Objects.requireNonNull(type, "type");
        requireFeature("array.new_default", WasmFeature.GC);
        final ArrayType array = requireArray(type, "array.new_default");
        if (!TypeRegistry.isDefaultable(array.element().storage())) {
            throw WasmBuildException.of(
                    "array.new_default requires a defaultable element, but the element of " + type + " has the type "
                            + array.element().storage() + " in " + this.subject);
        }
        consume("array.new_default", List.of(NumType.I32));
        this.ops.add(new ConstOp.Aggregate(7, type, -1));
        this.stack.add(ref(type));
        return this;
    }

    /**
     * Records fixed array construction without allocating in proportion to its immediate count.
     *
     * @param type the array type
     * @param count the number of operands used as elements
     * @return this builder
     * @throws NullPointerException if {@code type} is {@code null}
     * @throws IllegalArgumentException if {@code count} is negative
     */
    @NotNull
    @Override
    public ConstExprBuilder arrayNewFixed(@NotNull final TypeHandle type, final int count) {
        requireOpenAndOwner();
        Objects.requireNonNull(type, "type");
        if (count < 0) {
            throw new IllegalArgumentException("count must be non-negative, but was " + count);
        }
        requireFeature("array.new_fixed", WasmFeature.GC);
        final ArrayType array = requireArray(type, "array.new_fixed");
        consumeRepeated("array.new_fixed", TypeRegistry.unpack(array.element().storage()), count);
        this.ops.add(new ConstOp.Aggregate(8, type, count));
        this.stack.add(ref(type));
        return this;
    }

    /**
     * Records an unboxed 31-bit integer reference conversion.
     *
     * @return this builder
     */
    @NotNull
    @Override
    public ConstExprBuilder refI31() {
        requireOpenAndOwner();
        requireFeature("ref.i31", WasmFeature.GC);
        consume("ref.i31", List.of(NumType.I32));
        this.ops.add(new ConstOp.Simple(0xFB, 28));
        this.stack.add(new RefType(false, AbsHeapType.I31));
        return this;
    }

    /**
     * Records an external-to-internal reference conversion.
     *
     * @return this builder
     */
    @NotNull
    @Override
    public ConstExprBuilder anyConvertExtern() {
        requireOpenAndOwner();
        requireFeature("any.convert_extern", WasmFeature.GC);
        final ValType popped = consume("any.convert_extern", List.of(RefType.EXTERNREF)).getFirst();
        final RefType reference = (RefType) popped;
        this.ops.add(new ConstOp.Simple(0xFB, 26));
        this.stack.add(new RefType(reference.nullable(), AbsHeapType.ANY));
        return this;
    }

    /**
     * Records an internal-to-external reference conversion.
     *
     * @return this builder
     */
    @NotNull
    @Override
    public ConstExprBuilder externConvertAny() {
        requireOpenAndOwner();
        requireFeature("extern.convert_any", WasmFeature.GC);
        final ValType popped = consume("extern.convert_any", List.of(RefType.ANYREF)).getFirst();
        final RefType reference = (RefType) popped;
        this.ops.add(new ConstOp.Simple(0xFB, 27));
        this.stack.add(new RefType(reference.nullable(), AbsHeapType.EXTERN));
        return this;
    }

    /**
     * Closes this encoder and returns its immutable checked expression.
     *
     * @return the checked symbolic expression
     * @throws IllegalStateException if the encoder is closed
     * @throws WasmBuildException if called from another thread or the result stack is invalid
     */
    @NotNull
    public ConstExpr finish() {
        requireOpenAndOwner();
        if (this.stack.size() != 1 || !this.context.types().matches(this.stack.getFirst(), this.expected)) {
            final List<ValType> actual = List.copyOf(this.stack);
            this.closed = true;
            throw WasmBuildException.atInstruction(
                    this.subject + " must produce exactly one value of type " + this.expected,
                    null, -1, "end", List.of(this.expected), actual, null);
        }
        this.closed = true;
        return new ConstExpr(this.ops, this.stack.getFirst(), this.referencedFunctions);
    }

    /**
     * Closes this encoder without producing an expression; repeated calls have no effect.
     *
     * @throws WasmBuildException if the still-open encoder is called from another thread
     */
    public void close() {
        if (this.closed) {
            return;
        }
        requireOwner();
        this.closed = true;
    }

    /**
     * Checks and records one extended binary integer operation.
     *
     * @param wat WebAssembly text instruction name
     * @param opcode one-byte binary opcode
     * @param type operand and result type
     * @return this builder
     */
    @NotNull
    private ConstExprBuilder binary(@NotNull final String wat,
            final int opcode,
            @NotNull final ValType type) {
        requireOpenAndOwner();
        requireFeature(wat, WasmFeature.EXTENDED_CONST);
        consume(wat, List.of(type, type));
        this.ops.add(new ConstOp.Simple(0, opcode));
        this.stack.add(type);
        return this;
    }

    /**
     * Resolves and requires a structure composite.
     *
     * @param type the resolved owned type
     * @param wat the WebAssembly text instruction name
     * @return the structure composite
     */
    @NotNull
    private StructType requireStruct(@NotNull final TypeHandle type, @NotNull final String wat) {
        final CompositeType composite = this.context.types().composite(type);
        if (composite instanceof final StructType structure) {
            return structure;
        }
        throw WasmBuildException.of(
                wat + " requires a struct type, but " + type + " is "
                        + compositeKindWithArticle(composite) + " type");
    }

    /**
     * Resolves and requires an array composite.
     *
     * @param type the resolved owned type
     * @param wat the WebAssembly text instruction name
     * @return the array composite
     */
    @NotNull
    private ArrayType requireArray(@NotNull final TypeHandle type, @NotNull final String wat) {
        final CompositeType composite = this.context.types().composite(type);
        if (composite instanceof final ArrayType array) {
            return array;
        }
        throw WasmBuildException.of(
                wat + " requires an array type, but " + type + " is "
                        + compositeKindWithArticle(composite) + " type");
    }

    /**
     * Consumes a repeated operand type without allocating in proportion to the immediate count.
     *
     * @param wat WebAssembly text instruction name
     * @param expected expected repeated operand type
     * @param count number of operands to consume
     */
    private void consumeRepeated(@NotNull final String wat,
            @NotNull final ValType expected,
            final int count) {
        final List<ValType> actualStack = List.copyOf(this.stack);
        final List<ValType> renderedExpected = Collections.nCopies(Math.min(count, 16), expected);
        if (this.stack.size() < count) {
            throw operandFailure(wat, renderedExpected, actualStack);
        }
        final int start = this.stack.size() - count;
        for (int index = start; index < this.stack.size(); index++) {
            if (!this.context.types().matches(this.stack.get(index), expected)) {
                throw operandFailure(wat, renderedExpected, actualStack);
            }
        }
        this.stack.subList(start, this.stack.size()).clear();
    }

    /**
     * Creates a non-null reference to one defined type.
     *
     * @param type aggregate type handle
     * @return the non-null indexed reference
     */
    @NotNull
    private static RefType ref(@NotNull final TypeHandle type) {
        return new RefType(false, new HeapType.Indexed(type));
    }

    /**
     * Returns the diagnostic kind of a composite type with its indefinite article.
     *
     * @param composite the resolved composite
     * @return {@code a function}, {@code a struct} or {@code an array}
     */
    @NotNull
    private static String compositeKindWithArticle(@NotNull final CompositeType composite) {
        return switch (composite) {
            case final FuncType ignored -> "a function";
            case final StructType ignored -> "a struct";
            case final ArrayType ignored -> "an array";
        };
    }

    /**
     * Checks top operands and removes them, preserving their left-to-right order in the result.
     *
     * @param wat WebAssembly text instruction name
     * @param expectedOperands expected operand types from left to right
     * @return consumed actual types from left to right
     */
    @NotNull
    private List<ValType> consume(@NotNull final String wat,
            @NotNull final List<ValType> expectedOperands) {
        final List<ValType> actualStack = List.copyOf(this.stack);
        if (this.stack.size() < expectedOperands.size()) {
            throw operandFailure(wat, expectedOperands, actualStack);
        }
        final int start = this.stack.size() - expectedOperands.size();
        for (int index = expectedOperands.size() - 1; index >= 0; index--) {
            final ValType actual = this.stack.get(start + index);
            if (!this.context.types().matches(actual, expectedOperands.get(index))) {
                throw operandFailure(wat, expectedOperands, actualStack);
            }
        }
        final List<ValType> consumed = List.copyOf(this.stack.subList(start, this.stack.size()));
        this.stack.subList(start, this.stack.size()).clear();
        return consumed;
    }

    /**
     * Creates a structured operand-stack failure.
     *
     * @param wat WebAssembly text instruction name
     * @param expectedOperands expected operand types
     * @param actualStack complete current operand stack
     * @return the build failure
     */
    @NotNull
    private WasmBuildException operandFailure(@NotNull final String wat,
            @NotNull final List<ValType> expectedOperands,
            @NotNull final List<ValType> actualStack) {
        return WasmBuildException.atInstruction(
                wat + " expects " + WasmBuildException.renderStack(expectedOperands) + " but " + this.subject
                        + " has " + WasmBuildException.renderStack(actualStack) + " on the stack",
                null, -1, wat, expectedOperands, actualStack, null);
    }

    /**
     * Requires a feature for one instruction.
     *
     * @param wat instruction or contextual operation name
     * @param feature required feature
     */
    private void requireFeature(@NotNull final String wat, @NotNull final WasmFeature feature) {
        if (!this.context.features().has(feature)) {
            throw WasmBuildException.of(
                    wat + " in " + this.subject + " requires the " + feature + " feature, which is not enabled");
        }
    }

    /**
     * Checks lifecycle before thread confinement.
     *
     * @throws IllegalStateException if the constant-expression encoder is closed
     */
    private void requireOpenAndOwner() {
        if (this.closed) {
            throw new IllegalStateException("the constant expression builder of " + this.subject + " is closed");
        }
        requireOwner();
    }

    /**
     * Requires the creating thread while the encoder is open.
     */
    private void requireOwner() {
        final Thread current = Thread.currentThread();
        if (current != this.owner) {
            throw WasmBuildException.of(
                    "the constant expression builder of " + this.subject + " is confined to thread "
                            + this.owner.getName() + "; called from thread " + current.getName());
        }
    }
}
