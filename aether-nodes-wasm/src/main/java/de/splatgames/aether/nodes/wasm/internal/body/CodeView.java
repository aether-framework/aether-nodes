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

import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.wasm.WasmBuildException;
import de.splatgames.aether.nodes.wasm.code.BlockCodeBuilder;
import de.splatgames.aether.nodes.wasm.code.BlockType;
import de.splatgames.aether.nodes.wasm.code.Catch;
import de.splatgames.aether.nodes.wasm.code.CodeBuilder;
import de.splatgames.aether.nodes.wasm.code.Label;
import de.splatgames.aether.nodes.wasm.code.Local;
import de.splatgames.aether.nodes.wasm.code.MemArg;
import de.splatgames.aether.nodes.wasm.code.MemoryOp;
import de.splatgames.aether.nodes.wasm.code.NumericOp;
import de.splatgames.aether.nodes.wasm.code.SimdOp;
import de.splatgames.aether.nodes.wasm.handle.DataHandle;
import de.splatgames.aether.nodes.wasm.handle.ElemHandle;
import de.splatgames.aether.nodes.wasm.handle.FuncHandle;
import de.splatgames.aether.nodes.wasm.handle.GlobalHandle;
import de.splatgames.aether.nodes.wasm.handle.MemoryHandle;
import de.splatgames.aether.nodes.wasm.handle.TableHandle;
import de.splatgames.aether.nodes.wasm.handle.TagHandle;
import de.splatgames.aether.nodes.wasm.handle.TypeHandle;
import de.splatgames.aether.nodes.wasm.internal.DebugNames;
import de.splatgames.aether.nodes.wasm.internal.OperatorChecker;
import de.splatgames.aether.nodes.wasm.type.HeapType;
import de.splatgames.aether.nodes.wasm.type.RefType;
import de.splatgames.aether.nodes.wasm.type.ValType;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;

/**
 * Provides one lifecycle-scoped public view of a function body's shared encoding engine.
 *
 * <p>The top-level view relies on the engine lifecycle. A nested structured-instruction view also closes when its
 * callback returns, while outer views remain usable and continue to append to the same instruction stream.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class CodeView implements BlockCodeBuilder {

    /**
     * Shared body encoding engine.
     */
    @NotNull
    private final BodyEncoder encoder;

    /**
     * Label fixed to this view's structured instruction.
     */
    @NotNull
    private final Label label;

    /**
     * Nested structure description, or {@code null} for the top-level view.
     */
    @Nullable
    private final String description;

    /**
     * Whether a nested callback has returned.
     */
    private boolean closed;

    /**
     * Creates a view with a fixed branch target.
     *
     * @param encoder shared body engine
     * @param label body-owned label fixed to this view
     * @param description nested structure description, or {@code null} for the top-level view
     * @throws NullPointerException if {@code encoder} or {@code label} is {@code null}
     */
    CodeView(@NotNull final BodyEncoder encoder,
            @NotNull final Label label,
            @Nullable final String description) {
        this.encoder = Objects.requireNonNull(encoder, "encoder");
        this.label = Objects.requireNonNull(label, "label");
        this.description = description;
    }

    /**
     * Closes a nested view; repeated calls and top-level calls have no additional effect.
     */
    void close() {
        if (this.description != null) {
            this.closed = true;
        }
    }

    /**
     * Delegates parameter lookup to the shared body engine.
     *
     * @param index zero-based parameter index
     * @return the stable parameter local
     */
    @NotNull
    @Override
    public Local param(@Range(from = 0, to = Integer.MAX_VALUE) final int index) {
        requireOpen();
        return this.encoder.param(index);
    }

    /**
     * Delegates local declaration to the shared body engine.
     *
     * @param type declared local type
     * @param debugName optional arbitrary debug name
     * @return the new local identity
     */
    @NotNull
    @Override
    public Local newLocal(@NotNull final ValType type, @Nullable final String debugName) {
        requireOpen();
        return this.encoder.newLocal(type, debugName);
    }

    /**
     * Delegates callback-form block emission to the shared body engine.
     *
     * @param type block signature
     * @param body nested body callback
     * @return this view after the implicit end
     */
    @NotNull
    @Override
    public CodeBuilder block(@NotNull final BlockType type,
            @NotNull final Consumer<BlockCodeBuilder> body) {
        requireOpen();
        this.encoder.callbackControl("block", 0x02, OperatorChecker.FrameKind.BLOCK, type, body);
        return this;
    }

    /**
     * Delegates callback-form loop emission to the shared body engine.
     *
     * @param type loop signature
     * @param body nested body callback
     * @return this view after the implicit end
     */
    @NotNull
    @Override
    public CodeBuilder loop(@NotNull final BlockType type,
            @NotNull final Consumer<BlockCodeBuilder> body) {
        requireOpen();
        this.encoder.callbackControl("loop", 0x03, OperatorChecker.FrameKind.LOOP, type, body);
        return this;
    }

    /**
     * Delegates callback-form conditional emission to the shared body engine.
     *
     * @param type conditional signature
     * @param thenBody then-branch callback
     * @param elseBody optional else-branch callback
     * @return this view after the implicit end
     */
    @NotNull
    @Override
    public CodeBuilder ifThenElse(@NotNull final BlockType type,
            @NotNull final Consumer<BlockCodeBuilder> thenBody,
            @Nullable final Consumer<BlockCodeBuilder> elseBody) {
        requireOpen();
        this.encoder.ifThenElse(type, thenBody, elseBody);
        return this;
    }

    /**
     * Delegates callback-form {@code try_table} emission to the shared body engine.
     *
     * @param type exception-region signature
     * @param catches ordered catch clauses
     * @param body protected body callback
     * @return this view after the implicit end
     */
    @NotNull
    @Override
    public CodeBuilder tryTable(@NotNull final BlockType type,
            @NotNull final List<Catch> catches,
            @NotNull final Consumer<BlockCodeBuilder> body) {
        requireOpen();
        this.encoder.tryTable(type, catches, body);
        return this;
    }

    /**
     * Delegates a begin-form block to the shared body engine.
     *
     * @param type block signature
     * @return the new block label
     */
    @NotNull
    @Override
    public Label beginBlock(@NotNull final BlockType type) {
        requireOpen();
        return this.encoder.beginBlock(type);
    }

    /**
     * Delegates a begin-form loop to the shared body engine.
     *
     * @param type loop signature
     * @return the new loop label
     */
    @NotNull
    @Override
    public Label beginLoop(@NotNull final BlockType type) {
        requireOpen();
        return this.encoder.beginLoop(type);
    }

    /**
     * Delegates a begin-form conditional to the shared body engine.
     *
     * @param type conditional signature
     * @return the new conditional label
     */
    @NotNull
    @Override
    public Label beginIf(@NotNull final BlockType type) {
        requireOpen();
        return this.encoder.beginIf(type);
    }

    /**
     * Delegates a begin-form {@code try_table} to the shared body engine.
     *
     * @param type exception-region signature
     * @param catches ordered catch clauses
     * @return the new exception-region label
     */
    @NotNull
    @Override
    public Label beginTryTable(@NotNull final BlockType type, @NotNull final List<Catch> catches) {
        requireOpen();
        return this.encoder.beginTryTable(type, catches);
    }

    /**
     * Delegates an else delimiter to the shared body engine.
     *
     * @return this view after starting the else branch
     */
    @NotNull
    @Override
    public CodeBuilder elseBranch() {
        requireOpen();
        this.encoder.elseBranch();
        return this;
    }

    /**
     * Delegates an unconditional branch to the shared body engine.
     *
     * @param target open branch target
     * @return this view after emitting the branch
     */
    @NotNull
    @Override
    public CodeBuilder br(@NotNull final Label target) {
        requireOpen();
        this.encoder.br(target);
        return this;
    }

    /**
     * Delegates a branch-hint request to the shared body engine.
     *
     * @param likely whether the condition is expected to be non-zero
     * @return this view after recording the hint
     */
    @NotNull
    @Override
    public CodeBuilder branchHint(final boolean likely) {
        requireOpen();
        this.encoder.branchHint(likely);
        return this;
    }

    /**
     * Delegates a conditional branch to the shared body engine.
     *
     * @param target open branch target
     * @return this view after emitting the branch
     */
    @NotNull
    @Override
    public CodeBuilder brIf(@NotNull final Label target) {
        requireOpen();
        this.encoder.brIf(target);
        return this;
    }

    /**
     * Delegates a branch-on-null instruction to the shared body engine.
     *
     * @param target open branch target
     * @return this view after emitting the branch
     */
    @NotNull
    @Override
    public CodeBuilder brOnNull(@NotNull final Label target) {
        requireOpen();
        this.encoder.brOnNull(target);
        return this;
    }

    /**
     * Delegates a branch-on-non-null instruction to the shared body engine.
     *
     * @param target open branch target
     * @return this view after emitting the branch
     */
    @NotNull
    @Override
    public CodeBuilder brOnNonNull(@NotNull final Label target) {
        requireOpen();
        this.encoder.brOnNonNull(target);
        return this;
    }

    /**
     * Delegates a copied branch table to the shared body engine.
     *
     * @param targets non-default targets
     * @param defaultTarget default target
     * @return this view after emitting the branch table
     */
    @NotNull
    @Override
    public CodeBuilder brTable(@NotNull final List<Label> targets,
            @NotNull final Label defaultTarget) {
        requireOpen();
        this.encoder.brTable(targets, defaultTarget);
        return this;
    }

    /**
     * Delegates a function return to the shared body engine.
     *
     * @return this view after emitting the return
     */
    @NotNull
    @Override
    public CodeBuilder returnValue() {
        requireOpen();
        this.encoder.returnValue();
        return this;
    }

    /**
     * Delegates a direct function call to the shared body engine.
     *
     * @param function called function
     * @return this view after emitting the call
     */
    @NotNull
    @Override
    public CodeBuilder call(@NotNull final FuncHandle function) {
        requireOpen();
        this.encoder.call(function);
        return this;
    }

    /**
     * Delegates an indirect function call to the shared body engine.
     *
     * @param table function-reference table
     * @param type expected function type
     * @return this view after emitting the call
     */
    @NotNull
    @Override
    public CodeBuilder callIndirect(@NotNull final TableHandle table,
            @NotNull final TypeHandle type) {
        requireOpen();
        this.encoder.callIndirect(table, type);
        return this;
    }

    /**
     * Delegates a direct tail call to the shared body engine.
     *
     * @param function tail-called function
     * @return this view after emitting the tail call
     */
    @NotNull
    @Override
    public CodeBuilder returnCall(@NotNull final FuncHandle function) {
        requireOpen();
        this.encoder.returnCall(function);
        return this;
    }

    /**
     * Delegates an indirect tail call to the shared body engine.
     *
     * @param table function-reference table
     * @param type expected function type
     * @return this view after emitting the tail call
     */
    @NotNull
    @Override
    public CodeBuilder returnCallIndirect(@NotNull final TableHandle table,
            @NotNull final TypeHandle type) {
        requireOpen();
        this.encoder.returnCallIndirect(table, type);
        return this;
    }

    /**
     * Delegates a typed reference call to the shared body engine.
     *
     * @param type function type of the reference
     * @return this view after emitting the call
     */
    @NotNull
    @Override
    public CodeBuilder callRef(@NotNull final TypeHandle type) {
        requireOpen();
        this.encoder.callRef(type);
        return this;
    }

    /**
     * Delegates a typed reference tail call to the shared body engine.
     *
     * @param type function type of the reference
     * @return this view after emitting the tail call
     */
    @NotNull
    @Override
    public CodeBuilder returnCallRef(@NotNull final TypeHandle type) {
        requireOpen();
        this.encoder.returnCallRef(type);
        return this;
    }

    /**
     * Delegates unreachable emission to the shared body engine.
     *
     * @return this view after emitting {@code unreachable}
     */
    @NotNull
    @Override
    public CodeBuilder unreachable() {
        requireOpen();
        this.encoder.unreachable();
        return this;
    }

    /**
     * Delegates nop emission to the shared body engine.
     *
     * @return this view after emitting {@code nop}
     */
    @NotNull
    @Override
    public CodeBuilder nop() {
        requireOpen();
        this.encoder.nop();
        return this;
    }

    /**
     * Delegates drop emission to the shared body engine.
     *
     * @return this view after emitting {@code drop}
     */
    @NotNull
    @Override
    public CodeBuilder drop() {
        requireOpen();
        this.encoder.drop();
        return this;
    }

    /**
     * Delegates select emission to the shared body engine.
     *
     * @return this view after emitting untyped {@code select}
     */
    @NotNull
    @Override
    public CodeBuilder select() {
        requireOpen();
        this.encoder.select();
        return this;
    }

    /**
     * Delegates typed selection to the shared body engine.
     *
     * @param type selected value type
     * @return this view after emitting typed {@code select}
     */
    @NotNull
    @Override
    public CodeBuilder select(@NotNull final ValType type) {
        requireOpen();
        this.encoder.select(type);
        return this;
    }

    /**
     * Delegates a local read to the shared body engine.
     *
     * @param local body-owned local
     * @return this view after emitting the read
     */
    @NotNull
    @Override
    public CodeBuilder localGet(@NotNull final Local local) {
        requireOpen();
        this.encoder.localGet(local);
        return this;
    }

    /**
     * Delegates a local assignment to the shared body engine.
     *
     * @param local body-owned local
     * @return this view after emitting the assignment
     */
    @NotNull
    @Override
    public CodeBuilder localSet(@NotNull final Local local) {
        requireOpen();
        this.encoder.localSet(local);
        return this;
    }

    /**
     * Delegates a local tee to the shared body engine.
     *
     * @param local body-owned local
     * @return this view after emitting the tee
     */
    @NotNull
    @Override
    public CodeBuilder localTee(@NotNull final Local local) {
        requireOpen();
        this.encoder.localTee(local);
        return this;
    }

    /**
     * Delegates a global read to the shared body engine.
     *
     * @param global module-owned global
     * @return this view after emitting the read
     */
    @NotNull
    @Override
    public CodeBuilder globalGet(@NotNull final GlobalHandle global) {
        requireOpen();
        this.encoder.globalGet(global);
        return this;
    }

    /**
     * Delegates a global assignment to the shared body engine.
     *
     * @param global module-owned mutable global
     * @return this view after emitting the assignment
     */
    @NotNull
    @Override
    public CodeBuilder globalSet(@NotNull final GlobalHandle global) {
        requireOpen();
        this.encoder.globalSet(global);
        return this;
    }

    /**
     * Delegates a table read to the shared body engine.
     *
     * @param table table to read
     * @return this view after emitting the read
     */
    @NotNull
    @Override
    public CodeBuilder tableGet(@NotNull final TableHandle table) {
        requireOpen();
        this.encoder.tableGet(table);
        return this;
    }

    /**
     * Delegates a table assignment to the shared body engine.
     *
     * @param table table to update
     * @return this view after emitting the assignment
     */
    @NotNull
    @Override
    public CodeBuilder tableSet(@NotNull final TableHandle table) {
        requireOpen();
        this.encoder.tableSet(table);
        return this;
    }

    /**
     * Delegates a table-size query to the shared body engine.
     *
     * @param table table to query
     * @return this view after emitting the query
     */
    @NotNull
    @Override
    public CodeBuilder tableSize(@NotNull final TableHandle table) {
        requireOpen();
        this.encoder.tableSize(table);
        return this;
    }

    /**
     * Delegates table growth to the shared body engine.
     *
     * @param table table to grow
     * @return this view after emitting the operation
     */
    @NotNull
    @Override
    public CodeBuilder tableGrow(@NotNull final TableHandle table) {
        requireOpen();
        this.encoder.tableGrow(table);
        return this;
    }

    /**
     * Delegates a table fill to the shared body engine.
     *
     * @param table table to fill
     * @return this view after emitting the operation
     */
    @NotNull
    @Override
    public CodeBuilder tableFill(@NotNull final TableHandle table) {
        requireOpen();
        this.encoder.tableFill(table);
        return this;
    }

    /**
     * Delegates a table copy to the shared body engine.
     *
     * @param destination destination table
     * @param source source table
     * @return this view after emitting the operation
     */
    @NotNull
    @Override
    public CodeBuilder tableCopy(@NotNull final TableHandle destination,
            @NotNull final TableHandle source) {
        requireOpen();
        this.encoder.tableCopy(destination, source);
        return this;
    }

    /**
     * Delegates table initialization to the shared body engine.
     *
     * @param table destination table
     * @param segment source element segment
     * @return this view after emitting the operation
     */
    @NotNull
    @Override
    public CodeBuilder tableInit(@NotNull final TableHandle table,
            @NotNull final ElemHandle segment) {
        requireOpen();
        this.encoder.tableInit(table, segment);
        return this;
    }

    /**
     * Delegates an element-segment discard to the shared body engine.
     *
     * @param segment element segment to discard
     * @return this view after emitting the operation
     */
    @NotNull
    @Override
    public CodeBuilder elemDrop(@NotNull final ElemHandle segment) {
        requireOpen();
        this.encoder.elemDrop(segment);
        return this;
    }

    /**
     * Delegates one scalar memory operation to the shared body engine.
     *
     * @param operation scalar load or store
     * @param memory target memory
     * @param memArg alignment and offset
     * @return this view after emitting the operation
     */
    @NotNull
    @Override
    public CodeBuilder memory(@NotNull final MemoryOp operation,
            @NotNull final MemoryHandle memory,
            @NotNull final MemArg memArg) {
        requireOpen();
        this.encoder.memory(operation, memory, memArg);
        return this;
    }

    /**
     * Delegates a memory-size query to the shared body engine.
     *
     * @param memory memory to query
     * @return this view after emitting the query
     */
    @NotNull
    @Override
    public CodeBuilder memorySize(@NotNull final MemoryHandle memory) {
        requireOpen();
        this.encoder.memorySize(memory);
        return this;
    }

    /**
     * Delegates memory growth to the shared body engine.
     *
     * @param memory memory to grow
     * @return this view after emitting the operation
     */
    @NotNull
    @Override
    public CodeBuilder memoryGrow(@NotNull final MemoryHandle memory) {
        requireOpen();
        this.encoder.memoryGrow(memory);
        return this;
    }

    /**
     * Delegates a memory copy to the shared body engine.
     *
     * @param destination destination memory
     * @param source source memory
     * @return this view after emitting the operation
     */
    @NotNull
    @Override
    public CodeBuilder memoryCopy(@NotNull final MemoryHandle destination,
            @NotNull final MemoryHandle source) {
        requireOpen();
        this.encoder.memoryCopy(destination, source);
        return this;
    }

    /**
     * Delegates a memory fill to the shared body engine.
     *
     * @param memory memory to fill
     * @return this view after emitting the operation
     */
    @NotNull
    @Override
    public CodeBuilder memoryFill(@NotNull final MemoryHandle memory) {
        requireOpen();
        this.encoder.memoryFill(memory);
        return this;
    }

    /**
     * Delegates memory initialization to the shared body engine.
     *
     * @param memory destination memory
     * @param segment source data segment
     * @return this view after emitting the operation
     */
    @NotNull
    @Override
    public CodeBuilder memoryInit(@NotNull final MemoryHandle memory,
            @NotNull final DataHandle segment) {
        requireOpen();
        this.encoder.memoryInit(memory, segment);
        return this;
    }

    /**
     * Delegates a data-segment discard to the shared body engine.
     *
     * @param segment data segment to discard
     * @return this view after emitting the operation
     */
    @NotNull
    @Override
    public CodeBuilder dataDrop(@NotNull final DataHandle segment) {
        requireOpen();
        this.encoder.dataDrop(segment);
        return this;
    }

    /**
     * Delegates a vector constant to the shared body engine.
     *
     * @param low raw low 64 bits
     * @param high raw high 64 bits
     * @return this view after emitting the constant
     */
    @NotNull
    @Override
    public CodeBuilder v128Const(final long low, final long high) {
        requireOpen();
        this.encoder.v128Const(low, high);
        return this;
    }

    /**
     * Delegates a no-immediate SIMD operation to the shared body engine.
     *
     * @param operation SIMD operation
     * @return this view after emitting the operation
     */
    @NotNull
    @Override
    public CodeBuilder simd(@NotNull final SimdOp operation) {
        requireOpen();
        this.encoder.simd(operation);
        return this;
    }

    /**
     * Delegates a lane SIMD operation to the shared body engine.
     *
     * @param operation SIMD lane operation
     * @param lane lane index
     * @return this view after emitting the operation
     */
    @NotNull
    @Override
    public CodeBuilder simdLane(@NotNull final SimdOp operation, final int lane) {
        requireOpen();
        this.encoder.simdLane(operation, lane);
        return this;
    }

    /**
     * Delegates a SIMD shuffle to the shared body engine.
     *
     * @param lanes sixteen lane indices
     * @return this view after emitting the operation
     */
    @NotNull
    @Override
    public CodeBuilder simdShuffle(@NotNull final byte @NotNull [] lanes) {
        requireOpen();
        this.encoder.simdShuffle(lanes);
        return this;
    }

    /**
     * Delegates a SIMD memory operation to the shared body engine.
     *
     * @param operation SIMD memory operation
     * @param memory target memory
     * @param memArg alignment and offset
     * @return this view after emitting the operation
     */
    @NotNull
    @Override
    public CodeBuilder simdMemory(@NotNull final SimdOp operation,
            @NotNull final MemoryHandle memory,
            @NotNull final MemArg memArg) {
        requireOpen();
        this.encoder.simdMemory(operation, memory, memArg);
        return this;
    }

    /**
     * Delegates a SIMD memory-lane operation to the shared body engine.
     *
     * @param operation SIMD memory-lane operation
     * @param memory target memory
     * @param memArg alignment and offset
     * @param lane lane index
     * @return this view after emitting the operation
     */
    @NotNull
    @Override
    public CodeBuilder simdMemoryLane(@NotNull final SimdOp operation,
            @NotNull final MemoryHandle memory,
            @NotNull final MemArg memArg,
            final int lane) {
        requireOpen();
        this.encoder.simdMemoryLane(operation, memory, memArg, lane);
        return this;
    }

    /**
     * Delegates null-reference emission to the shared body engine.
     *
     * @param type heap type of the null reference
     * @return this view after emitting the reference
     */
    @NotNull
    @Override
    public CodeBuilder refNull(@NotNull final HeapType type) {
        requireOpen();
        this.encoder.refNull(type);
        return this;
    }

    /**
     * Delegates reference null testing to the shared body engine.
     *
     * @return this view after emitting the test
     */
    @NotNull
    @Override
    public CodeBuilder refIsNull() {
        requireOpen();
        this.encoder.refIsNull();
        return this;
    }

    /**
     * Delegates a typed function reference to the shared body engine.
     *
     * @param function referenced function
     * @return this view after emitting the reference
     */
    @NotNull
    @Override
    public CodeBuilder refFunc(@NotNull final FuncHandle function) {
        requireOpen();
        this.encoder.refFunc(function);
        return this;
    }

    /**
     * Delegates reference non-null narrowing to the shared body engine.
     *
     * @return this view after emitting the narrowing instruction
     */
    @NotNull
    @Override
    public CodeBuilder refAsNonNull() {
        requireOpen();
        this.encoder.refAsNonNull();
        return this;
    }

    /**
     * Delegates reference equality to the shared body engine.
     *
     * @return this view after emitting the operation
     */
    @NotNull
    @Override
    public CodeBuilder refEq() {
        requireOpen();
        this.encoder.refEq();
        return this;
    }

    /**
     * Delegates structure construction to the shared body engine.
     *
     * @param type structure type
     * @return this view after emitting the operation
     */
    @NotNull
    @Override
    public CodeBuilder structNew(@NotNull final TypeHandle type) {
        requireOpen();
        this.encoder.structNew(type);
        return this;
    }

    /**
     * Delegates default structure construction to the shared body engine.
     *
     * @param type structure type
     * @return this view after emitting the operation
     */
    @NotNull
    @Override
    public CodeBuilder structNewDefault(@NotNull final TypeHandle type) {
        requireOpen();
        this.encoder.structNewDefault(type);
        return this;
    }

    /**
     * Delegates unpacked structure-field reading to the shared body engine.
     *
     * @param type structure type
     * @param field field index
     * @return this view after emitting the operation
     */
    @NotNull
    @Override
    public CodeBuilder structGet(@NotNull final TypeHandle type, final int field) {
        requireOpen();
        this.encoder.structGet(type, field);
        return this;
    }

    /**
     * Delegates packed structure-field reading to the shared body engine.
     *
     * @param type structure type
     * @param field field index
     * @param signed whether to sign-extend the value
     * @return this view after emitting the operation
     */
    @NotNull
    @Override
    public CodeBuilder structGet(@NotNull final TypeHandle type, final int field, final boolean signed) {
        requireOpen();
        this.encoder.structGet(type, field, signed);
        return this;
    }

    /**
     * Delegates structure-field writing to the shared body engine.
     *
     * @param type structure type
     * @param field field index
     * @return this view after emitting the operation
     */
    @NotNull
    @Override
    public CodeBuilder structSet(@NotNull final TypeHandle type, final int field) {
        requireOpen();
        this.encoder.structSet(type, field);
        return this;
    }

    /**
     * Delegates array construction to the shared body engine.
     *
     * @param type array type
     * @return this view after emitting the operation
     */
    @NotNull
    @Override
    public CodeBuilder arrayNew(@NotNull final TypeHandle type) {
        requireOpen();
        this.encoder.arrayNew(type);
        return this;
    }

    /**
     * Delegates default array construction to the shared body engine.
     *
     * @param type array type
     * @return this view after emitting the operation
     */
    @NotNull
    @Override
    public CodeBuilder arrayNewDefault(@NotNull final TypeHandle type) {
        requireOpen();
        this.encoder.arrayNewDefault(type);
        return this;
    }

    /**
     * Delegates fixed array construction to the shared body engine.
     *
     * @param type array type
     * @param count element operand count
     * @return this view after emitting the operation
     */
    @NotNull
    @Override
    public CodeBuilder arrayNewFixed(@NotNull final TypeHandle type, final int count) {
        requireOpen();
        this.encoder.arrayNewFixed(type, count);
        return this;
    }

    /**
     * Delegates data-backed array construction to the shared body engine.
     *
     * @param type array type
     * @param data source data segment
     * @return this view after emitting the operation
     */
    @NotNull
    @Override
    public CodeBuilder arrayNewData(@NotNull final TypeHandle type, @NotNull final DataHandle data) {
        requireOpen();
        this.encoder.arrayNewData(type, data);
        return this;
    }

    /**
     * Delegates element-backed array construction to the shared body engine.
     *
     * @param type array type
     * @param element source element segment
     * @return this view after emitting the operation
     */
    @NotNull
    @Override
    public CodeBuilder arrayNewElem(@NotNull final TypeHandle type, @NotNull final ElemHandle element) {
        requireOpen();
        this.encoder.arrayNewElem(type, element);
        return this;
    }

    /**
     * Delegates unpacked array reading to the shared body engine.
     *
     * @param type array type
     * @return this view after emitting the operation
     */
    @NotNull
    @Override
    public CodeBuilder arrayGet(@NotNull final TypeHandle type) {
        requireOpen();
        this.encoder.arrayGet(type);
        return this;
    }

    /**
     * Delegates packed array reading to the shared body engine.
     *
     * @param type array type
     * @param signed whether to sign-extend the value
     * @return this view after emitting the operation
     */
    @NotNull
    @Override
    public CodeBuilder arrayGet(@NotNull final TypeHandle type, final boolean signed) {
        requireOpen();
        this.encoder.arrayGet(type, signed);
        return this;
    }

    /**
     * Delegates array writing to the shared body engine.
     *
     * @param type array type
     * @return this view after emitting the operation
     */
    @NotNull
    @Override
    public CodeBuilder arraySet(@NotNull final TypeHandle type) {
        requireOpen();
        this.encoder.arraySet(type);
        return this;
    }

    /**
     * Delegates array-length reading to the shared body engine.
     *
     * @return this view after emitting the operation
     */
    @NotNull
    @Override
    public CodeBuilder arrayLen() {
        requireOpen();
        this.encoder.arrayLen();
        return this;
    }

    /**
     * Delegates array filling to the shared body engine.
     *
     * @param type array type
     * @return this view after emitting the operation
     */
    @NotNull
    @Override
    public CodeBuilder arrayFill(@NotNull final TypeHandle type) {
        requireOpen();
        this.encoder.arrayFill(type);
        return this;
    }

    /**
     * Delegates array copying to the shared body engine.
     *
     * @param destination destination array type
     * @param source source array type
     * @return this view after emitting the operation
     */
    @NotNull
    @Override
    public CodeBuilder arrayCopy(@NotNull final TypeHandle destination, @NotNull final TypeHandle source) {
        requireOpen();
        this.encoder.arrayCopy(destination, source);
        return this;
    }

    /**
     * Delegates data-backed array initialization to the shared body engine.
     *
     * @param type array type
     * @param data source data segment
     * @return this view after emitting the operation
     */
    @NotNull
    @Override
    public CodeBuilder arrayInitData(@NotNull final TypeHandle type, @NotNull final DataHandle data) {
        requireOpen();
        this.encoder.arrayInitData(type, data);
        return this;
    }

    /**
     * Delegates element-backed array initialization to the shared body engine.
     *
     * @param type array type
     * @param element source element segment
     * @return this view after emitting the operation
     */
    @NotNull
    @Override
    public CodeBuilder arrayInitElem(@NotNull final TypeHandle type, @NotNull final ElemHandle element) {
        requireOpen();
        this.encoder.arrayInitElem(type, element);
        return this;
    }

    /**
     * Delegates reference testing to the shared body engine.
     *
     * @param type tested reference type
     * @return this view after emitting the operation
     */
    @NotNull
    @Override
    public CodeBuilder refTest(@NotNull final RefType type) {
        requireOpen();
        this.encoder.refTest(type);
        return this;
    }

    /**
     * Delegates reference casting to the shared body engine.
     *
     * @param type target reference type
     * @return this view after emitting the operation
     */
    @NotNull
    @Override
    public CodeBuilder refCast(@NotNull final RefType type) {
        requireOpen();
        this.encoder.refCast(type);
        return this;
    }

    /**
     * Delegates a successful cast branch to the shared body engine.
     *
     * @param target target label
     * @param from source reference type
     * @param to target reference type
     * @return this view after emitting the operation
     */
    @NotNull
    @Override
    public CodeBuilder brOnCast(@NotNull final Label target,
            @NotNull final RefType from,
            @NotNull final RefType to) {
        requireOpen();
        this.encoder.brOnCast(target, from, to);
        return this;
    }

    /**
     * Delegates a failed cast branch to the shared body engine.
     *
     * @param target target label
     * @param from source reference type
     * @param to target reference type
     * @return this view after emitting the operation
     */
    @NotNull
    @Override
    public CodeBuilder brOnCastFail(@NotNull final Label target,
            @NotNull final RefType from,
            @NotNull final RefType to) {
        requireOpen();
        this.encoder.brOnCastFail(target, from, to);
        return this;
    }

    /**
     * Delegates external-to-internal reference conversion to the shared body engine.
     *
     * @return this view after emitting the operation
     */
    @NotNull
    @Override
    public CodeBuilder anyConvertExtern() {
        requireOpen();
        this.encoder.anyConvertExtern();
        return this;
    }

    /**
     * Delegates internal-to-external reference conversion to the shared body engine.
     *
     * @return this view after emitting the operation
     */
    @NotNull
    @Override
    public CodeBuilder externConvertAny() {
        requireOpen();
        this.encoder.externConvertAny();
        return this;
    }

    /**
     * Delegates 31-bit reference construction to the shared body engine.
     *
     * @return this view after emitting the operation
     */
    @NotNull
    @Override
    public CodeBuilder refI31() {
        requireOpen();
        this.encoder.refI31();
        return this;
    }

    /**
     * Delegates 31-bit reference extraction to the shared body engine.
     *
     * @param signed whether to sign-extend the payload
     * @return this view after emitting the operation
     */
    @NotNull
    @Override
    public CodeBuilder i31Get(final boolean signed) {
        requireOpen();
        this.encoder.i31Get(signed);
        return this;
    }

    /**
     * Delegates a tagged throw to the shared body engine.
     *
     * @param tag exception tag
     * @return this view after emitting the throw
     */
    @NotNull
    @Override
    public CodeBuilder throwTag(@NotNull final TagHandle tag) {
        requireOpen();
        this.encoder.throwTag(tag);
        return this;
    }

    /**
     * Delegates an exception-reference throw to the shared body engine.
     *
     * @return this view after emitting the throw
     */
    @NotNull
    @Override
    public CodeBuilder throwRef() {
        requireOpen();
        this.encoder.throwRef();
        return this;
    }

    /**
     * Delegates a 32-bit integer constant to the shared body engine.
     *
     * @param value signed constant value
     * @return this view after emitting the constant
     */
    @NotNull
    @Override
    public CodeBuilder i32Const(final int value) {
        requireOpen();
        this.encoder.i32Const(value);
        return this;
    }

    /**
     * Delegates a 64-bit integer constant to the shared body engine.
     *
     * @param value signed constant value
     * @return this view after emitting the constant
     */
    @NotNull
    @Override
    public CodeBuilder i64Const(final long value) {
        requireOpen();
        this.encoder.i64Const(value);
        return this;
    }

    /**
     * Delegates a 32-bit floating-point bit pattern to the shared body engine.
     *
     * @param rawBits raw IEEE 754 bits
     * @return this view after emitting the constant
     */
    @NotNull
    @Override
    public CodeBuilder f32ConstBits(final int rawBits) {
        requireOpen();
        this.encoder.f32ConstBits(rawBits);
        return this;
    }

    /**
     * Delegates a 64-bit floating-point bit pattern to the shared body engine.
     *
     * @param rawBits raw IEEE 754 bits
     * @return this view after emitting the constant
     */
    @NotNull
    @Override
    public CodeBuilder f64ConstBits(final long rawBits) {
        requireOpen();
        this.encoder.f64ConstBits(rawBits);
        return this;
    }

    /**
     * Delegates one catalogued numeric operation to the shared body engine.
     *
     * @param operation numeric operation descriptor
     * @return this view after emitting the operation
     */
    @NotNull
    @Override
    public CodeBuilder numeric(@NotNull final NumericOp operation) {
        requireOpen();
        this.encoder.numeric(operation);
        return this;
    }

    /**
     * Delegates {@code i32.add} to the shared body engine.
     *
     * @return this view after emitting {@code i32.add}
     */
    @NotNull
    @Override
    public CodeBuilder i32Add() {
        requireOpen();
        this.encoder.i32Add();
        return this;
    }

    /**
     * Delegates {@code i32.sub} to the shared body engine.
     *
     * @return this view after emitting {@code i32.sub}
     */
    @NotNull
    @Override
    public CodeBuilder i32Sub() {
        requireOpen();
        this.encoder.i32Sub();
        return this;
    }

    /**
     * Delegates {@code i32.mul} to the shared body engine.
     *
     * @return this view after emitting {@code i32.mul}
     */
    @NotNull
    @Override
    public CodeBuilder i32Mul() {
        requireOpen();
        this.encoder.i32Mul();
        return this;
    }

    /**
     * Delegates {@code i32.eqz} to the shared body engine.
     *
     * @return this view after emitting {@code i32.eqz}
     */
    @NotNull
    @Override
    public CodeBuilder i32Eqz() {
        requireOpen();
        this.encoder.i32Eqz();
        return this;
    }

    /**
     * Delegates {@code i64.add} to the shared body engine.
     *
     * @return this view after emitting {@code i64.add}
     */
    @NotNull
    @Override
    public CodeBuilder i64Add() {
        requireOpen();
        this.encoder.i64Add();
        return this;
    }

    /**
     * Delegates {@code i64.sub} to the shared body engine.
     *
     * @return this view after emitting {@code i64.sub}
     */
    @NotNull
    @Override
    public CodeBuilder i64Sub() {
        requireOpen();
        this.encoder.i64Sub();
        return this;
    }

    /**
     * Delegates {@code i64.mul} to the shared body engine.
     *
     * @return this view after emitting {@code i64.mul}
     */
    @NotNull
    @Override
    public CodeBuilder i64Mul() {
        requireOpen();
        this.encoder.i64Mul();
        return this;
    }

    /**
     * Delegates a source mark to the shared body engine.
     *
     * @param span source span associated with the next instruction
     * @return this view
     */
    @NotNull
    @Override
    public CodeBuilder mark(@NotNull final Span span) {
        requireOpen();
        this.encoder.mark(span);
        return this;
    }

    /**
     * Delegates an explicit structured end to the shared body engine.
     *
     * @return this view after closing the frame
     */
    @NotNull
    @Override
    public CodeBuilder end() {
        requireOpen();
        this.encoder.end();
        return this;
    }

    /**
     * Returns the shared engine's current operand-stack snapshot.
     *
     * @return innermost-frame values in bottom-first order
     */
    @NotNull
    @Unmodifiable
    @Override
    public List<ValType> stack() {
        requireOpen();
        return this.encoder.stack();
    }

    /**
     * Reports the shared engine's current reachability state.
     *
     * @return whether the innermost frame is unreachable
     */
    @Override
    public boolean isUnreachable() {
        requireOpen();
        return this.encoder.isUnreachable();
    }

    /**
     * Returns the shared engine's next instruction offset.
     *
     * @return instruction bytes written so far
     */
    @Range(from = 0, to = Integer.MAX_VALUE)
    @Override
    public int bodyOffset() {
        requireOpen();
        return this.encoder.bodyOffset();
    }

    /**
     * Returns the label fixed when this view was created.
     *
     * @return the body-owned branch target
     */
    @NotNull
    @Override
    public Label breakLabel() {
        requireOpen();
        return this.label;
    }

    /**
     * Returns a bounded function and optional structured-instruction description.
     *
     * @return text beginning with {@code CodeBuilder[function}
     */
    @NotNull
    @Override
    public String toString() {
        final String function = "function " + DebugNames.render(this.encoder.functionName());
        if (this.description == null) {
            return "CodeBuilder[" + function + ']';
        }
        final String prefix = "the ";
        final String nested = this.description.startsWith(prefix)
                ? this.description.substring(prefix.length())
                : this.description;
        return "CodeBuilder[" + function + ", " + nested + ']';
    }

    /**
     * Rejects a closed nested view before checking the shared engine's lifecycle and owner thread.
     *
     * @throws IllegalStateException if this nested view or the shared encoder is closed or poisoned
     * @throws WasmBuildException if another thread calls the shared encoder
     */
    private void requireOpen() {
        if (this.closed) {
            throw new IllegalStateException(
                    "the code builder of " + this.description + " in function "
                            + DebugNames.render(this.encoder.functionName()) + " is closed");
        }
        this.encoder.requireUsable();
    }
}
