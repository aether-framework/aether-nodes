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

import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.wasm.handle.DataHandle;
import de.splatgames.aether.nodes.wasm.handle.ElemHandle;
import de.splatgames.aether.nodes.wasm.handle.FuncHandle;
import de.splatgames.aether.nodes.wasm.handle.GlobalHandle;
import de.splatgames.aether.nodes.wasm.handle.MemoryHandle;
import de.splatgames.aether.nodes.wasm.handle.TableHandle;
import de.splatgames.aether.nodes.wasm.handle.TagHandle;
import de.splatgames.aether.nodes.wasm.handle.TypeHandle;
import de.splatgames.aether.nodes.wasm.WasmBuildException;
import de.splatgames.aether.nodes.wasm.type.HeapType;
import de.splatgames.aether.nodes.wasm.type.RefType;
import de.splatgames.aether.nodes.wasm.type.ValType;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;
import java.util.function.Consumer;

/**
 * Builds and checks one WebAssembly function body.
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
 * <!-- @formatter:off -->
 * {@snippet lang=java id=wasmBeginIf :
 * final WasmModuleBuilder module = WasmModuleBuilder.create();
 * final FuncType binary = FuncType.of(List.of(NumType.I32, NumType.I32), List.of(NumType.I32));
 * final FuncHandle max = module.function("max", binary, code -> {
 *     code.localGet(code.param(0)).localGet(code.param(1)).numeric(NumericOp.I32_GT_S);
 *     code.beginIf(BlockType.of(NumType.I32));
 *     code.localGet(code.param(0));
 *     code.elseBranch();
 *     code.localGet(code.param(1));
 *     code.end();
 * });
 * module.exportFunction("max", max);
 * return HexFormat.ofDelimiter(" ").formatHex(module.build().bytes());
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Stack checking</h2>
 * Every instruction validates its operands immediately with the WebAssembly validation algorithm before appending any
 * byte. A failing member throws {@link WasmBuildException} without changing the body, allowing callers to inspect
 * {@link #stack()} and continue. Parameters and locals are represented by body-owned {@link Local} identities. Marks
 * associate source spans with the offset of the next instruction.
 *
 * <h2>Structured instructions</h2>
 * Callback forms run their callback exactly once and close their frame when it returns. A nested
 * {@link BlockCodeBuilder} has a fixed label and is closed after its callback. Begin forms return a label and remain
 * open until {@link #end()}; {@link #elseBranch()} applies only to begin-form conditionals. An exception or invalid
 * end from a callback poisons the body because its already emitted bytes cannot be rolled back consistently.
 *
 * <h2>Tail calls and references</h2>
 * A tail call consumes its callee operands and makes the current frame unreachable. Its callee must have the same
 * result count as the calling function, and every callee result must be a subtype of the corresponding caller result.
 * Typed reference calls consume a nullable reference to the selected function type. Reference branches preserve the
 * WebAssembly nullability refinement on their fall-through path.
 *
 * <h2>Garbage collection</h2>
 * Experimental GC members construct and access structures and arrays, test or cast references, branch with cast
 * refinement, convert the internal and external reference hierarchies, and pack or unpack {@code i31} references. Type,
 * data and element handles are resolved by the enclosing module, and every operation is stack-checked before bytes are
 * appended.
 *
 * <!-- @formatter:off -->
 * {@snippet lang=java id=wasmGcInstructions :
 * final WasmModuleBuilder module = WasmModuleBuilder.create();
 * final TypeHandle counter = module.recGroup(group -> {
 *     final TypeHandle type = group.reserve("counter");
 *     group.define(type, true, List.of(), new StructType(List.of(new FieldType(
 *             new StorageType.Value(NumType.I32), Mutability.VAR))));
 * }).getFirst();
 * final RefType counterReference = new RefType(false, new HeapType.Indexed(counter));
 * final FuncHandle increment = module.function("increment",
 *         FuncType.of(List.of(), List.of(NumType.I32)), code -> {
 *             final Local local = code.newLocal(counterReference, "counter");
 *             code.i32Const(41).structNew(counter).localSet(local);
 *             code.localGet(local);
 *             code.localGet(local).structGet(counter, 0).i32Const(1).i32Add();
 *             code.structSet(counter, 0);
 *             code.localGet(local).structGet(counter, 0);
 *         });
 * module.exportFunction("increment", increment);
 * return HexFormat.ofDelimiter(" ").formatHex(module.build().bytes());
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Exceptions</h2>
 * A {@code Catch.Tag} carries its tag parameters, {@code Catch.TagRef} appends a non-null exception reference,
 * {@code Catch.All} carries no values and {@code Catch.AllRef} carries a non-null exception reference. Catch targets
 * are resolved outside the new {@code try_table} frame. {@link #throwTag(TagHandle)} and {@link #throwRef()} make the
 * current frame unreachable. The builder never produces the legacy exception opcodes.
 *
 * <h2>Branch hints</h2>
 * {@link #branchHint(boolean)} applies to the directly following {@link #brIf(Label)}, {@link #beginIf(BlockType)} or
 * {@link #ifThenElse(BlockType, Consumer, Consumer)} instruction; members that write no instruction may intervene.
 * Placement is checked for every feature profile. The {@code metadata.code.branch_hint} section is written only when
 * branch hinting is enabled and at least one body records a hint.
 *
 * <h2>Handles and features</h2>
 * Every symbolic handle must belong to the module encoding the body and must resolve after indices freeze. Each member
 * checks its proposal feature before resolving handles or checking operands. The selected standard profile therefore
 * determines which otherwise well-typed instructions can be emitted.
 *
 * <h2>Lifecycle</h2>
 * A builder is open only while the body callback that received it is running. Every method throws
 * {@link IllegalStateException} after that callback returns or throws. A builder is confined to the callback thread;
 * access from another thread throws {@link WasmBuildException}.
 *
 * <h2>Offsets</h2>
 * {@link #bodyOffset()} counts instruction bytes from the first instruction and excludes the locals vector, whose size
 * remains unknown while locals may still be declared. Marks and branch hints in the finished binary are rebased to
 * the start of the locals vector.
 *
 * <h2>Performance</h2>
 * Each member performs work proportional only to its explicit operands and immediates. In particular,
 * {@link #brTable(List, Label)} is proportional to the number of targets times the carried arity. The caller drives
 * instruction emission, so the interface has no cancellation overload.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see BlockCodeBuilder
 */
@ApiStatus.NonExtendable
public interface CodeBuilder {

    /**
     * Returns the body-owned local for a function parameter.
     *
     * <p>Repeated calls for the same index return the same instance. Parameter locals have the declared parameter type
     * and a {@code null} debug name.
     *
     * @param index the zero-based parameter index
     * @return the parameter local
     * @throws WasmBuildException if {@code index} does not name a parameter or the builder is called from another
     *         thread
     * @throws IllegalStateException if the body callback has ended
     */
    @NotNull
    Local param(@Range(from = 0, to = Integer.MAX_VALUE) final int index);

    /**
     * Declares and returns the next function local.
     *
     * <p>The local index follows every parameter and earlier declared local. Equal adjacent local types are grouped
     * into one binary locals run when the body is finished. Empty, duplicate and {@code null} debug names are accepted.
     *
     * @param type the declared local type
     * @param debugName the optional arbitrary debug name
     * @return the new body-owned local
     * @throws NullPointerException if {@code type} is {@code null}
     * @throws IllegalArgumentException if {@code type} is the stack-only bottom type
     * @throws WasmBuildException if the type is unavailable, a required feature is disabled, the local limit is
     *         exceeded or the builder is called from another thread
     * @throws IllegalStateException if the body callback has ended
     */
    @NotNull
    Local newLocal(@NotNull final ValType type, @Nullable final String debugName);

    /**
     * Emits {@code block} ({@code 0x02 blocktype ... 0x0B}) and runs its callback exactly once.
     *
     * <p>The block consumes its type's parameters and produces its results. The callback receives a builder whose
     * {@link BlockCodeBuilder#breakLabel()} leaves the block. Deep generated nesting should use
     * {@link #beginBlock(BlockType)} and {@link #end()} instead of recursive callbacks.
     *
     * @param type block signature
     * @param body callback that emits the nested body
     * @return this builder after the implicit end
     * @throws NullPointerException if {@code type} or {@code body} is {@code null}
     * @throws WasmBuildException if the type, operands, callback end state or body-size bound is invalid or another
     *         thread calls or a pending branch hint is followed by an instruction other than {@code br_if} or {@code
     *         if}
     * @throws IllegalStateException if the builder is closed, poisoned or the callback uses a closed nested builder
     */
    @NotNull
    @Contract("_, _ -> this")
    CodeBuilder block(@NotNull final BlockType type, @NotNull final Consumer<BlockCodeBuilder> body);

    /**
     * Emits {@code loop} ({@code 0x03 blocktype ... 0x0B}) and runs its callback exactly once.
     *
     * <p>The loop label carries the block type's parameters and branches back to the loop header.
     *
     * @param type loop signature
     * @param body callback that emits the nested body
     * @return this builder after the implicit end
     * @throws NullPointerException if {@code type} or {@code body} is {@code null}
     * @throws WasmBuildException if the type, operands, callback end state or body-size bound is invalid or another
     *         thread calls or a pending branch hint is followed by an instruction other than {@code br_if} or {@code
     *         if}
     * @throws IllegalStateException if the builder is closed, poisoned or the callback uses a closed nested builder
     */
    @NotNull
    @Contract("_, _ -> this")
    CodeBuilder loop(@NotNull final BlockType type, @NotNull final Consumer<BlockCodeBuilder> body);

    /**
     * Emits {@code if} ({@code 0x04 blocktype ... [0x05 ...] 0x0B}) and runs each supplied callback exactly once.
     *
     * <p>The instruction consumes {@code i32} after the block type's parameters. A {@code null} else callback emits a
     * one-armed conditional, which is valid only when the parameter and result types match pointwise. A pending branch
     * hint is consumed and recorded at this instruction's opcode before the then callback begins.
     *
     * @param type conditional signature
     * @param thenBody callback that emits the then branch
     * @param elseBody optional callback that emits the else branch
     * @return this builder after the implicit end
     * @throws NullPointerException if {@code type} or {@code thenBody} is {@code null}
     * @throws WasmBuildException if the type, operands, branch results, callback end state or body-size bound is
     *         invalid, or another thread calls or a pending branch hint is followed by an instruction other than {@code
     *         br_if} or {@code if}
     * @throws IllegalStateException if the builder is closed, poisoned or a callback uses a closed nested builder
     */
    @NotNull
    @Contract("_, _, _ -> this")
    CodeBuilder ifThenElse(@NotNull final BlockType type,
            @NotNull final Consumer<BlockCodeBuilder> thenBody,
            @Nullable final Consumer<BlockCodeBuilder> elseBody);

    /**
     * Emits {@code try_table} ({@code 0x1F blocktype vec(catch) ... 0x0B}) and runs its callback exactly once.
     *
     * <p>Catch targets are resolved before the new frame opens, so they name labels in the enclosing context. The
     * instruction requires {@link de.splatgames.aether.nodes.wasm.feature.WasmFeature#EXCEPTIONS}.
     *
     * <!-- @formatter:off -->
     * {@snippet lang=java id=wasmTryTable :
     * final WasmModuleBuilder module = WasmModuleBuilder.create();
     * final TagHandle failure = module.tag("failure", FuncType.of(List.of(NumType.I32), List.of()));
     * final FuncHandle check = module.function("check",
     *         FuncType.of(List.of(NumType.I32), List.of(NumType.I32)), code -> code
     *                 .block(BlockType.of(NumType.I32), caught -> caught
     *                         .tryTable(BlockType.empty(), List.of(new Catch.Tag(failure, caught.breakLabel())),
     *                                 body -> body.localGet(body.param(0)).throwTag(failure))
     *                         .i32Const(0)));
     * module.exportFunction("check", check);
     * return HexFormat.ofDelimiter(" ").formatHex(module.build().bytes());
     * }
     * <!-- @formatter:on -->
     *
     * @param type exception-region signature
     * @param catches ordered handler clauses, copied before validation
     * @param body callback that emits the protected body
     * @return this builder after the implicit end
     * @throws NullPointerException if an argument or catch element is {@code null}
     * @throws WasmBuildException if the feature, block type, tag, label, payload, operands, pending hint, callback end
     *         state or body-size bound is invalid, or another thread calls
     * @throws IllegalStateException if the builder is closed, poisoned or the callback uses a closed nested builder
     */
    @NotNull
    @Contract("_, _, _ -> this")
    CodeBuilder tryTable(@NotNull final BlockType type,
            @NotNull final List<Catch> catches,
            @NotNull final Consumer<BlockCodeBuilder> body);

    /**
     * Emits {@code block} and leaves the begin-form frame open for {@link #end()}.
     *
     * @param type block signature
     * @return the body-owned block label
     * @throws NullPointerException if {@code type} is {@code null}
     * @throws WasmBuildException if the type, operands or body-size bound is invalid or another thread calls or a
     *         pending branch hint is followed by an instruction other than {@code br_if} or {@code if}
     * @throws IllegalStateException if the builder is closed or poisoned
     */
    @NotNull
    Label beginBlock(@NotNull final BlockType type);

    /**
     * Emits {@code loop} and leaves the begin-form frame open for {@link #end()}.
     *
     * @param type loop signature
     * @return the body-owned loop label
     * @throws NullPointerException if {@code type} is {@code null}
     * @throws WasmBuildException if the type, operands or body-size bound is invalid or another thread calls or a
     *         pending branch hint is followed by an instruction other than {@code br_if} or {@code if}
     * @throws IllegalStateException if the builder is closed or poisoned
     */
    @NotNull
    Label beginLoop(@NotNull final BlockType type);

    /**
     * Emits {@code if}, consumes its condition and leaves the begin-form frame open for {@link #elseBranch()} or
     * {@link #end()}. A pending branch hint is consumed and recorded at the {@code if} opcode.
     *
     * @param type conditional signature
     * @return the body-owned conditional label
     * @throws NullPointerException if {@code type} is {@code null}
     * @throws WasmBuildException if the type, operands or body-size bound is invalid or another thread calls
     * @throws IllegalStateException if the builder is closed or poisoned
     */
    @NotNull
    Label beginIf(@NotNull final BlockType type);

    /**
     * Emits {@code try_table} ({@code 0x1F blocktype vec(catch)}) and leaves the begin-form frame open for
     * {@link #end()}.
     *
     * <p>Catch targets are resolved against the enclosing context before the returned label exists. The instruction
     * requires {@link de.splatgames.aether.nodes.wasm.feature.WasmFeature#EXCEPTIONS}.
     *
     * @param type exception-region signature
     * @param catches ordered handler clauses, copied before validation
     * @return the body-owned {@code try_table} label
     * @throws NullPointerException if {@code type}, {@code catches} or a catch element is {@code null}
     * @throws WasmBuildException if the feature, block type, tag, label, payload, operands, pending hint or body-size
     *         bound is invalid, or another thread calls
     * @throws IllegalStateException if the builder is closed or poisoned
     */
    @NotNull
    Label beginTryTable(@NotNull final BlockType type, @NotNull final List<Catch> catches);

    /**
     * Emits {@code else} ({@code 0x05}) for the innermost begin-form conditional.
     *
     * @return this builder
     * @throws WasmBuildException if the innermost frame is not an unfinished begin-form conditional, the then stack is
     *         invalid, the body-size bound is exceeded or another thread calls or a pending branch hint is followed by
     *         an instruction other than {@code br_if} or {@code if}
     * @throws IllegalStateException if the builder is closed or poisoned
     */
    @NotNull
    @Contract("-> this")
    CodeBuilder elseBranch();

    /**
     * Emits {@code br} ({@code 0x0C depth}) and makes the current frame unreachable.
     *
     * @param target an open label from this function body
     * @return this builder
     * @throws NullPointerException if {@code target} is {@code null}
     * @throws WasmBuildException if the target is not open, carried operands are invalid, the body-size bound is
     *         exceeded or another thread calls or a pending branch hint is followed by an instruction other than {@code
     *         br_if} or {@code if}
     * @throws IllegalStateException if the builder is closed or poisoned
     */
    @NotNull
    @Contract("_ -> this")
    CodeBuilder br(@NotNull final Label target);

    /**
     * Records a likelihood hint for the next {@link #brIf(Label)}, {@link #beginIf(BlockType)} or
     * {@link #ifThenElse(BlockType, Consumer, Consumer)} instruction.
     *
     * <p>The hinted instruction must follow directly. Only {@link #mark(Span)}, {@link #newLocal(ValType, String)},
     * {@link #param(int)}, {@link BlockCodeBuilder#breakLabel()}, {@link #stack()}, {@link #isUnreachable()} and
     * {@link #bodyOffset()} may be called in between. A {@code true} value means that the condition is expected to be
     * non-zero; {@code false} means zero. A callback-form frame or the function body that reaches its implicit end with
     * a pending hint fails. Recording a hint emits no instruction byte and does not affect validity.
     * Its metadata offset is relative to the start of the function's locals vector. Hint placement is checked
     * regardless of the module feature profile. The metadata section is written only when
     * {@link de.splatgames.aether.nodes.wasm.feature.WasmFeature#BRANCH_HINTING} is enabled.
     *
     * <!-- @formatter:off -->
     * {@snippet lang=java id=wasmBranchHint :
     * final WasmModuleBuilder module = WasmModuleBuilder.create();
     * final FuncHandle classify = module.function("classify",
     *         FuncType.of(List.of(NumType.I32), List.of(NumType.I32)), code -> {
     *             code.block(BlockType.empty(), rare -> rare
     *                     .localGet(rare.param(0)).branchHint(false).brIf(rare.breakLabel())
     *                     .i32Const(1).returnValue());
     *             code.i32Const(2);
     *         });
     * module.exportFunction("classify", classify);
     * return HexFormat.ofDelimiter(" ").formatHex(module.build().bytes());
     * }
     * <!-- @formatter:on -->
     *
     * @param likely whether the condition is expected to be non-zero
     * @return this builder
     * @throws WasmBuildException if a previous hint is still pending or another thread calls
     * @throws IllegalStateException if the builder is closed or poisoned
     */
    @NotNull
    @Contract("_ -> this")
    CodeBuilder branchHint(final boolean likely);

    /**
     * Emits {@code br_if} ({@code 0x0D depth}) with stack effect {@code [label-types i32] -> [label-types]}.
     *
     * <p>A pending branch hint is consumed and recorded at this instruction's opcode.
     *
     * @param target an open label from this function body
     * @return this builder
     * @throws NullPointerException if {@code target} is {@code null}
     * @throws WasmBuildException if the target is not open, operands are invalid, the body-size bound is exceeded or
     *         another thread calls
     * @throws IllegalStateException if the builder is closed or poisoned
     */
    @NotNull
    @Contract("_ -> this")
    CodeBuilder brIf(@NotNull final Label target);

    /**
     * Emits {@code br_on_null} ({@code 0xD5 depth}) and narrows the fall-through reference to non-null.
     *
     * <p>Its stack effect is {@code [label-types (ref null ht)] -> [label-types (ref ht)]} on fall-through. The
     * target's label values remain below the reference. The instruction requires
     * {@link de.splatgames.aether.nodes.wasm.feature.WasmFeature#FUNCTION_REFERENCES}.
     *
     * @param target open label from this function body
     * @return this builder
     * @throws NullPointerException if {@code target} is {@code null}
     * @throws WasmBuildException if the feature, target, operands, pending hint or body-size bound is invalid, or
     *         another thread calls
     * @throws IllegalStateException if the builder is closed or poisoned
     */
    @NotNull
    @Contract("_ -> this")
    CodeBuilder brOnNull(@NotNull final Label target);

    /**
     * Emits {@code br_on_non_null} ({@code 0xD6 depth}) and removes the nullable fall-through reference.
     *
     * <p>If the target label type is {@code [prefix (ref null? ht)]}, the fall-through stack effect is
     * {@code [prefix (ref null ht)] -> [prefix]}. The instruction requires
     * {@link de.splatgames.aether.nodes.wasm.feature.WasmFeature#FUNCTION_REFERENCES}.
     *
     * @param target open label from this function body
     * @return this builder
     * @throws NullPointerException if {@code target} is {@code null}
     * @throws WasmBuildException if the feature, target, operands, pending hint or body-size bound is invalid, or
     *         another thread calls
     * @throws IllegalStateException if the builder is closed or poisoned
     */
    @NotNull
    @Contract("_ -> this")
    CodeBuilder brOnNonNull(@NotNull final Label target);

    /**
     * Emits {@code br_table} ({@code 0x0E count depths... default}) and makes the current frame unreachable.
     *
     * <p>The target list is copied before validation. An empty list emits a table with only its default target.
     *
     * @param targets non-default open labels in encounter order
     * @param defaultTarget default open label
     * @return this builder
     * @throws NullPointerException if a list, label or list element is {@code null}
     * @throws WasmBuildException if a target is not open, target arities or operands differ, the body-size bound is
     *         exceeded or another thread calls or a pending branch hint is followed by an instruction other than {@code
     *         br_if} or {@code if}
     * @throws IllegalStateException if the builder is closed or poisoned
     */
    @NotNull
    @Contract("_, _ -> this")
    CodeBuilder brTable(@NotNull final List<Label> targets, @NotNull final Label defaultTarget);

    /**
     * Emits {@code return} ({@code 0x0F}) after consuming the function's result types.
     *
     * @return this builder
     * @throws WasmBuildException if returned operands are invalid, the body-size bound is exceeded or another thread
     *         calls or a pending branch hint is followed by an instruction other than {@code br_if} or {@code if}
     * @throws IllegalStateException if the builder is closed or poisoned
     */
    @NotNull
    @Contract("-> this")
    CodeBuilder returnValue();

    /**
     * Emits {@code call} ({@code 0x10 funcidx}) with the target function's declared stack signature.
     *
     * @param function function to invoke
     * @return this builder
     * @throws NullPointerException if {@code function} is {@code null}
     * @throws WasmBuildException if the handle is not owned by this module, operands are invalid, the body-size bound
     *         is exceeded or another thread calls or a pending branch hint is followed by an instruction other than
     *         {@code br_if} or {@code if}
     * @throws IllegalStateException if the builder is closed or poisoned
     */
    @NotNull
    @Contract("_ -> this")
    CodeBuilder call(@NotNull final FuncHandle function);

    /**
     * Emits {@code call_indirect} ({@code 0x11 typeidx tableidx}) through a function-reference table.
     *
     * <p>The instruction consumes the function type's parameters followed by an address whose width is selected by the
     * table and produces the function type's results. The type index precedes the table index in the binary encoding.
     *
     * @param table function-reference table used for lookup
     * @param type function type expected at the selected table entry
     * @return this builder
     * @throws NullPointerException if {@code table} or {@code type} is {@code null}
     * @throws WasmBuildException if a handle is not owned by this module, {@code type} is not a function type, the
     *         table cannot hold function references, operands are invalid, the body-size bound is exceeded or another
     *         calls or a pending branch hint is followed by an instruction other than {@code br_if} or {@code if}
     * @throws IllegalStateException if the builder is closed or poisoned
     */
    @NotNull
    @Contract("_, _ -> this")
    CodeBuilder callIndirect(@NotNull final TableHandle table, @NotNull final TypeHandle type);

    /**
     * Emits {@code return_call} ({@code 0x12 funcidx}) and tail-calls a function.
     *
     * <p>The callee result count must equal the calling function's result count. Each callee result must be a subtype
     * of the corresponding caller result. The current path becomes unreachable. The instruction requires
     * {@link de.splatgames.aether.nodes.wasm.feature.WasmFeature#TAIL_CALL}.
     *
     * <!-- @formatter:off -->
     * {@snippet lang=java id=wasmTailCall :
     * final WasmModuleBuilder module = WasmModuleBuilder.create();
     * final FuncType type = FuncType.of(List.of(NumType.I64, NumType.I64), List.of(NumType.I64));
     * final DeferredFunction sum = module.deferredFunction("sum", type);
     * module.exportFunction("sum", sum.handle());
     * sum.encode(code -> code.localGet(code.param(0)).numeric(NumericOp.I64_EQZ)
     *         .ifThenElse(BlockType.of(NumType.I64),
     *                 done -> done.localGet(done.param(1)),
     *                 next -> next.localGet(next.param(0)).i64Const(1).i64Sub()
     *                         .localGet(next.param(1)).localGet(next.param(0)).i64Add()
     *                         .returnCall(sum.handle())));
     * return HexFormat.ofDelimiter(" ").formatHex(module.build().bytes());
     * }
     * <!-- @formatter:on -->
     *
     * @param function function to tail-call
     * @return this builder
     * @throws NullPointerException if {@code function} is {@code null}
     * @throws WasmBuildException if the feature, handle, operands, result compatibility, pending hint or body-size
     *         bound is invalid, or another thread calls
     * @throws IllegalStateException if the builder is closed or poisoned
     */
    @NotNull
    @Contract("_ -> this")
    CodeBuilder returnCall(@NotNull final FuncHandle function);

    /**
     * Emits {@code return_call_indirect} ({@code 0x13 typeidx tableidx}) through a function-reference table.
     *
     * <p>The table's address type selects the trailing index operand. Callee results must match the calling function's
     * results as for {@link #returnCall(FuncHandle)}. The instruction requires
     * {@link de.splatgames.aether.nodes.wasm.feature.WasmFeature#TAIL_CALL}.
     *
     * @param table function-reference table used for lookup
     * @param type function type expected at the selected table entry
     * @return this builder
     * @throws NullPointerException if {@code table} or {@code type} is {@code null}
     * @throws WasmBuildException if the feature, a handle, type, table, operands, results, pending hint or body-size
     *         bound is invalid, or another thread calls
     * @throws IllegalStateException if the builder is closed or poisoned
     */
    @NotNull
    @Contract("_, _ -> this")
    CodeBuilder returnCallIndirect(@NotNull final TableHandle table, @NotNull final TypeHandle type);

    /**
     * Emits {@code call_ref} ({@code 0x14 typeidx}) through a typed nullable function reference.
     *
     * <p>The instruction consumes the function parameters followed by {@code (ref null type)} and produces the function
     * results. It requires {@link de.splatgames.aether.nodes.wasm.feature.WasmFeature#FUNCTION_REFERENCES}.
     *
     * @param type function type of the reference
     * @return this builder
     * @throws NullPointerException if {@code type} is {@code null}
     * @throws WasmBuildException if the feature, handle, type, operands, pending hint or body-size bound is invalid,
     *         or another thread calls
     * @throws IllegalStateException if the builder is closed or poisoned
     */
    @NotNull
    @Contract("_ -> this")
    CodeBuilder callRef(@NotNull final TypeHandle type);

    /**
     * Emits {@code return_call_ref} ({@code 0x15 typeidx}) through a typed nullable function reference.
     *
     * <p>Callee results must match the calling function's results as for {@link #returnCall(FuncHandle)}. The
     * instruction requires both {@link de.splatgames.aether.nodes.wasm.feature.WasmFeature#TAIL_CALL} and
     * {@link de.splatgames.aether.nodes.wasm.feature.WasmFeature#FUNCTION_REFERENCES}.
     *
     * @param type function type of the reference
     * @return this builder
     * @throws NullPointerException if {@code type} is {@code null}
     * @throws WasmBuildException if a feature, handle, type, operands, results, pending hint or body-size bound is
     *         invalid, or another thread calls
     * @throws IllegalStateException if the builder is closed or poisoned
     */
    @NotNull
    @Contract("_ -> this")
    CodeBuilder returnCallRef(@NotNull final TypeHandle type);

    /**
     * Emits {@code unreachable} ({@code 0x00}) and makes the remainder of the current frame polymorphic.
     *
     * @return this builder
     * @throws WasmBuildException if the instruction limit is exceeded or the builder is called from another thread or a
     *         pending branch hint is followed by an instruction other than {@code br_if} or {@code if}
     * @throws IllegalStateException if the body callback has ended or a structured callback has failed
     */
    @NotNull
    @Contract("-> this")
    CodeBuilder unreachable();

    /**
     * Emits {@code nop} ({@code 0x01}) without changing the operand stack.
     *
     * @return this builder
     * @throws WasmBuildException if the instruction limit is exceeded or the builder is called from another thread or a
     *         pending branch hint is followed by an instruction other than {@code br_if} or {@code if}
     * @throws IllegalStateException if the body callback has ended or a structured callback has failed
     */
    @NotNull
    @Contract("-> this")
    CodeBuilder nop();

    /**
     * Emits {@code drop} ({@code 0x1A}) with stack effect {@code [t] -> []}.
     *
     * @return this builder
     * @throws WasmBuildException if no operand is available, the instruction limit is exceeded or the builder is called
     *         from another thread or a pending branch hint is followed by an instruction other than {@code br_if} or
     *         {@code if}
     * @throws IllegalStateException if the body callback has ended or a structured callback has failed
     */
    @NotNull
    @Contract("-> this")
    CodeBuilder drop();

    /**
     * Emits untyped {@code select} ({@code 0x1B}) with stack effect {@code [t t i32] -> [t]}.
     *
     * <p>The two selected values must have the same numeric or vector type.
     *
     * @return this builder
     * @throws WasmBuildException if operands do not match, the instruction limit is exceeded or the builder is called
     *         from another thread or a pending branch hint is followed by an instruction other than {@code br_if} or
     *         {@code if}
     * @throws IllegalStateException if the body callback has ended or a structured callback has failed
     */
    @NotNull
    @Contract("-> this")
    CodeBuilder select();

    /**
     * Emits typed {@code select} ({@code 0x1C 0x01 type}) with stack effect {@code [type type i32] -> [type]}.
     *
     * <p>The operation requires {@link de.splatgames.aether.nodes.wasm.feature.WasmFeature#REFERENCE_TYPES}; the
     * selected type may impose an additional feature requirement.
     *
     * @param type the selected value type
     * @return this builder
     * @throws NullPointerException if {@code type} is {@code null}
     * @throws IllegalArgumentException if {@code type} is the stack-only bottom marker
     * @throws WasmBuildException if a feature, type or operand is invalid, the instruction limit is exceeded or the
     *         builder is called from another thread or a pending branch hint is followed by an instruction other than
     *         {@code br_if} or {@code if}
     * @throws IllegalStateException if the body callback has ended or a structured callback has failed
     */
    @NotNull
    @Contract("_ -> this")
    CodeBuilder select(@NotNull final ValType type);

    /**
     * Emits {@code local.get} ({@code 0x20 localidx}) and pushes the local's declared type.
     *
     * <p>A non-defaultable local must have been initialized on every path reaching the instruction.
     *
     * @param local body-owned local to read
     * @return this builder
     * @throws NullPointerException if {@code local} is {@code null}
     * @throws WasmBuildException if the local belongs to another body, is not initialized, the body-size bound is
     *         exceeded or another thread calls or a pending branch hint is followed by an instruction other than {@code
     *         br_if} or {@code if}
     * @throws IllegalStateException if the builder is closed or poisoned
     */
    @NotNull
    @Contract("_ -> this")
    CodeBuilder localGet(@NotNull final Local local);

    /**
     * Emits {@code local.set} ({@code 0x21 localidx}) and consumes the local's declared type.
     *
     * @param local body-owned local to assign
     * @return this builder
     * @throws NullPointerException if {@code local} is {@code null}
     * @throws WasmBuildException if the local belongs to another body, the operand is invalid, the body-size bound is
     *         exceeded or another thread calls or a pending branch hint is followed by an instruction other than {@code
     *         br_if} or {@code if}
     * @throws IllegalStateException if the builder is closed or poisoned
     */
    @NotNull
    @Contract("_ -> this")
    CodeBuilder localSet(@NotNull final Local local);

    /**
     * Emits {@code local.tee} ({@code 0x22 localidx}), assigns the top operand and leaves its value on the stack.
     *
     * @param local body-owned local to assign
     * @return this builder
     * @throws NullPointerException if {@code local} is {@code null}
     * @throws WasmBuildException if the local belongs to another body, the operand is invalid, the body-size bound is
     *         exceeded or another thread calls or a pending branch hint is followed by an instruction other than {@code
     *         br_if} or {@code if}
     * @throws IllegalStateException if the builder is closed or poisoned
     */
    @NotNull
    @Contract("_ -> this")
    CodeBuilder localTee(@NotNull final Local local);

    /**
     * Emits {@code global.get} ({@code 0x23 globalidx}) and pushes the global's declared value type.
     *
     * @param global module-owned global to read
     * @return this builder
     * @throws NullPointerException if {@code global} is {@code null}
     * @throws WasmBuildException if the handle is not owned by this module, the body-size bound is exceeded or another
     *         thread calls or a pending branch hint is followed by an instruction other than {@code br_if} or {@code
     *         if}
     * @throws IllegalStateException if the builder is closed or poisoned
     */
    @NotNull
    @Contract("_ -> this")
    CodeBuilder globalGet(@NotNull final GlobalHandle global);

    /**
     * Emits {@code global.set} ({@code 0x24 globalidx}) and consumes the global's declared value type.
     *
     * @param global mutable module-owned global to assign
     * @return this builder
     * @throws NullPointerException if {@code global} is {@code null}
     * @throws WasmBuildException if the handle is not owned by this module, the global is immutable, the operand is
     *         invalid, the body-size bound is exceeded or another thread calls or a pending branch hint is followed by
     *         an instruction other than {@code br_if} or {@code if}
     * @throws IllegalStateException if the builder is closed or poisoned
     */
    @NotNull
    @Contract("_ -> this")
    CodeBuilder globalSet(@NotNull final GlobalHandle global);

    /**
     * Emits {@code table.get} ({@code 0x25 tableidx}) with stack effect {@code [at] -> [rt]}.
     *
     * <p>The operation requires {@link de.splatgames.aether.nodes.wasm.feature.WasmFeature#REFERENCE_TYPES}. The table
     * selects the address type {@code at} and element reference type {@code rt}.
     *
     * @param table table to read
     * @return this builder
     * @throws NullPointerException if {@code table} is {@code null}
     * @throws WasmBuildException if the feature, handle or operands are invalid, the body-size bound is exceeded or
     *         another thread calls or a pending branch hint is followed by an instruction other than {@code br_if} or
     *         {@code if}
     * @throws IllegalStateException if the builder is closed or poisoned
     */
    @NotNull
    @Contract("_ -> this")
    CodeBuilder tableGet(@NotNull final TableHandle table);

    /**
     * Emits {@code table.set} ({@code 0x26 tableidx}) with stack effect {@code [at rt] -> []}.
     *
     * <p>The operation requires {@link de.splatgames.aether.nodes.wasm.feature.WasmFeature#REFERENCE_TYPES}.
     *
     * @param table table to update
     * @return this builder
     * @throws NullPointerException if {@code table} is {@code null}
     * @throws WasmBuildException if the feature, handle or operands are invalid, the body-size bound is exceeded or
     *         another thread calls or a pending branch hint is followed by an instruction other than {@code br_if} or
     *         {@code if}
     * @throws IllegalStateException if the builder is closed or poisoned
     */
    @NotNull
    @Contract("_ -> this")
    CodeBuilder tableSet(@NotNull final TableHandle table);

    /**
     * Emits {@code table.size} ({@code 0xFC 16 tableidx}) with stack effect {@code [] -> [at]}.
     *
     * <p>The operation requires {@link de.splatgames.aether.nodes.wasm.feature.WasmFeature#REFERENCE_TYPES}.
     *
     * @param table table whose current size is read
     * @return this builder
     * @throws NullPointerException if {@code table} is {@code null}
     * @throws WasmBuildException if the feature or handle is invalid, the body-size bound is exceeded or another thread
     *         calls or a pending branch hint is followed by an instruction other than {@code br_if} or {@code if}
     * @throws IllegalStateException if the builder is closed or poisoned
     */
    @NotNull
    @Contract("_ -> this")
    CodeBuilder tableSize(@NotNull final TableHandle table);

    /**
     * Emits {@code table.grow} ({@code 0xFC 15 tableidx}) with stack effect {@code [rt at] -> [at]}.
     *
     * <p>The operation requires {@link de.splatgames.aether.nodes.wasm.feature.WasmFeature#REFERENCE_TYPES}.
     *
     * @param table table to grow
     * @return this builder
     * @throws NullPointerException if {@code table} is {@code null}
     * @throws WasmBuildException if the feature, handle or operands are invalid, the body-size bound is exceeded or
     *         another thread calls or a pending branch hint is followed by an instruction other than {@code br_if} or
     *         {@code if}
     * @throws IllegalStateException if the builder is closed or poisoned
     */
    @NotNull
    @Contract("_ -> this")
    CodeBuilder tableGrow(@NotNull final TableHandle table);

    /**
     * Emits {@code table.fill} ({@code 0xFC 17 tableidx}) with stack effect {@code [at rt at] -> []}.
     *
     * <p>The operation requires {@link de.splatgames.aether.nodes.wasm.feature.WasmFeature#REFERENCE_TYPES}.
     *
     * @param table table range to fill
     * @return this builder
     * @throws NullPointerException if {@code table} is {@code null}
     * @throws WasmBuildException if the feature, handle or operands are invalid, the body-size bound is exceeded or
     *         another thread calls or a pending branch hint is followed by an instruction other than {@code br_if} or
     *         {@code if}
     * @throws IllegalStateException if the builder is closed or poisoned
     */
    @NotNull
    @Contract("_ -> this")
    CodeBuilder tableFill(@NotNull final TableHandle table);

    /**
     * Emits {@code table.copy} ({@code 0xFC 14 dst src}) with stack effect
     * {@code [dst-at src-at min-at] -> []}.
     *
     * <p>The operation requires {@link de.splatgames.aether.nodes.wasm.feature.WasmFeature#BULK_MEMORY}. The source
     * element type must be assignable to the destination element type.
     *
     * @param destination table receiving copied entries
     * @param source table supplying entries
     * @return this builder
     * @throws NullPointerException if a table is {@code null}
     * @throws WasmBuildException if the feature, a handle, element compatibility or operands are invalid, the body-size
     *         bound is exceeded or another thread calls or a pending branch hint is followed by an instruction other
     *         than {@code br_if} or {@code if}
     * @throws IllegalStateException if the builder is closed or poisoned
     */
    @NotNull
    @Contract("_, _ -> this")
    CodeBuilder tableCopy(@NotNull final TableHandle destination, @NotNull final TableHandle source);

    /**
     * Emits {@code table.init} ({@code 0xFC 12 elemidx tableidx}) with stack effect {@code [at i32 i32] -> []}.
     *
     * <p>The operation requires {@link de.splatgames.aether.nodes.wasm.feature.WasmFeature#BULK_MEMORY}. The segment
     * element type must be assignable to the table element type.
     *
     * @param table destination table
     * @param segment passive element segment
     * @return this builder
     * @throws NullPointerException if an argument is {@code null}
     * @throws WasmBuildException if the feature, a handle, element compatibility or operands are invalid, the body-size
     *         bound is exceeded or another thread calls or a pending branch hint is followed by an instruction other
     *         than {@code br_if} or {@code if}
     * @throws IllegalStateException if the builder is closed or poisoned
     */
    @NotNull
    @Contract("_, _ -> this")
    CodeBuilder tableInit(@NotNull final TableHandle table, @NotNull final ElemHandle segment);

    /**
     * Emits {@code elem.drop} ({@code 0xFC 13 elemidx}) for a passive or declarative element segment.
     *
     * <p>The operation requires {@link de.splatgames.aether.nodes.wasm.feature.WasmFeature#BULK_MEMORY}.
     *
     * @param segment element segment to discard
     * @return this builder
     * @throws NullPointerException if {@code segment} is {@code null}
     * @throws WasmBuildException if the feature or handle is invalid, the body-size bound is exceeded or another thread
     *         calls or a pending branch hint is followed by an instruction other than {@code br_if} or {@code if}
     * @throws IllegalStateException if the builder is closed or poisoned
     */
    @NotNull
    @Contract("_ -> this")
    CodeBuilder elemDrop(@NotNull final ElemHandle segment);

    /**
     * Emits one scalar memory load or store followed by its memory argument.
     *
     * <p>A load has stack effect {@code [at] -> [value]}, while a store has
     * {@code [at value] -> []}. Memory zero uses the compact {@code align offset} form; another memory uses
     * {@code align|0x40 memoryidx offset}.
     *
     * @param operation scalar load or store descriptor
     * @param memory memory to access
     * @param memArg alignment and unsigned offset
     * @return this builder
     * @throws NullPointerException if an argument is {@code null}
     * @throws WasmBuildException if the handle, alignment, offset or operands are invalid, the body-size bound is
     *         exceeded or another thread calls or a pending branch hint is followed by an instruction other than {@code
     *         br_if} or {@code if}
     * @throws IllegalStateException if the builder is closed or poisoned
     */
    @NotNull
    @Contract("_, _, _ -> this")
    CodeBuilder memory(@NotNull final MemoryOp operation,
            @NotNull final MemoryHandle memory,
            @NotNull final MemArg memArg);

    /**
     * Emits {@code memory.size} ({@code 0x3F memidx}) with stack effect {@code [] -> [at]}.
     *
     * @param memory memory whose current page count is read
     * @return this builder
     * @throws NullPointerException if {@code memory} is {@code null}
     * @throws WasmBuildException if the handle is invalid, the body-size bound is exceeded or another thread calls or a
     *         pending branch hint is followed by an instruction other than {@code br_if} or {@code if}
     * @throws IllegalStateException if the builder is closed or poisoned
     */
    @NotNull
    @Contract("_ -> this")
    CodeBuilder memorySize(@NotNull final MemoryHandle memory);

    /**
     * Emits {@code memory.grow} ({@code 0x40 memidx}) with stack effect {@code [at] -> [at]}.
     *
     * @param memory memory to grow
     * @return this builder
     * @throws NullPointerException if {@code memory} is {@code null}
     * @throws WasmBuildException if the handle or operand is invalid, the body-size bound is exceeded or another thread
     *         calls or a pending branch hint is followed by an instruction other than {@code br_if} or {@code if}
     * @throws IllegalStateException if the builder is closed or poisoned
     */
    @NotNull
    @Contract("_ -> this")
    CodeBuilder memoryGrow(@NotNull final MemoryHandle memory);

    /**
     * Emits {@code memory.copy} ({@code 0xFC 10 dst src}) with stack effect
     * {@code [dst-at src-at min-at] -> []}.
     *
     * <p>Either {@link de.splatgames.aether.nodes.wasm.feature.WasmFeature#BULK_MEMORY} or
     * {@link de.splatgames.aether.nodes.wasm.feature.WasmFeature#BULK_MEMORY_OPT} enables the operation.
     *
     * @param destination memory receiving copied bytes
     * @param source memory supplying bytes
     * @return this builder
     * @throws NullPointerException if a memory is {@code null}
     * @throws WasmBuildException if neither feature is enabled, a handle or operand is invalid, the body-size bound is
     *         exceeded or another thread calls or a pending branch hint is followed by an instruction other than {@code
     *         br_if} or {@code if}
     * @throws IllegalStateException if the builder is closed or poisoned
     */
    @NotNull
    @Contract("_, _ -> this")
    CodeBuilder memoryCopy(@NotNull final MemoryHandle destination, @NotNull final MemoryHandle source);

    /**
     * Emits {@code memory.fill} ({@code 0xFC 11 memidx}) with stack effect {@code [at i32 at] -> []}.
     *
     * <p>Either {@link de.splatgames.aether.nodes.wasm.feature.WasmFeature#BULK_MEMORY} or
     * {@link de.splatgames.aether.nodes.wasm.feature.WasmFeature#BULK_MEMORY_OPT} enables the operation.
     *
     * @param memory memory range to fill
     * @return this builder
     * @throws NullPointerException if {@code memory} is {@code null}
     * @throws WasmBuildException if neither feature is enabled, the handle or operands are invalid, the body-size bound
     *         is exceeded or another thread calls or a pending branch hint is followed by an instruction other than
     *         {@code br_if} or {@code if}
     * @throws IllegalStateException if the builder is closed or poisoned
     */
    @NotNull
    @Contract("_ -> this")
    CodeBuilder memoryFill(@NotNull final MemoryHandle memory);

    /**
     * Emits {@code memory.init} ({@code 0xFC 8 dataidx memidx}) with stack effect {@code [at i32 i32] -> []}.
     *
     * <p>The operation requires {@link de.splatgames.aether.nodes.wasm.feature.WasmFeature#BULK_MEMORY} and
     * automatically causes the module to emit its data-count section.
     *
     * @param memory destination memory
     * @param segment passive data segment
     * @return this builder
     * @throws NullPointerException if an argument is {@code null}
     * @throws WasmBuildException if the feature, a handle or operands are invalid, the body-size bound is exceeded or
     *         another thread calls or a pending branch hint is followed by an instruction other than {@code br_if} or
     *         {@code if}
     * @throws IllegalStateException if the builder is closed or poisoned
     */
    @NotNull
    @Contract("_, _ -> this")
    CodeBuilder memoryInit(@NotNull final MemoryHandle memory, @NotNull final DataHandle segment);

    /**
     * Emits {@code data.drop} ({@code 0xFC 9 dataidx}) and causes the module to emit its data-count section.
     *
     * <p>The operation requires {@link de.splatgames.aether.nodes.wasm.feature.WasmFeature#BULK_MEMORY}.
     *
     * @param segment passive data segment to discard
     * @return this builder
     * @throws NullPointerException if {@code segment} is {@code null}
     * @throws WasmBuildException if the feature or handle is invalid, the body-size bound is exceeded or another thread
     *         calls or a pending branch hint is followed by an instruction other than {@code br_if} or {@code if}
     * @throws IllegalStateException if the builder is closed or poisoned
     */
    @NotNull
    @Contract("_ -> this")
    CodeBuilder dataDrop(@NotNull final DataHandle segment);

    /**
     * Emits {@code v128.const} ({@code 0xFD 12} followed by sixteen little-endian bytes).
     *
     * <p>The low lane supplies bytes zero through seven and the high lane supplies bytes eight through fifteen. The
     * operation requires {@link de.splatgames.aether.nodes.wasm.feature.WasmFeature#SIMD} and has stack effect
     * {@code [] -> [v128]}.
     *
     * @param low raw low 64 bits
     * @param high raw high 64 bits
     * @return this builder
     * @throws WasmBuildException if SIMD is disabled, the body-size bound is exceeded or another thread calls or a
     *         pending branch hint is followed by an instruction other than {@code br_if} or {@code if}
     * @throws IllegalStateException if the builder is closed or poisoned
     */
    @NotNull
    @Contract("_, _ -> this")
    CodeBuilder v128Const(final long low, final long high);

    /**
     * Emits a SIMD operation whose descriptor has no immediate.
     *
     * <p>Every operation requires {@link de.splatgames.aether.nodes.wasm.feature.WasmFeature#SIMD}. A relaxed operation
     * also requires {@link de.splatgames.aether.nodes.wasm.feature.WasmFeature#RELAXED_SIMD}.
     *
     * @param operation SIMD operation classified as {@link SimdOp.Immediate#NONE}
     * @return this builder
     * @throws NullPointerException if {@code operation} is {@code null}
     * @throws IllegalArgumentException if the operation requires another SIMD member
     * @throws WasmBuildException if a required feature is disabled, operands are invalid, the body-size bound is
     *         exceeded or another thread calls or a pending branch hint is followed by an instruction other than {@code
     *         br_if} or {@code if}
     * @throws IllegalStateException if the builder is closed or poisoned
     */
    @NotNull
    @Contract("_ -> this")
    CodeBuilder simd(@NotNull final SimdOp operation);

    /**
     * Emits a SIMD lane operation followed by its unsigned lane byte.
     *
     * @param operation SIMD operation classified as {@link SimdOp.Immediate#LANE}
     * @param lane lane index below {@link SimdOp#laneCount()}
     * @return this builder
     * @throws NullPointerException if {@code operation} is {@code null}
     * @throws IllegalArgumentException if the operation requires another SIMD member or {@code lane} is out of range
     * @throws WasmBuildException if SIMD is disabled, operands are invalid, the body-size bound is exceeded or another
     *         thread calls or a pending branch hint is followed by an instruction other than {@code br_if} or {@code
     *         if}
     * @throws IllegalStateException if the builder is closed or poisoned
     */
    @NotNull
    @Contract("_, _ -> this")
    CodeBuilder simdLane(@NotNull final SimdOp operation,
            @Range(from = 0, to = 15) final int lane);

    /**
     * Emits {@code i8x16.shuffle} ({@code 0xFD 13}) followed by sixteen lane bytes.
     *
     * <p>Each copied lane index must be below 32. The operation consumes two vectors and produces one vector.
     *
     * @param lanes exactly sixteen lane indices in the inclusive range 0 through 31
     * @return this builder
     * @throws NullPointerException if {@code lanes} is {@code null}
     * @throws IllegalArgumentException if the array length or a lane index is invalid
     * @throws WasmBuildException if SIMD is disabled, operands are invalid, the body-size bound is exceeded or another
     *         thread calls or a pending branch hint is followed by an instruction other than {@code br_if} or {@code
     *         if}
     * @throws IllegalStateException if the builder is closed or poisoned
     */
    @NotNull
    @Contract("_ -> this")
    CodeBuilder simdShuffle(@NotNull final byte @NotNull [] lanes);

    /**
     * Emits a SIMD memory operation followed by its checked memory argument.
     *
     * @param operation SIMD operation classified as {@link SimdOp.Immediate#MEMORY}
     * @param memory memory to access
     * @param memArg alignment and unsigned offset
     * @return this builder
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if the operation requires another SIMD member
     * @throws WasmBuildException if SIMD is disabled or the handle, memory argument or operands are invalid, the
     *         body-size bound is exceeded or another thread calls or a pending branch hint is followed by an
     *         instruction other than {@code br_if} or {@code if}
     * @throws IllegalStateException if the builder is closed or poisoned
     */
    @NotNull
    @Contract("_, _, _ -> this")
    CodeBuilder simdMemory(@NotNull final SimdOp operation,
            @NotNull final MemoryHandle memory,
            @NotNull final MemArg memArg);

    /**
     * Emits a SIMD memory-lane operation followed by its memory argument and lane byte.
     *
     * @param operation SIMD operation classified as {@link SimdOp.Immediate#MEMORY_LANE}
     * @param memory memory to access
     * @param memArg alignment and unsigned offset
     * @param lane lane index below {@link SimdOp#laneCount()}
     * @return this builder
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if the operation requires another SIMD member or {@code lane} is out of range
     * @throws WasmBuildException if SIMD is disabled or the handle, memory argument or operands are invalid, the
     *         body-size bound is exceeded or another thread calls or a pending branch hint is followed by an
     *         instruction other than {@code br_if} or {@code if}
     * @throws IllegalStateException if the builder is closed or poisoned
     */
    @NotNull
    @Contract("_, _, _, _ -> this")
    CodeBuilder simdMemoryLane(@NotNull final SimdOp operation,
            @NotNull final MemoryHandle memory,
            @NotNull final MemArg memArg,
            @Range(from = 0, to = 15) final int lane);

    /**
     * Emits {@code ref.null} ({@code 0xD0 heaptype}) and pushes a nullable reference to the supplied heap type.
     *
     * <p>The operation requires {@link de.splatgames.aether.nodes.wasm.feature.WasmFeature#REFERENCE_TYPES}; indexed
     * and specialized heap types may impose additional feature requirements.
     *
     * @param type heap type of the null reference
     * @return this builder
     * @throws NullPointerException if {@code type} is {@code null}
     * @throws WasmBuildException if the heap type or a required feature is invalid, the body-size bound is exceeded or
     *         another thread calls or a pending branch hint is followed by an instruction other than {@code br_if} or
     *         {@code if}
     * @throws IllegalStateException if the builder is closed or poisoned
     */
    @NotNull
    @Contract("_ -> this")
    CodeBuilder refNull(@NotNull final HeapType type);

    /**
     * Emits {@code ref.is_null} ({@code 0xD1}) with stack effect {@code [ref] -> [i32]}.
     *
     * <p>The operation requires {@link de.splatgames.aether.nodes.wasm.feature.WasmFeature#REFERENCE_TYPES}.
     *
     * @return this builder
     * @throws WasmBuildException if the feature or operand is invalid, the body-size bound is exceeded or another
     *         thread calls or a pending branch hint is followed by an instruction other than {@code br_if} or {@code
     *         if}
     * @throws IllegalStateException if the builder is closed or poisoned
     */
    @NotNull
    @Contract("-> this")
    CodeBuilder refIsNull();

    /**
     * Emits {@code ref.func} ({@code 0xD2 funcidx}) and pushes a non-null reference to the function's defined type.
     *
     * <p>The operation requires {@link de.splatgames.aether.nodes.wasm.feature.WasmFeature#REFERENCE_TYPES}.
     * Referencing an otherwise undeclared function automatically contributes it to the module's declarative element
     * segment.
     *
     * @param function function to reference
     * @return this builder
     * @throws NullPointerException if {@code function} is {@code null}
     * @throws WasmBuildException if the feature is disabled, the handle is not owned by this module, the body-size
     *         bound is exceeded or another thread calls or a pending branch hint is followed by an instruction other
     *         than {@code br_if} or {@code if}
     * @throws IllegalStateException if the builder is closed or poisoned
     */
    @NotNull
    @Contract("_ -> this")
    CodeBuilder refFunc(@NotNull final FuncHandle function);

    /**
     * Emits {@code ref.as_non_null} ({@code 0xD4}) and narrows a nullable reference.
     *
     * <p>The instruction has stack effect {@code [(ref null ht)] -> [(ref ht)]} and requires
     * {@link de.splatgames.aether.nodes.wasm.feature.WasmFeature#FUNCTION_REFERENCES}.
     *
     * @return this builder
     * @throws WasmBuildException if the feature, operand, pending hint or body-size bound is invalid, or another thread
     *         calls
     * @throws IllegalStateException if the builder is closed or poisoned
     */
    @NotNull
    @Contract("-> this")
    CodeBuilder refAsNonNull();

    /**
     * Emits {@code ref.eq} ({@code 0xD3}) with stack effect {@code [eqref eqref] -> [i32]}.
     *
     * @return this builder
     * @throws WasmBuildException if GC is disabled, the operands, pending hint or body-size bound are invalid, or
     *         another thread calls
     * @throws IllegalStateException if the builder is closed or poisoned
     */
    @ApiStatus.Experimental
    @NotNull
    @Contract("-> this")
    CodeBuilder refEq();

    /**
     * Emits {@code struct.new} ({@code 0xFB 0x00 typeidx}) and consumes the fields in declaration order.
     *
     * @param type structure type
     * @return this builder
     * @throws NullPointerException if {@code type} is {@code null}
     * @throws WasmBuildException if GC is disabled, the type, operands, pending hint or body-size bound are invalid, or
     *         another thread calls
     * @throws IllegalStateException if the builder is closed or poisoned
     */
    @ApiStatus.Experimental
    @NotNull
    @Contract("_ -> this")
    CodeBuilder structNew(@NotNull final TypeHandle type);

    /**
     * Emits {@code struct.new_default} ({@code 0xFB 0x01 typeidx}) for a structure with defaultable fields.
     *
     * @param type structure type
     * @return this builder
     * @throws NullPointerException if {@code type} is {@code null}
     * @throws WasmBuildException if GC is disabled, the type, a field, pending hint or body-size bound is invalid, or
     *         another thread calls
     * @throws IllegalStateException if the builder is closed or poisoned
     */
    @ApiStatus.Experimental
    @NotNull
    @Contract("_ -> this")
    CodeBuilder structNewDefault(@NotNull final TypeHandle type);

    /**
     * Emits {@code struct.get} ({@code 0xFB 0x02 typeidx fieldidx}) for an unpacked field.
     *
     * @param type structure type
     * @param field zero-based field index
     * @return this builder
     * @throws NullPointerException if {@code type} is {@code null}
     * @throws IllegalArgumentException if {@code field} is negative
     * @throws WasmBuildException if GC is disabled, the type, field, operand, pending hint or body-size bound is
     *         invalid, or another thread calls
     * @throws IllegalStateException if the builder is closed or poisoned
     */
    @ApiStatus.Experimental
    @NotNull
    @Contract("_, _ -> this")
    CodeBuilder structGet(@NotNull final TypeHandle type,
            @Range(from = 0, to = Integer.MAX_VALUE) final int field);

    /**
     * Emits {@code struct.get_s} or {@code struct.get_u} for a packed field.
     *
     * @param type structure type
     * @param field zero-based field index
     * @param signed {@code true} for sign extension, {@code false} for zero extension
     * @return this builder
     * @throws NullPointerException if {@code type} is {@code null}
     * @throws IllegalArgumentException if {@code field} is negative
     * @throws WasmBuildException if GC is disabled, the type, field, operand, pending hint or body-size bound is
     *         invalid, or another thread calls
     * @throws IllegalStateException if the builder is closed or poisoned
     */
    @ApiStatus.Experimental
    @NotNull
    @Contract("_, _, _ -> this")
    CodeBuilder structGet(@NotNull final TypeHandle type,
            @Range(from = 0, to = Integer.MAX_VALUE) final int field,
            final boolean signed);

    /**
     * Emits {@code struct.set} ({@code 0xFB 0x05 typeidx fieldidx}) for a mutable field.
     *
     * @param type structure type
     * @param field zero-based field index
     * @return this builder
     * @throws NullPointerException if {@code type} is {@code null}
     * @throws IllegalArgumentException if {@code field} is negative
     * @throws WasmBuildException if GC is disabled, the type, field, operands, pending hint or body-size bound are
     *         invalid, or another thread calls
     * @throws IllegalStateException if the builder is closed or poisoned
     */
    @ApiStatus.Experimental
    @NotNull
    @Contract("_, _ -> this")
    CodeBuilder structSet(@NotNull final TypeHandle type,
            @Range(from = 0, to = Integer.MAX_VALUE) final int field);

    /**
     * Emits {@code array.new} ({@code 0xFB 0x06 typeidx}) from an element value and {@code i32} length.
     *
     * @param type array type
     * @return this builder
     * @throws NullPointerException if {@code type} is {@code null}
     * @throws WasmBuildException if GC is disabled, the type, operands, pending hint or body-size bound are invalid, or
     *         another thread calls
     * @throws IllegalStateException if the builder is closed or poisoned
     */
    @ApiStatus.Experimental
    @NotNull
    @Contract("_ -> this")
    CodeBuilder arrayNew(@NotNull final TypeHandle type);

    /**
     * Emits {@code array.new_default} ({@code 0xFB 0x07 typeidx}) from an {@code i32} length.
     *
     * @param type array type with a defaultable element
     * @return this builder
     * @throws NullPointerException if {@code type} is {@code null}
     * @throws WasmBuildException if GC is disabled, the type, element, operand, pending hint or body-size bound is
     *         invalid, or another thread calls
     * @throws IllegalStateException if the builder is closed or poisoned
     */
    @ApiStatus.Experimental
    @NotNull
    @Contract("_ -> this")
    CodeBuilder arrayNewDefault(@NotNull final TypeHandle type);

    /**
     * Emits {@code array.new_fixed} ({@code 0xFB 0x08 typeidx count}) from {@code count} element operands.
     *
     * <p>The check does not allocate storage proportional to {@code count}.
     *
     * @param type array type
     * @param count element operand count
     * @return this builder
     * @throws NullPointerException if {@code type} is {@code null}
     * @throws IllegalArgumentException if {@code count} is negative
     * @throws WasmBuildException if GC is disabled, the type, operands, pending hint or body-size bound are invalid, or
     *         another thread calls
     * @throws IllegalStateException if the builder is closed or poisoned
     */
    @ApiStatus.Experimental
    @NotNull
    @Contract("_, _ -> this")
    CodeBuilder arrayNewFixed(@NotNull final TypeHandle type,
            @Range(from = 0, to = Integer.MAX_VALUE) final int count);

    /**
     * Emits {@code array.new_data} ({@code 0xFB 0x09 typeidx dataidx}) and enables the data-count section.
     *
     * @param type numeric or vector array type
     * @param data source data segment
     * @return this builder
     * @throws NullPointerException if an argument is {@code null}
     * @throws WasmBuildException if GC is disabled, a handle, element, operands, pending hint or body-size bound is
     *         invalid, or another thread calls
     * @throws IllegalStateException if the builder is closed or poisoned
     */
    @ApiStatus.Experimental
    @NotNull
    @Contract("_, _ -> this")
    CodeBuilder arrayNewData(@NotNull final TypeHandle type, @NotNull final DataHandle data);

    /**
     * Emits {@code array.new_elem} ({@code 0xFB 0x0A typeidx elemidx}) for a compatible reference array.
     *
     * @param type reference array type
     * @param element source element segment
     * @return this builder
     * @throws NullPointerException if an argument is {@code null}
     * @throws WasmBuildException if GC is disabled, a handle, element type, operands, pending hint or body-size bound
     *         is invalid, or another thread calls
     * @throws IllegalStateException if the builder is closed or poisoned
     */
    @ApiStatus.Experimental
    @NotNull
    @Contract("_, _ -> this")
    CodeBuilder arrayNewElem(@NotNull final TypeHandle type, @NotNull final ElemHandle element);

    /**
     * Emits {@code array.get} ({@code 0xFB 0x0B typeidx}) for an unpacked element.
     *
     * @param type array type
     * @return this builder
     * @throws NullPointerException if {@code type} is {@code null}
     * @throws WasmBuildException if GC is disabled, the type, element, operands, pending hint or body-size bound is
     *         invalid, or another thread calls
     * @throws IllegalStateException if the builder is closed or poisoned
     */
    @ApiStatus.Experimental
    @NotNull
    @Contract("_ -> this")
    CodeBuilder arrayGet(@NotNull final TypeHandle type);

    /**
     * Emits {@code array.get_s} or {@code array.get_u} for a packed element.
     *
     * @param type array type
     * @param signed {@code true} for sign extension, {@code false} for zero extension
     * @return this builder
     * @throws NullPointerException if {@code type} is {@code null}
     * @throws WasmBuildException if GC is disabled, the type, element, operands, pending hint or body-size bound is
     *         invalid, or another thread calls
     * @throws IllegalStateException if the builder is closed or poisoned
     */
    @ApiStatus.Experimental
    @NotNull
    @Contract("_, _ -> this")
    CodeBuilder arrayGet(@NotNull final TypeHandle type, final boolean signed);

    /**
     * Emits {@code array.set} ({@code 0xFB 0x0E typeidx}) for a mutable element.
     *
     * @param type array type
     * @return this builder
     * @throws NullPointerException if {@code type} is {@code null}
     * @throws WasmBuildException if GC is disabled, the type, mutability, operands, pending hint or body-size bound is
     *         invalid, or another thread calls
     * @throws IllegalStateException if the builder is closed or poisoned
     */
    @ApiStatus.Experimental
    @NotNull
    @Contract("_ -> this")
    CodeBuilder arraySet(@NotNull final TypeHandle type);

    /**
     * Emits {@code array.len} ({@code 0xFB 0x0F}) with stack effect {@code [arrayref] -> [i32]}.
     *
     * @return this builder
     * @throws WasmBuildException if GC is disabled, the operand, pending hint or body-size bound is invalid, or another
     *         thread calls
     * @throws IllegalStateException if the builder is closed or poisoned
     */
    @ApiStatus.Experimental
    @NotNull
    @Contract("-> this")
    CodeBuilder arrayLen();

    /**
     * Emits {@code array.fill} ({@code 0xFB 0x10 typeidx}) for a mutable element.
     *
     * @param type array type
     * @return this builder
     * @throws NullPointerException if {@code type} is {@code null}
     * @throws WasmBuildException if GC is disabled, the type, mutability, operands, pending hint or body-size bound is
     *         invalid, or another thread calls
     * @throws IllegalStateException if the builder is closed or poisoned
     */
    @ApiStatus.Experimental
    @NotNull
    @Contract("_ -> this")
    CodeBuilder arrayFill(@NotNull final TypeHandle type);

    /**
     * Emits {@code array.copy} ({@code 0xFB 0x11 dsttype srctype}) between compatible arrays.
     *
     * @param destination mutable destination array type
     * @param source source array type
     * @return this builder
     * @throws NullPointerException if an argument is {@code null}
     * @throws WasmBuildException if GC is disabled, a type, mutability, storage relation, operands, pending hint or
     *         body-size bound is invalid, or another thread calls
     * @throws IllegalStateException if the builder is closed or poisoned
     */
    @ApiStatus.Experimental
    @NotNull
    @Contract("_, _ -> this")
    CodeBuilder arrayCopy(@NotNull final TypeHandle destination, @NotNull final TypeHandle source);

    /**
     * Emits {@code array.init_data} ({@code 0xFB 0x12 typeidx dataidx}) and enables the data-count section.
     *
     * @param type mutable numeric or vector array type
     * @param data source data segment
     * @return this builder
     * @throws NullPointerException if an argument is {@code null}
     * @throws WasmBuildException if GC is disabled, a handle, element, operands, pending hint or body-size bound is
     *         invalid, or another thread calls
     * @throws IllegalStateException if the builder is closed or poisoned
     */
    @ApiStatus.Experimental
    @NotNull
    @Contract("_, _ -> this")
    CodeBuilder arrayInitData(@NotNull final TypeHandle type, @NotNull final DataHandle data);

    /**
     * Emits {@code array.init_elem} ({@code 0xFB 0x13 typeidx elemidx}) for a compatible mutable reference array.
     *
     * @param type mutable reference array type
     * @param element source element segment
     * @return this builder
     * @throws NullPointerException if an argument is {@code null}
     * @throws WasmBuildException if GC is disabled, a handle, element type, operands, pending hint or body-size bound
     *         is invalid, or another thread calls
     * @throws IllegalStateException if the builder is closed or poisoned
     */
    @ApiStatus.Experimental
    @NotNull
    @Contract("_, _ -> this")
    CodeBuilder arrayInitElem(@NotNull final TypeHandle type, @NotNull final ElemHandle element);

    /**
     * Emits {@code ref.test} ({@code 0xFB 0x14/0x15 heaptype}) for one reference hierarchy.
     *
     * @param type tested reference type; its nullability selects the subopcode
     * @return this builder
     * @throws NullPointerException if {@code type} is {@code null}
     * @throws WasmBuildException if GC or a heap-type feature is disabled, the type, operand, pending hint or body-size
     *         bound is invalid, or another thread calls
     * @throws IllegalStateException if the builder is closed or poisoned
     */
    @ApiStatus.Experimental
    @NotNull
    @Contract("_ -> this")
    CodeBuilder refTest(@NotNull final RefType type);

    /**
     * Emits {@code ref.cast} ({@code 0xFB 0x16/0x17 heaptype}) and narrows within one reference hierarchy.
     *
     * @param type target reference type; its nullability selects the subopcode
     * @return this builder
     * @throws NullPointerException if {@code type} is {@code null}
     * @throws WasmBuildException if GC or a heap-type feature is disabled, the type, operand, pending hint or body-size
     *         bound is invalid, or another thread calls
     * @throws IllegalStateException if the builder is closed or poisoned
     */
    @ApiStatus.Experimental
    @NotNull
    @Contract("_ -> this")
    CodeBuilder refCast(@NotNull final RefType type);

    /**
     * Emits {@code br_on_cast} ({@code 0xFB 0x18 flags label heaptype heaptype}).
     *
     * <p>The target type must be a subtype of the source. The branch carries the successful cast, while fall-through
     * carries the source-minus-target type.
     *
     * @param target open target label
     * @param from encoded source reference type
     * @param to encoded target reference type
     * @return this builder
     * @throws NullPointerException if an argument is {@code null}
     * @throws WasmBuildException if GC or a heap-type feature is disabled, the label, relation, operands or pending
     *         hint is invalid, the body-size bound is exceeded, or another thread calls
     * @throws IllegalStateException if the builder is closed or poisoned
     */
    @ApiStatus.Experimental
    @NotNull
    @Contract("_, _, _ -> this")
    CodeBuilder brOnCast(@NotNull final Label target,
            @NotNull final RefType from,
            @NotNull final RefType to);

    /**
     * Emits {@code br_on_cast_fail} ({@code 0xFB 0x19 flags label heaptype heaptype}).
     *
     * <p>The target type must be a subtype of the source. The branch carries the source-minus-target type, while
     * fall-through carries the successful cast.
     *
     * @param target open target label
     * @param from encoded source reference type
     * @param to encoded target reference type
     * @return this builder
     * @throws NullPointerException if an argument is {@code null}
     * @throws WasmBuildException if GC or a heap-type feature is disabled, the label, relation, operands or pending
     *         hint is invalid, the body-size bound is exceeded, or another thread calls
     * @throws IllegalStateException if the builder is closed or poisoned
     */
    @ApiStatus.Experimental
    @NotNull
    @Contract("_, _, _ -> this")
    CodeBuilder brOnCastFail(@NotNull final Label target,
            @NotNull final RefType from,
            @NotNull final RefType to);

    /**
     * Emits {@code any.convert_extern} ({@code 0xFB 0x1A}) and preserves nullability.
     *
     * @return this builder
     * @throws WasmBuildException if GC is disabled, the operand, pending hint or body-size bound is invalid, or another
     *         thread calls
     * @throws IllegalStateException if the builder is closed or poisoned
     */
    @ApiStatus.Experimental
    @NotNull
    @Contract("-> this")
    CodeBuilder anyConvertExtern();

    /**
     * Emits {@code extern.convert_any} ({@code 0xFB 0x1B}) and preserves nullability.
     *
     * @return this builder
     * @throws WasmBuildException if GC is disabled, the operand, pending hint or body-size bound is invalid, or another
     *         thread calls
     * @throws IllegalStateException if the builder is closed or poisoned
     */
    @ApiStatus.Experimental
    @NotNull
    @Contract("-> this")
    CodeBuilder externConvertAny();

    /**
     * Emits {@code ref.i31} ({@code 0xFB 0x1C}) with stack effect {@code [i32] -> [(ref i31)]}.
     *
     * @return this builder
     * @throws WasmBuildException if GC is disabled, the operand, pending hint or body-size bound is invalid, or another
     *         thread calls
     * @throws IllegalStateException if the builder is closed or poisoned
     */
    @ApiStatus.Experimental
    @NotNull
    @Contract("-> this")
    CodeBuilder refI31();

    /**
     * Emits {@code i31.get_s} or {@code i31.get_u} with stack effect {@code [i31ref] -> [i32]}.
     *
     * @param signed {@code true} for sign extension, {@code false} for zero extension
     * @return this builder
     * @throws WasmBuildException if GC is disabled, the operand, pending hint or body-size bound is invalid, or another
     *         thread calls
     * @throws IllegalStateException if the builder is closed or poisoned
     */
    @ApiStatus.Experimental
    @NotNull
    @Contract("_ -> this")
    CodeBuilder i31Get(final boolean signed);

    /**
     * Emits {@code throw} ({@code 0x08 tagidx}) after consuming the tag parameters.
     *
     * <p>The current path becomes unreachable. The instruction requires
     * {@link de.splatgames.aether.nodes.wasm.feature.WasmFeature#EXCEPTIONS}.
     *
     * @param tag exception tag whose payload is thrown
     * @return this builder
     * @throws NullPointerException if {@code tag} is {@code null}
     * @throws WasmBuildException if the feature, handle, operands, pending hint or body-size bound is invalid, or
     *         another thread calls
     * @throws IllegalStateException if the builder is closed or poisoned
     */
    @NotNull
    @Contract("_ -> this")
    CodeBuilder throwTag(@NotNull final TagHandle tag);

    /**
     * Emits {@code throw_ref} ({@code 0x0A}) after consuming {@code exnref}.
     *
     * <p>The current path becomes unreachable. The instruction requires
     * {@link de.splatgames.aether.nodes.wasm.feature.WasmFeature#EXCEPTIONS}.
     *
     * @return this builder
     * @throws WasmBuildException if the feature, operand, pending hint or body-size bound is invalid, or another thread
     *         calls
     * @throws IllegalStateException if the builder is closed or poisoned
     */
    @NotNull
    @Contract("-> this")
    CodeBuilder throwRef();

    /**
     * Emits {@code i32.const} ({@code 0x41 s32}) and pushes {@code i32}.
     *
     * @param value the signed constant value
     * @return this builder
     * @throws WasmBuildException if the instruction limit is exceeded or the builder is called from another thread or a
     *         pending branch hint is followed by an instruction other than {@code br_if} or {@code if}
     * @throws IllegalStateException if the body callback has ended or a structured callback has failed
     */
    @NotNull
    @Contract("_ -> this")
    CodeBuilder i32Const(final int value);

    /**
     * Emits {@code i64.const} ({@code 0x42 s64}) and pushes {@code i64}.
     *
     * @param value the signed constant value
     * @return this builder
     * @throws WasmBuildException if the instruction limit is exceeded or the builder is called from another thread or a
     *         pending branch hint is followed by an instruction other than {@code br_if} or {@code if}
     * @throws IllegalStateException if the body callback has ended or a structured callback has failed
     */
    @NotNull
    @Contract("_ -> this")
    CodeBuilder i64Const(final long value);

    /**
     * Emits {@code f32.const} ({@code 0x43} followed by four little-endian bytes) and pushes {@code f32}.
     *
     * <p>The raw bits are written unchanged, including NaN payloads.
     *
     * @param rawBits the raw IEEE 754 bit pattern
     * @return this builder
     * @throws WasmBuildException if the instruction limit is exceeded or the builder is called from another thread or a
     *         pending branch hint is followed by an instruction other than {@code br_if} or {@code if}
     * @throws IllegalStateException if the body callback has ended or a structured callback has failed
     */
    @NotNull
    @Contract("_ -> this")
    CodeBuilder f32ConstBits(final int rawBits);

    /**
     * Emits {@code f64.const} ({@code 0x44} followed by eight little-endian bytes) and pushes {@code f64}.
     *
     * <p>The raw bits are written unchanged, including NaN payloads.
     *
     * @param rawBits the raw IEEE 754 bit pattern
     * @return this builder
     * @throws WasmBuildException if the instruction limit is exceeded or the builder is called from another thread or a
     *         pending branch hint is followed by an instruction other than {@code br_if} or {@code if}
     * @throws IllegalStateException if the body callback has ended or a structured callback has failed
     */
    @NotNull
    @Contract("_ -> this")
    CodeBuilder f64ConstBits(final long rawBits);

    /**
     * Emits one catalogued numeric opcode and applies its declared stack signature.
     *
     * @param operation the numeric operation
     * @return this builder
     * @throws NullPointerException if {@code operation} is {@code null}
     * @throws WasmBuildException if the operation's feature or operands are invalid, the instruction limit is exceeded
     *         or the builder is called from another thread or a pending branch hint is followed by an instruction other
     *         than {@code br_if} or {@code if}
     * @throws IllegalStateException if the body callback has ended or a structured callback has failed
     */
    @NotNull
    @Contract("_ -> this")
    CodeBuilder numeric(@NotNull final NumericOp operation);

    /**
     * Emits {@code i32.add} with stack effect {@code [i32 i32] -> [i32]}.
     *
     * @return this builder
     * @throws WasmBuildException if operands are invalid, the instruction limit is exceeded or another thread calls or
     *         a pending branch hint is followed by an instruction other than {@code br_if} or {@code if}
     * @throws IllegalStateException if the body callback has ended or a structured callback has failed
     */
    @NotNull
    @Contract("-> this")
    CodeBuilder i32Add();

    /**
     * Emits {@code i32.sub} with stack effect {@code [i32 i32] -> [i32]}.
     *
     * @return this builder
     * @throws WasmBuildException if operands are invalid, the instruction limit is exceeded or another thread calls or
     *         a pending branch hint is followed by an instruction other than {@code br_if} or {@code if}
     * @throws IllegalStateException if the body callback has ended or a structured callback has failed
     */
    @NotNull
    @Contract("-> this")
    CodeBuilder i32Sub();

    /**
     * Emits {@code i32.mul} with stack effect {@code [i32 i32] -> [i32]}.
     *
     * @return this builder
     * @throws WasmBuildException if operands are invalid, the instruction limit is exceeded or another thread calls or
     *         a pending branch hint is followed by an instruction other than {@code br_if} or {@code if}
     * @throws IllegalStateException if the body callback has ended or a structured callback has failed
     */
    @NotNull
    @Contract("-> this")
    CodeBuilder i32Mul();

    /**
     * Emits {@code i32.eqz} with stack effect {@code [i32] -> [i32]}.
     *
     * @return this builder
     * @throws WasmBuildException if operands are invalid, the instruction limit is exceeded or another thread calls or
     *         a pending branch hint is followed by an instruction other than {@code br_if} or {@code if}
     * @throws IllegalStateException if the body callback has ended or a structured callback has failed
     */
    @NotNull
    @Contract("-> this")
    CodeBuilder i32Eqz();

    /**
     * Emits {@code i64.add} with stack effect {@code [i64 i64] -> [i64]}.
     *
     * @return this builder
     * @throws WasmBuildException if operands are invalid, the instruction limit is exceeded or another thread calls or
     *         a pending branch hint is followed by an instruction other than {@code br_if} or {@code if}
     * @throws IllegalStateException if the body callback has ended or a structured callback has failed
     */
    @NotNull
    @Contract("-> this")
    CodeBuilder i64Add();

    /**
     * Emits {@code i64.sub} with stack effect {@code [i64 i64] -> [i64]}.
     *
     * @return this builder
     * @throws WasmBuildException if operands are invalid, the instruction limit is exceeded or another thread calls or
     *         a pending branch hint is followed by an instruction other than {@code br_if} or {@code if}
     * @throws IllegalStateException if the body callback has ended or a structured callback has failed
     */
    @NotNull
    @Contract("-> this")
    CodeBuilder i64Sub();

    /**
     * Emits {@code i64.mul} with stack effect {@code [i64 i64] -> [i64]}.
     *
     * @return this builder
     * @throws WasmBuildException if operands are invalid, the instruction limit is exceeded or another thread calls or
     *         a pending branch hint is followed by an instruction other than {@code br_if} or {@code if}
     * @throws IllegalStateException if the body callback has ended or a structured callback has failed
     */
    @NotNull
    @Contract("-> this")
    CodeBuilder i64Mul();

    /**
     * Associates a source span with the offset of the next instruction.
     *
     * <p>Marks at the same offset are retained in call order. Source lookup in the finished binary selects the last
     * such mark.
     *
     * @param span the source span associated with subsequent code
     * @return this builder
     * @throws NullPointerException if {@code span} is {@code null}
     * @throws WasmBuildException if the builder is called from another thread
     * @throws IllegalStateException if the body callback has ended, a nested builder view is closed or a structured
     *         callback has failed
     */
    @NotNull
    @Contract("_ -> this")
    CodeBuilder mark(@NotNull final Span span);

    /**
     * Closes the innermost begin-form structured instruction.
     *
     * <p>The module builder writes the function body's final {@code end} after the body callback returns.
     * A callback-form structured instruction closes when its callback returns, so {@code end()} cannot close it.
     *
     * @return this builder
     * @throws WasmBuildException if no begin-form structured instruction is open, the innermost instruction is
     *         callback-form, its result stack is invalid, the instruction limit is exceeded or another thread calls or
     *         a pending branch hint is followed by an instruction other than {@code br_if} or {@code if}
     * @throws IllegalStateException if the body callback has ended, a nested builder view is closed or a structured
     *         callback has failed
     */
    @NotNull
    @Contract("-> this")
    CodeBuilder end();

    /**
     * Returns an unmodifiable snapshot of the operand stack above the innermost open structured frame.
     *
     * <p>Entries are ordered bottom first. Values below that frame's opening height are not included, even when this
     * method is called through an outer builder view. The snapshot may contain the stack-only bottom type after
     * unreachable code.
     *
     * @return operand types above the innermost frame in bottom-first order
     * @throws WasmBuildException if the builder is called from another thread
     * @throws IllegalStateException if the body callback has ended, a nested builder view is closed or a structured
     *         callback has failed
     */
    @NotNull
    @Unmodifiable
    List<ValType> stack();

    /**
     * Reports whether the current instruction position is unreachable.
     *
     * @return {@code true} when stack checking is in the unreachable state
     * @throws WasmBuildException if the builder is called from another thread
     * @throws IllegalStateException if the body callback has ended, a nested builder view is closed or a structured
     *         callback has failed
     */
    boolean isUnreachable();

    /**
     * Returns the offset of the next instruction in the instruction stream.
     *
     * <p>The offset begins at zero for the first instruction and excludes the binary locals vector.
     *
     * @return the number of instruction bytes written so far
     * @throws WasmBuildException if the builder is called from another thread
     * @throws IllegalStateException if the body callback has ended, a nested builder view is closed or a structured
     *         callback has failed
     */
    @Range(from = 0, to = Integer.MAX_VALUE)
    int bodyOffset();
}
