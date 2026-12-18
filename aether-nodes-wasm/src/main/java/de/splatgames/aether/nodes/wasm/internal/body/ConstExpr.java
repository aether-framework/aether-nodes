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
import de.splatgames.aether.nodes.wasm.handle.FuncHandle;
import de.splatgames.aether.nodes.wasm.internal.ByteSink;
import de.splatgames.aether.nodes.wasm.internal.module.IndexResolver;
import de.splatgames.aether.nodes.wasm.internal.module.TypeRegistry;
import de.splatgames.aether.nodes.wasm.type.ValType;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;
import java.util.Objects;

/**
 * Stores one checked constant expression symbolically until module indices are final.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class ConstExpr {

    /**
     * Checked operations in instruction order.
     */
    @NotNull
    private final List<ConstOp> ops;

    /**
     * Produced value type after the final operation.
     */
    @NotNull
    private final ValType type;

    /**
     * Function references in operation order, including duplicates.
     */
    @NotNull
    private final List<FuncHandle> referencedFunctions;

    /**
     * Largest {@code array.new_fixed} operand count in the expression.
     */
    private final int maxArrayNewFixed;

    /**
     * Creates a symbolic expression from already checked operations.
     *
     * @param ops operations in instruction order
     * @param type the produced value type
     * @param referencedFunctions referenced functions in operation order
     * @throws NullPointerException if an argument or list element is {@code null}
     */
    public ConstExpr(@NotNull final List<ConstOp> ops,
            @NotNull final ValType type,
            @NotNull final List<FuncHandle> referencedFunctions) {
        this.ops = List.copyOf(ops);
        this.type = Objects.requireNonNull(type, "type");
        this.referencedFunctions = List.copyOf(referencedFunctions);
        int maximum = 0;
        for (final ConstOp op : this.ops) {
            if (op instanceof final ConstOp.Aggregate aggregate && aggregate.code() == 8) {
                maximum = Math.max(maximum, aggregate.count());
            }
        }
        this.maxArrayNewFixed = maximum;
    }

    /**
     * Returns operations in instruction order.
     *
     * @return the unmodifiable operation snapshot
     */
    @NotNull
    @Unmodifiable
    List<ConstOp> ops() {
        return this.ops;
    }

    /**
     * Returns the produced value type.
     *
     * @return the checked final stack type
     */
    @NotNull
    ValType type() {
        return this.type;
    }

    /**
     * Returns {@code ref.func} targets in operation order, including duplicates.
     *
     * @return the unmodifiable function-reference snapshot
     */
    @NotNull
    @Unmodifiable
    public List<FuncHandle> referencedFunctions() {
        return this.referencedFunctions;
    }

    /**
     * Returns the largest fixed-array operand count in this expression.
     *
     * @return the non-negative maximum, or zero when no positive count was emitted
     */
    public int maxArrayNewFixed() {
        return this.maxArrayNewFixed;
    }

    /**
     * Encodes operations with final indices and appends the expression terminator.
     *
     * @param sink the destination section payload
     * @param resolver the final module-index resolver
     * @param types the canonical type registry
     * @throws NullPointerException if an argument is {@code null}
     * @throws WasmBuildException if a symbolic handle cannot be resolved
     */
    public void encode(@NotNull final ByteSink sink,
            @NotNull final IndexResolver resolver,
            @NotNull final TypeRegistry types) {
        Objects.requireNonNull(sink, "sink");
        Objects.requireNonNull(resolver, "resolver");
        Objects.requireNonNull(types, "types");
        for (final ConstOp op : this.ops) {
            switch (op) {
                case final ConstOp.Simple simple -> {
                    if (simple.prefix() == 0) {
                        sink.u8(simple.code());
                    } else {
                        sink.u8(simple.prefix()).u32(simple.code());
                    }
                }
                case final ConstOp.I32Const constant -> sink.u8(0x41).s32(constant.value());
                case final ConstOp.I64Const constant -> sink.u8(0x42).s64(constant.value());
                case final ConstOp.F32Const constant -> sink.u8(0x43).f32Bits(constant.bits());
                case final ConstOp.F64Const constant -> sink.u8(0x44).f64Bits(constant.bits());
                case final ConstOp.V128Const constant -> sink.u8(0xFD).u32(12)
                        .f64Bits(constant.low()).f64Bits(constant.high());
                case final ConstOp.Aggregate aggregate -> {
                    sink.u8(0xFB).u32(aggregate.code()).u32(types.typeIndex(aggregate.type()));
                    if (aggregate.count() >= 0) {
                        sink.u32(aggregate.count());
                    }
                }
                case final ConstOp.RefNull reference -> {
                    sink.u8(0xD0);
                    types.encodeHeapType(sink, reference.type());
                }
                case final ConstOp.RefFunc reference ->
                        sink.u8(0xD2).u32(resolver.functionIndex(reference.function()));
                case final ConstOp.GlobalGet get ->
                        sink.u8(0x23).u32(resolver.globalIndex(get.global()));
            }
        }
        sink.u8(0x0B);
    }
}
