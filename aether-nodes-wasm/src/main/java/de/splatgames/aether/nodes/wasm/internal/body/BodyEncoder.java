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
import de.splatgames.aether.nodes.wasm.binary.OffsetMark;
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
import de.splatgames.aether.nodes.wasm.debug.NameMap;
import de.splatgames.aether.nodes.wasm.feature.WasmFeature;
import de.splatgames.aether.nodes.wasm.handle.DataHandle;
import de.splatgames.aether.nodes.wasm.handle.ElemHandle;
import de.splatgames.aether.nodes.wasm.handle.FuncHandle;
import de.splatgames.aether.nodes.wasm.handle.GlobalHandle;
import de.splatgames.aether.nodes.wasm.handle.MemoryHandle;
import de.splatgames.aether.nodes.wasm.handle.TableHandle;
import de.splatgames.aether.nodes.wasm.handle.TagHandle;
import de.splatgames.aether.nodes.wasm.handle.TypeHandle;
import de.splatgames.aether.nodes.wasm.internal.ByteSink;
import de.splatgames.aether.nodes.wasm.internal.DebugNames;
import de.splatgames.aether.nodes.wasm.internal.OperatorChecker;
import de.splatgames.aether.nodes.wasm.internal.module.TypeRegistry;
import de.splatgames.aether.nodes.wasm.type.AbsHeapType;
import de.splatgames.aether.nodes.wasm.type.AddressType;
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
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Consumer;

/**
 * Encodes and checks one function body on the thread executing its body callback.
 *
 * <p>The engine owns the instruction bytes, local identities, source marks and validation stacks. Lifecycle-scoped
 * {@code CodeView} instances are the only public-builder implementations and delegate each operation here.
 *
 * <p>Its instruction typing mirrors {@code CodeValidator}; a rule changed in one is changed in the other.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class BodyEncoder {

    /**
     * Thread-safe module type and handle services.
     */
    @NotNull
    private final BodyContext context;

    /**
     * Final function index after import freezing.
     */
    private final int functionIndex;

    /**
     * Arbitrary unescaped function debug name.
     */
    @NotNull
    private final String functionName;

    /**
     * Declared function signature.
     */
    @NotNull
    private final FuncType type;

    /**
     * Thread that owns this encoder.
     */
    @NotNull
    private final Thread owner;

    /**
     * Stable identities for parameters followed by declarations.
     */
    @NotNull
    private final List<Local> locals = new ArrayList<>();

    /**
     * Locals declared by the body callback, excluding parameters.
     */
    @NotNull
    private final List<Local> declared = new ArrayList<>();

    /**
     * Instruction bytes, excluding the final function end.
     */
    @NotNull
    private final ByteSink code = new ByteSink();

    /**
     * Pending instruction-stream-relative marks in call order.
     */
    @NotNull
    private final List<PendingMark> pendingMarks = new ArrayList<>();

    /**
     * Consumed instruction-stream-relative branch hints in instruction order.
     */
    @NotNull
    private final List<PendingHint> hints = new ArrayList<>();

    /**
     * Resolved operator and control-stack validator.
     */
    @NotNull
    private final OperatorChecker checker;

    /**
     * Open engine frames, including the outer function frame.
     */
    @NotNull
    private final List<Frame> frames = new ArrayList<>();

    /**
     * Identity lookup from every open label to its frame index.
     */
    @NotNull
    private final Map<Label, Integer> frameIndex = new IdentityHashMap<>();

    /**
     * Top-level function-body view.
     */
    @NotNull
    private final CodeView top;

    /**
     * Maximum instruction bytes accepted by this encoder.
     */
    private final int maxBodyBytes;

    /**
     * Latest source mark for a structured failure.
     */
    @Nullable
    private Span lastMark;

    /**
     * Whether one hint is waiting for its branch instruction.
     */
    private boolean hintPending;

    /**
     * Likelihood value of the pending hint.
     */
    private boolean hintLikely;

    /**
     * Reason a failed structured callback made this body unusable.
     */
    @Nullable
    private String poisoned;

    /**
     * Largest {@code array.new_fixed} operand count emitted successfully.
     */
    private int maxArrayNewFixed;

    /**
     * Whether the body callback may no longer use this encoder.
     */
    private boolean closed;

    /**
     * Creates an empty body encoder owned by the current thread.
     *
     * @param context thread-safe module services
     * @param functionIndex final non-negative module function index
     * @param functionName arbitrary unescaped function debug name
     * @param type declared function signature
     * @throws NullPointerException if a reference argument is {@code null}
     * @throws IllegalArgumentException if {@code functionIndex} is negative
     */
    public BodyEncoder(@NotNull final BodyContext context,
            final int functionIndex,
            @NotNull final String functionName,
            @NotNull final FuncType type) {
        this(context, functionIndex, functionName, type, ByteSink.MAX_SIZE);
    }

    /**
     * Creates an encoder with a reduced instruction-byte limit for boundary tests.
     *
     * @param context thread-safe module services
     * @param functionIndex final non-negative module function index
     * @param functionName arbitrary unescaped function debug name
     * @param type declared function signature
     * @param maxBodyBytes maximum instruction bytes accepted before the implicit final end
     * @throws NullPointerException if a reference argument is {@code null}
     * @throws IllegalArgumentException if an integer argument is outside its supported range
     */
    public BodyEncoder(@NotNull final BodyContext context,
            final int functionIndex,
            @NotNull final String functionName,
            @NotNull final FuncType type,
            final int maxBodyBytes) {
        this.context = Objects.requireNonNull(context, "context");
        if (functionIndex < 0) {
            throw new IllegalArgumentException("functionIndex must be non-negative, but was " + functionIndex);
        }
        if (maxBodyBytes < 0 || maxBodyBytes > ByteSink.MAX_SIZE) {
            throw new IllegalArgumentException(
                    "maxBodyBytes must be between 0 and " + ByteSink.MAX_SIZE + ": " + maxBodyBytes);
        }
        this.functionIndex = functionIndex;
        this.functionName = Objects.requireNonNull(functionName, "functionName");
        this.type = Objects.requireNonNull(type, "type");
        this.maxBodyBytes = maxBodyBytes;
        this.owner = Thread.currentThread();
        this.checker = new OperatorChecker(
                this.context::matches,
                (detail, instruction, expected, actual) -> WasmBuildException.atInstruction(
                        detail,
                        this.functionName,
                        this.code.size(),
                        instruction,
                        expected,
                        actual,
                        this.lastMark),
                type.params(),
                type.results(),
                "the body of function " + DebugNames.render(functionName));
        for (int index = 0; index < type.params().size(); index++) {
            this.locals.add(new Local(index, type.params().get(index), null));
        }
        final Label functionLabel = new Label();
        final Frame functionFrame = new Frame(
                functionLabel,
                Form.FUNCTION,
                "function",
                "the body of function " + DebugNames.render(functionName),
                0);
        this.frames.add(functionFrame);
        this.frameIndex.put(functionLabel, 0);
        this.top = new CodeView(this, functionLabel, null);
    }

    /**
     * Returns the one top-level public builder view.
     *
     * @return the stable function-body view
     * @throws WasmBuildException if another thread calls this encoder
     * @throws IllegalStateException if the encoder is closed or poisoned
     */
    @NotNull
    public CodeBuilder builder() {
        requireUsable();
        return this.top;
    }

    /**
     * Returns one stable parameter-local identity.
     *
     * @param index zero-based parameter index
     * @return the parameter local
     * @throws WasmBuildException if the index is outside the parameter list or another thread calls this encoder
     * @throws IllegalStateException if the encoder is closed or poisoned
     */
    @NotNull
    Local param(@Range(from = 0, to = Integer.MAX_VALUE) final int index) {
        requireUsable();
        if (index < 0 || index >= this.type.params().size()) {
            throw WasmBuildException.of(
                    "function " + DebugNames.render(this.functionName) + " has " + this.type.params().size()
                            + " parameters; parameter " + index + " does not exist");
        }
        return this.locals.get(index);
    }

    /**
     * Declares the next function local after validating its module-dependent type.
     *
     * @param type the non-bottom local type
     * @param debugName optional arbitrary debug name
     * @return the new local identity
     * @throws NullPointerException if {@code type} is {@code null}
     * @throws IllegalArgumentException if {@code type} is the stack-only bottom marker
     * @throws WasmBuildException if the type is invalid, the local space is exhausted or another thread calls
     * @throws IllegalStateException if the encoder is closed or poisoned
     */
    @NotNull
    Local newLocal(@NotNull final ValType type, @Nullable final String debugName) {
        requireUsable();
        Objects.requireNonNull(type, "type");
        final long index = this.locals.size();
        if (index >= Integer.MAX_VALUE) {
            throw WasmBuildException.of(
                    "function " + DebugNames.render(this.functionName)
                            + " cannot declare more than 2147483647 parameters and locals");
        }
        this.context.requireValType(
                type, "local " + index + " of function " + DebugNames.render(this.functionName));
        final Local local = new Local((int) index, type, debugName);
        final int checkedIndex = this.checker.declareLocal(type);
        if (checkedIndex != index) {
            throw new AssertionError("local identity and checker indices diverged");
        }
        this.locals.add(local);
        this.declared.add(local);
        return local;
    }

    /**
     * Records a source span at the next instruction byte.
     *
     * @param span source span to associate with the current instruction offset
     * @throws NullPointerException if {@code span} is {@code null}
     * @throws WasmBuildException if another thread calls this encoder
     * @throws IllegalStateException if the encoder is closed or poisoned
     */
    void mark(@NotNull final Span span) {
        requireUsable();
        Objects.requireNonNull(span, "span");
        this.pendingMarks.add(new PendingMark(this.code.size(), span));
        this.lastMark = span;
    }

    /**
     * Records a likelihood hint for the next conditional branch or conditional.
     *
     * @param likely whether the condition is expected to be non-zero
     */
    void branchHint(final boolean likely) {
        requireUsable();
        if (this.hintPending) {
            throw WasmBuildException.inBody(
                    "branchHint() was called again before the pending hint reached a br_if or if",
                    this.functionName,
                    this.code.size(),
                    this.lastMark);
        }
        this.hintPending = true;
        this.hintLikely = likely;
    }

    /**
     * Closes the innermost begin-form structured instruction.
     *
     * @throws WasmBuildException if no begin-form frame is open, a callback-form frame would be closed, the frame stack
     *         is invalid, the instruction limit is exceeded or another thread calls
     * @throws IllegalStateException if the encoder is closed or poisoned
     */
    void end() {
        requireUsable();
        final Frame frame = this.frames.getLast();
        if (frame.form() == Form.FUNCTION) {
            throw instructionFailure(
                    "end() has no open block to close; the function's final end is written when its body returns",
                    "end",
                    List.of());
        }
        if (frame.form() == Form.CALLBACK) {
            throw instructionFailure(
                    "end() cannot close " + frame.description() + "; it ends when its callback returns",
                    "end",
                    List.of());
        }
        ensureWritable("end", 1);
        this.checker.exit();
        this.code.u8(0x0B);
        popFrame(frame);
    }

    /**
     * Emits and closes one callback-form block.
     *
     * @param type block signature
     * @param body callback run exactly once
     */
    void block(@NotNull final BlockType type,
            @NotNull final Consumer<BlockCodeBuilder> body) {
        callbackControl("block", 0x02, OperatorChecker.FrameKind.BLOCK, type, body);
    }

    /**
     * Emits and closes one callback-form loop.
     *
     * @param type loop signature
     * @param body callback run exactly once
     */
    void loop(@NotNull final BlockType type,
            @NotNull final Consumer<BlockCodeBuilder> body) {
        callbackControl("loop", 0x03, OperatorChecker.FrameKind.LOOP, type, body);
    }

    /**
     * Emits and closes one callback-form conditional.
     *
     * @param type conditional signature
     * @param thenBody then callback run exactly once
     * @param elseBody optional else callback run exactly once
     * @throws NullPointerException if {@code type} or {@code thenBody} is {@code null}
     */
    void ifThenElse(@NotNull final BlockType type,
            @NotNull final Consumer<BlockCodeBuilder> thenBody,
            @Nullable final Consumer<BlockCodeBuilder> elseBody) {
        requireUsable();
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(thenBody, "thenBody");
        final int offset = this.code.size();
        final ResolvedBlock resolved = resolveBlockType("if", type);
        ensureWritable("if", 1 + resolved.bytes().size());
        this.checker.enter(
                "if",
                OperatorChecker.FrameKind.IF,
                resolved.params(),
                resolved.results(),
                description("if", offset));
        this.code.u8(0x04).append(resolved.bytes());
        consumeBranchHint(offset);
        final Frame frame = pushFrame("ifThenElse", Form.CALLBACK, description("if", offset), offset);
        runCallback(frame, thenBody);
        requireCallbackInnermost(frame);
        if (elseBody != null) {
            final String elseDescription = "the else branch of the if at offset " + offset;
            try {
                ensureWritable("else", 1);
                this.checker.elseBranch(elseDescription);
            } catch (final WasmBuildException failure) {
                poison(offset);
                throw failure;
            }
            this.code.u8(0x05);
            final Frame elseFrame = new Frame(
                    frame.label(), Form.CALLBACK, frame.member(), elseDescription, offset);
            this.frames.set(this.frames.size() - 1, elseFrame);
            final CodeView elseView = new CodeView(this, frame.label(), elseDescription);
            runCallback(elseFrame, elseBody, elseView);
            requireCallbackInnermost(elseFrame);
        }
        closeCallbackFrame(this.frames.getLast());
    }

    /**
     * Emits and closes one callback-form {@code try_table}.
     *
     * <p>The callback lifecycle remains inline instead of delegating to {@link #callbackControl}; that delegation would
     * add one Java frame for every nested {@code try_table}. {@link #openControl} owns the shared atomic opening
     * sequence for callback-form {@code try_table}, {@link #callbackControl}, and {@link #beginControl}.
     * {@link #runCallback} uses the same close-and-poison protocol for callback-form conditionals.
     *
     * @param type exception-region signature
     * @param catches ordered catch clauses
     * @param body protected body callback run exactly once
     * @throws NullPointerException if an argument or catch element is {@code null}
     */
    void tryTable(@NotNull final BlockType type,
            @NotNull final List<Catch> catches,
            @NotNull final Consumer<BlockCodeBuilder> body) {
        requireUsable();
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(catches, "catches");
        Objects.requireNonNull(body, "body");
        final Frame frame = openTryTable(type, catches, Form.CALLBACK, "tryTable");
        final CodeView view = new CodeView(this, frame.label(), frame.description());
        boolean completed = false;
        try {
            body.accept(view);
            completed = true;
        } finally {
            view.close();
            if (!completed) {
                poison(frame.openOffset());
            }
        }
        requireCallbackInnermost(frame);
        closeCallbackFrame(frame);
    }

    /**
     * Opens an explicit begin-form block.
     *
     * @param type block signature
     * @return the block label
     */
    @NotNull
    Label beginBlock(@NotNull final BlockType type) {
        return beginControl("beginBlock", "block", 0x02, OperatorChecker.FrameKind.BLOCK, type);
    }

    /**
     * Opens an explicit begin-form loop.
     *
     * @param type loop signature
     * @return the loop label
     */
    @NotNull
    Label beginLoop(@NotNull final BlockType type) {
        return beginControl("beginLoop", "loop", 0x03, OperatorChecker.FrameKind.LOOP, type);
    }

    /**
     * Opens an explicit begin-form conditional.
     *
     * @param type conditional signature
     * @return the conditional label
     */
    @NotNull
    Label beginIf(@NotNull final BlockType type) {
        return beginControl("beginIf", "if", 0x04, OperatorChecker.FrameKind.IF, type);
    }

    /**
     * Opens an explicit begin-form {@code try_table}.
     *
     * @param type exception-region signature
     * @param catches ordered catch clauses
     * @return the new exception-region label
     * @throws NullPointerException if {@code type}, {@code catches} or an element is {@code null}
     */
    @NotNull
    Label beginTryTable(@NotNull final BlockType type, @NotNull final List<Catch> catches) {
        requireUsable();
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(catches, "catches");
        return openTryTable(type, catches, Form.BEGIN, "beginTryTable").label();
    }

    /**
     * Starts the else branch of the innermost begin-form conditional.
     */
    void elseBranch() {
        requireUsable();
        final Frame frame = this.frames.getLast();
        if (frame.form() == Form.FUNCTION) {
            throw instructionFailure("elseBranch() has no open if", "else", List.of());
        }
        if (frame.form() == Form.CALLBACK) {
            final String detail = "elseBranch() cannot add an else branch to " + frame.member()
                    + (frame.member().equals("tryTable") ? "" : "; pass it as the second callback");
            throw instructionFailure(detail, "else", List.of());
        }
        final String elseDescription = "the else branch of the if at offset " + frame.openOffset();
        ensureWritable("else", 1);
        this.checker.elseBranch(elseDescription);
        this.code.u8(0x05);
        this.frames.set(
                this.frames.size() - 1,
                new Frame(frame.label(), Form.BEGIN, frame.member(), elseDescription, frame.openOffset()));
    }

    /**
     * Emits an unconditional branch to one open label.
     *
     * @param target open body-owned target
     */
    void br(@NotNull final Label target) {
        requireUsable();
        final int depth = depth("br", target);
        ensureWritable("br", 1 + unsignedLength(depth));
        this.checker.branch(depth);
        this.code.u8(0x0C).u32(depth);
    }

    /**
     * Emits a conditional branch to one open label.
     *
     * @param target open body-owned target
     */
    void brIf(@NotNull final Label target) {
        requireUsable();
        final int depth = depth("br_if", target);
        final int offset = this.code.size();
        ensureWritable("br_if", 1 + unsignedLength(depth));
        this.checker.branchIf(depth);
        this.code.u8(0x0D).u32(depth);
        consumeBranchHint(offset);
    }

    /**
     * Emits {@code br_on_null} to one open label.
     *
     * @param target open body-owned target
     */
    void brOnNull(@NotNull final Label target) {
        requireUsable();
        requireFeature("br_on_null", WasmFeature.FUNCTION_REFERENCES);
        final int depth = depth("br_on_null", target);
        ensureWritable("br_on_null", 1 + unsignedLength(depth));
        this.checker.branchOnNull(depth);
        this.code.u8(0xD5).u32(depth);
    }

    /**
     * Emits {@code br_on_non_null} to one open label.
     *
     * @param target open body-owned target
     */
    void brOnNonNull(@NotNull final Label target) {
        requireUsable();
        requireFeature("br_on_non_null", WasmFeature.FUNCTION_REFERENCES);
        final int depth = depth("br_on_non_null", target);
        ensureWritable("br_on_non_null", 1 + unsignedLength(depth));
        this.checker.branchOnNonNull(depth);
        this.code.u8(0xD6).u32(depth);
    }

    /**
     * Emits a branch table after resolving every target atomically.
     *
     * @param targets non-default targets in encounter order
     * @param defaultTarget default target
     * @throws NullPointerException if an argument or target element is {@code null}
     */
    void brTable(@NotNull final List<Label> targets,
            @NotNull final Label defaultTarget) {
        requireUsable();
        Objects.requireNonNull(targets, "targets");
        Objects.requireNonNull(defaultTarget, "defaultTarget");
        final List<Label> targetCopy = new ArrayList<>(targets.size());
        for (int index = 0; index < targets.size(); index++) {
            targetCopy.add(Objects.requireNonNull(targets.get(index), "targets[" + index + "]"));
        }
        final int[] depths = new int[targetCopy.size()];
        int bytes = 1 + unsignedLength(targetCopy.size());
        for (int index = 0; index < targetCopy.size(); index++) {
            final Label target = Objects.requireNonNull(targetCopy.get(index), "targets[" + index + "]");
            depths[index] = depth("br_table", target);
            bytes += unsignedLength(depths[index]);
        }
        final int defaultDepth = depth("br_table", defaultTarget);
        bytes += unsignedLength(defaultDepth);
        ensureWritable("br_table", bytes);
        this.checker.branchTable(depths, defaultDepth);
        this.code.u8(0x0E).u32(depths.length);
        for (final int branchDepth : depths) {
            this.code.u32(branchDepth);
        }
        this.code.u32(defaultDepth);
    }

    /**
     * Emits a function return after checking the declared results.
     */
    void returnValue() {
        requireUsable();
        ensureWritable("return", 1);
        this.checker.returnValue();
        this.code.u8(0x0F);
    }

    /**
     * Emits a direct call after resolving its module index and stack signature.
     *
     * @param function module-owned function handle
     * @throws NullPointerException if {@code function} is {@code null}
     */
    void call(@NotNull final FuncHandle function) {
        requireUsable();
        Objects.requireNonNull(function, "function");
        final int index = this.context.functionIndex(function);
        ensureWritable("call", 1 + unsignedLength(index));
        this.checker.apply("call", function.type().params(), function.type().results());
        this.code.u8(0x10).u32(index);
    }

    /**
     * Emits an indirect call with the type index before the table index.
     *
     * @param table module-owned function-reference table
     * @param type module-owned function type
     * @throws NullPointerException if an argument is {@code null}
     */
    void callIndirect(@NotNull final TableHandle table,
            @NotNull final TypeHandle type) {
        requireUsable();
        Objects.requireNonNull(table, "table");
        Objects.requireNonNull(type, "type");
        final int tableIndex = this.context.tableIndex(table);
        final int typeIndex = this.context.typeIndex(type);
        final CompositeType composite = this.context.composite(type);
        if (!(composite instanceof final FuncType functionType)) {
            throw WasmBuildException.inBody(
                    "call_indirect needs a function type, but " + type + " is "
                            + compositeKindWithArticle(composite) + " type",
                    this.functionName,
                    this.code.size(),
                    this.lastMark);
        }
        if (!this.context.matches(table.type().element(), RefType.FUNCREF)) {
            throw WasmBuildException.inBody(
                    "call_indirect needs a table of function references, but " + table
                            + " has the element type " + table.type().element(),
                    this.functionName,
                    this.code.size(),
                    this.lastMark);
        }
        final NumType address = addressType(table.type().limits().address());
        final List<ValType> params = new ArrayList<>(functionType.params().size() + 1);
        params.addAll(functionType.params());
        params.add(address);
        ensureWritable("call_indirect", 1 + unsignedLength(typeIndex) + unsignedLength(tableIndex));
        this.checker.apply("call_indirect", params, functionType.results());
        this.code.u8(0x11).u32(typeIndex).u32(tableIndex);
    }

    /**
     * Emits a direct tail call after resolving its module index.
     *
     * @param function module-owned function handle
     * @throws NullPointerException if {@code function} is {@code null}
     */
    void returnCall(@NotNull final FuncHandle function) {
        requireUsable();
        Objects.requireNonNull(function, "function");
        requireFeature("return_call", WasmFeature.TAIL_CALL);
        final int index = this.context.functionIndex(function);
        ensureWritable("return_call", 1 + unsignedLength(index));
        this.checker.returnCall("return_call", function.type().params(), function.type().results());
        this.code.u8(0x12).u32(index);
    }

    /**
     * Emits an indirect tail call with the type index before the table index.
     *
     * @param table module-owned function-reference table
     * @param type module-owned function type
     * @throws NullPointerException if an argument is {@code null}
     */
    void returnCallIndirect(@NotNull final TableHandle table,
            @NotNull final TypeHandle type) {
        requireUsable();
        Objects.requireNonNull(table, "table");
        Objects.requireNonNull(type, "type");
        requireFeature("return_call_indirect", WasmFeature.TAIL_CALL);
        final int tableIndex = this.context.tableIndex(table);
        final int typeIndex = this.context.typeIndex(type);
        final CompositeType composite = this.context.composite(type);
        if (!(composite instanceof final FuncType functionType)) {
            throw WasmBuildException.inBody(
                    "return_call_indirect needs a function type, but " + type + " is "
                            + compositeKindWithArticle(composite) + " type",
                    this.functionName,
                    this.code.size(),
                    this.lastMark);
        }
        if (!this.context.matches(table.type().element(), RefType.FUNCREF)) {
            throw WasmBuildException.inBody(
                    "return_call_indirect needs a table of function references, but " + table
                            + " has the element type " + table.type().element(),
                    this.functionName,
                    this.code.size(),
                    this.lastMark);
        }
        final List<ValType> params = new ArrayList<>(functionType.params().size() + 1);
        params.addAll(functionType.params());
        params.add(addressType(table.type().limits().address()));
        ensureWritable("return_call_indirect", 1 + unsignedLength(typeIndex) + unsignedLength(tableIndex));
        this.checker.returnCall("return_call_indirect", params, functionType.results());
        this.code.u8(0x13).u32(typeIndex).u32(tableIndex);
    }

    /**
     * Emits a typed reference call.
     *
     * @param type module-owned function type
     * @throws NullPointerException if {@code type} is {@code null}
     */
    void callRef(@NotNull final TypeHandle type) {
        requireUsable();
        Objects.requireNonNull(type, "type");
        requireFeature("call_ref", WasmFeature.FUNCTION_REFERENCES);
        final int typeIndex = this.context.typeIndex(type);
        final CompositeType composite = this.context.composite(type);
        if (!(composite instanceof final FuncType functionType)) {
            throw WasmBuildException.inBody(
                    "call_ref needs a function type, but " + type + " is "
                            + compositeKindWithArticle(composite) + " type",
                    this.functionName,
                    this.code.size(),
                    this.lastMark);
        }
        final List<ValType> params = new ArrayList<>(functionType.params().size() + 1);
        params.addAll(functionType.params());
        params.add(new RefType(true, new HeapType.Indexed(type)));
        ensureWritable("call_ref", 1 + unsignedLength(typeIndex));
        this.checker.apply("call_ref", params, functionType.results());
        this.code.u8(0x14).u32(typeIndex);
    }

    /**
     * Emits a typed reference tail call.
     *
     * @param type module-owned function type
     * @throws NullPointerException if {@code type} is {@code null}
     */
    void returnCallRef(@NotNull final TypeHandle type) {
        requireUsable();
        Objects.requireNonNull(type, "type");
        requireFeature("return_call_ref", WasmFeature.TAIL_CALL);
        requireFeature("return_call_ref", WasmFeature.FUNCTION_REFERENCES);
        final int typeIndex = this.context.typeIndex(type);
        final CompositeType composite = this.context.composite(type);
        if (!(composite instanceof final FuncType functionType)) {
            throw WasmBuildException.inBody(
                    "return_call_ref needs a function type, but " + type + " is "
                            + compositeKindWithArticle(composite) + " type",
                    this.functionName,
                    this.code.size(),
                    this.lastMark);
        }
        final List<ValType> params = new ArrayList<>(functionType.params().size() + 1);
        params.addAll(functionType.params());
        params.add(new RefType(true, new HeapType.Indexed(type)));
        ensureWritable("return_call_ref", 1 + unsignedLength(typeIndex));
        this.checker.returnCall("return_call_ref", params, functionType.results());
        this.code.u8(0x15).u32(typeIndex);
    }

    /**
     * Emits {@code unreachable} and makes the current frame polymorphic.
     *
     * @throws WasmBuildException if the instruction limit is exceeded or another thread calls
     * @throws IllegalStateException if the encoder is closed or poisoned
     */
    void unreachable() {
        requireUsable();
        ensureWritable("unreachable", 1);
        this.checker.unreachable();
        this.code.u8(0x00);
    }

    /**
     * Emits {@code nop} without changing the operand stack.
     *
     * @throws WasmBuildException if the instruction limit is exceeded or another thread calls
     * @throws IllegalStateException if the encoder is closed or poisoned
     */
    void nop() {
        requireUsable();
        ensureWritable("nop", 1);
        this.code.u8(0x01);
    }

    /**
     * Emits {@code drop} after consuming one operand.
     *
     * @throws WasmBuildException if the operand is absent, the instruction limit is exceeded or another thread calls
     * @throws IllegalStateException if the encoder is closed or poisoned
     */
    void drop() {
        requireUsable();
        ensureWritable("drop", 1);
        this.checker.drop();
        this.code.u8(0x1A);
    }

    /**
     * Emits untyped {@code select} after validating numeric or vector operands.
     *
     * @throws WasmBuildException if operands do not match, the instruction limit is exceeded or another thread calls
     * @throws IllegalStateException if the encoder is closed or poisoned
     */
    void select() {
        requireUsable();
        ensureWritable("select", 1);
        this.checker.select();
        this.code.u8(0x1B);
    }

    /**
     * Emits typed {@code select} with one encoded result type.
     *
     * @param type selected value type
     * @throws NullPointerException if {@code type} is {@code null}
     * @throws WasmBuildException if the feature, type or operands are invalid, the instruction limit is exceeded or
     *         another thread calls
     * @throws IllegalStateException if the encoder is closed or poisoned
     */
    void select(@NotNull final ValType type) {
        requireUsable();
        Objects.requireNonNull(type, "type");
        requireFeature("select", WasmFeature.REFERENCE_TYPES);
        this.context.requireValType(type, "the type of select");
        final ByteSink encodedType = new ByteSink();
        this.context.encodeValType(encodedType, type);
        ensureWritable("select", 2 + encodedType.size());
        this.checker.select(type);
        this.code.u8(0x1C).u32(1).append(encodedType);
    }

    /**
     * Emits a local read after verifying body ownership and initialization.
     *
     * @param local body-owned local
     */
    void localGet(@NotNull final Local local) {
        requireUsable();
        final Local owned = requireLocal("local.get", local);
        ensureWritable("local.get", 1 + unsignedLength(owned.index()));
        this.checker.localGet(owned.index());
        this.code.u8(0x20).u32(owned.index());
    }

    /**
     * Emits a local assignment after verifying body ownership.
     *
     * @param local body-owned local
     */
    void localSet(@NotNull final Local local) {
        requireUsable();
        final Local owned = requireLocal("local.set", local);
        ensureWritable("local.set", 1 + unsignedLength(owned.index()));
        this.checker.localSet(owned.index());
        this.code.u8(0x21).u32(owned.index());
    }

    /**
     * Emits a local tee after verifying body ownership.
     *
     * @param local body-owned local
     */
    void localTee(@NotNull final Local local) {
        requireUsable();
        final Local owned = requireLocal("local.tee", local);
        ensureWritable("local.tee", 1 + unsignedLength(owned.index()));
        this.checker.localTee(owned.index());
        this.code.u8(0x22).u32(owned.index());
    }

    /**
     * Emits a global read after resolving its module index.
     *
     * @param global module-owned global
     * @throws NullPointerException if {@code global} is {@code null}
     */
    void globalGet(@NotNull final GlobalHandle global) {
        requireUsable();
        Objects.requireNonNull(global, "global");
        final int index = this.context.globalIndex(global);
        ensureWritable("global.get", 1 + unsignedLength(index));
        this.checker.apply("global.get", List.of(), List.of(global.type().type()));
        this.code.u8(0x23).u32(index);
    }

    /**
     * Emits an assignment to a mutable global.
     *
     * @param global module-owned mutable global
     * @throws NullPointerException if {@code global} is {@code null}
     */
    void globalSet(@NotNull final GlobalHandle global) {
        requireUsable();
        Objects.requireNonNull(global, "global");
        final int index = this.context.globalIndex(global);
        if (global.type().mutability() == Mutability.CONST) {
            throw WasmBuildException.inBody(
                    "global.set of the immutable " + global,
                    this.functionName,
                    this.code.size(),
                    this.lastMark);
        }
        ensureWritable("global.set", 1 + unsignedLength(index));
        this.checker.apply("global.set", List.of(global.type().type()), List.of());
        this.code.u8(0x24).u32(index);
    }

    /**
     * Emits a table read using the table's address and element types.
     *
     * @param table module-owned table
     * @throws NullPointerException if {@code table} is {@code null}
     */
    void tableGet(@NotNull final TableHandle table) {
        requireUsable();
        Objects.requireNonNull(table, "table");
        requireFeature("table.get", WasmFeature.REFERENCE_TYPES);
        final int index = this.context.tableIndex(table);
        final NumType address = addressType(table.type().limits().address());
        ensureWritable("table.get", 1 + unsignedLength(index));
        this.checker.apply("table.get", List.of(address), List.of(table.type().element()));
        this.code.u8(0x25).u32(index);
    }

    /**
     * Emits a table assignment using the table's address and element types.
     *
     * @param table module-owned table
     * @throws NullPointerException if {@code table} is {@code null}
     */
    void tableSet(@NotNull final TableHandle table) {
        requireUsable();
        Objects.requireNonNull(table, "table");
        requireFeature("table.set", WasmFeature.REFERENCE_TYPES);
        final int index = this.context.tableIndex(table);
        final NumType address = addressType(table.type().limits().address());
        ensureWritable("table.set", 1 + unsignedLength(index));
        this.checker.apply("table.set", List.of(address, table.type().element()), List.of());
        this.code.u8(0x26).u32(index);
    }

    /**
     * Emits a table-size query using the table's address width.
     *
     * @param table module-owned table
     * @throws NullPointerException if {@code table} is {@code null}
     */
    void tableSize(@NotNull final TableHandle table) {
        requireUsable();
        Objects.requireNonNull(table, "table");
        requireFeature("table.size", WasmFeature.REFERENCE_TYPES);
        final int index = this.context.tableIndex(table);
        final NumType address = addressType(table.type().limits().address());
        ensureWritable("table.size", 2 + unsignedLength(index));
        this.checker.apply("table.size", List.of(), List.of(address));
        this.code.u8(0xFC).u32(16).u32(index);
    }

    /**
     * Emits a table-growth operation using the table's element and address types.
     *
     * @param table module-owned table
     * @throws NullPointerException if {@code table} is {@code null}
     */
    void tableGrow(@NotNull final TableHandle table) {
        requireUsable();
        Objects.requireNonNull(table, "table");
        requireFeature("table.grow", WasmFeature.REFERENCE_TYPES);
        final int index = this.context.tableIndex(table);
        final NumType address = addressType(table.type().limits().address());
        ensureWritable("table.grow", 2 + unsignedLength(index));
        this.checker.apply(
                "table.grow",
                List.of(table.type().element(), address),
                List.of(address));
        this.code.u8(0xFC).u32(15).u32(index);
    }

    /**
     * Emits a table fill using the table's element and address types.
     *
     * @param table module-owned table
     * @throws NullPointerException if {@code table} is {@code null}
     */
    void tableFill(@NotNull final TableHandle table) {
        requireUsable();
        Objects.requireNonNull(table, "table");
        requireFeature("table.fill", WasmFeature.REFERENCE_TYPES);
        final int index = this.context.tableIndex(table);
        final NumType address = addressType(table.type().limits().address());
        ensureWritable("table.fill", 2 + unsignedLength(index));
        this.checker.apply(
                "table.fill",
                List.of(address, table.type().element(), address),
                List.of());
        this.code.u8(0xFC).u32(17).u32(index);
    }

    /**
     * Emits a checked table copy, with destination and source indices in binary order.
     *
     * @param destination destination table
     * @param source source table
     * @throws NullPointerException if an argument is {@code null}
     */
    void tableCopy(@NotNull final TableHandle destination,
            @NotNull final TableHandle source) {
        requireUsable();
        Objects.requireNonNull(destination, "destination");
        Objects.requireNonNull(source, "source");
        requireFeature("table.copy", WasmFeature.BULK_MEMORY);
        final int destinationIndex = this.context.tableIndex(destination);
        final int sourceIndex = this.context.tableIndex(source);
        if (!this.context.matches(source.type().element(), destination.type().element())) {
            throw WasmBuildException.inBody(
                    "table.copy cannot copy " + source + " with element type " + source.type().element()
                            + " into " + destination + " with element type " + destination.type().element(),
                    this.functionName,
                    this.code.size(),
                    this.lastMark);
        }
        final NumType destinationAddress = addressType(destination.type().limits().address());
        final NumType sourceAddress = addressType(source.type().limits().address());
        final NumType countAddress = minimumAddress(destinationAddress, sourceAddress);
        ensureWritable("table.copy", 2 + unsignedLength(destinationIndex) + unsignedLength(sourceIndex));
        this.checker.apply(
                "table.copy",
                List.of(destinationAddress, sourceAddress, countAddress),
                List.of());
        this.code.u8(0xFC).u32(14).u32(destinationIndex).u32(sourceIndex);
    }

    /**
     * Emits table initialization from a compatible element segment.
     *
     * @param table destination table
     * @param segment source element segment
     * @throws NullPointerException if an argument is {@code null}
     */
    void tableInit(@NotNull final TableHandle table,
            @NotNull final ElemHandle segment) {
        requireUsable();
        Objects.requireNonNull(table, "table");
        Objects.requireNonNull(segment, "segment");
        requireFeature("table.init", WasmFeature.BULK_MEMORY);
        final int tableIndex = this.context.tableIndex(table);
        final int segmentIndex = this.context.elemIndex(segment);
        final RefType segmentType = this.context.elementType(segment);
        if (!this.context.matches(segmentType, table.type().element())) {
            throw WasmBuildException.inBody(
                    "table.init cannot copy element segment " + DebugNames.render(segment.debugName())
                            + " of type " + segmentType + " into " + table + " with element type "
                            + table.type().element(),
                    this.functionName,
                    this.code.size(),
                    this.lastMark);
        }
        final NumType address = addressType(table.type().limits().address());
        ensureWritable("table.init", 2 + unsignedLength(segmentIndex) + unsignedLength(tableIndex));
        this.checker.apply(
                "table.init",
                List.of(address, NumType.I32, NumType.I32),
                List.of());
        this.code.u8(0xFC).u32(12).u32(segmentIndex).u32(tableIndex);
    }

    /**
     * Emits an element-segment discard.
     *
     * @param segment module-owned element segment
     * @throws NullPointerException if {@code segment} is {@code null}
     */
    void elemDrop(@NotNull final ElemHandle segment) {
        requireUsable();
        Objects.requireNonNull(segment, "segment");
        requireFeature("elem.drop", WasmFeature.BULK_MEMORY);
        final int index = this.context.elemIndex(segment);
        ensureWritable("elem.drop", 2 + unsignedLength(index));
        this.checker.apply("elem.drop", List.of(), List.of());
        this.code.u8(0xFC).u32(13).u32(index);
    }

    /**
     * Emits one scalar memory load or store and its checked memory argument.
     *
     * @param operation scalar memory operation
     * @param memory module-owned memory
     * @param memArg alignment and offset
     * @throws NullPointerException if an argument is {@code null}
     */
    void memory(@NotNull final MemoryOp operation,
            @NotNull final MemoryHandle memory,
            @NotNull final MemArg memArg) {
        requireUsable();
        Objects.requireNonNull(operation, "operation");
        Objects.requireNonNull(memory, "memory");
        Objects.requireNonNull(memArg, "memArg");
        final int memoryIndex = this.context.memoryIndex(memory);
        validateMemArg(operation.watName(), operation.naturalAlign(), memory, memArg);
        final ByteSink encoded = encodeMemArg(memoryIndex, memArg);
        final NumType address = addressType(memory.type().limits().address());
        final List<ValType> params = operation.isLoad()
                ? List.of(address)
                : List.of(address, operation.valueType());
        final List<ValType> results = operation.isLoad()
                ? List.of(operation.valueType())
                : List.of();
        ensureWritable(operation.watName(), 1 + encoded.size());
        this.checker.apply(operation.watName(), params, results);
        this.code.u8(operation.code()).append(encoded);
    }

    /**
     * Emits a memory-size query using the memory's address width.
     *
     * @param memory module-owned memory
     * @throws NullPointerException if {@code memory} is {@code null}
     */
    void memorySize(@NotNull final MemoryHandle memory) {
        requireUsable();
        Objects.requireNonNull(memory, "memory");
        final int index = this.context.memoryIndex(memory);
        final NumType address = addressType(memory.type().limits().address());
        ensureWritable("memory.size", 1 + unsignedLength(index));
        this.checker.apply("memory.size", List.of(), List.of(address));
        this.code.u8(0x3F).u32(index);
    }

    /**
     * Emits memory growth using the memory's address width.
     *
     * @param memory module-owned memory
     * @throws NullPointerException if {@code memory} is {@code null}
     */
    void memoryGrow(@NotNull final MemoryHandle memory) {
        requireUsable();
        Objects.requireNonNull(memory, "memory");
        final int index = this.context.memoryIndex(memory);
        final NumType address = addressType(memory.type().limits().address());
        ensureWritable("memory.grow", 1 + unsignedLength(index));
        this.checker.apply("memory.grow", List.of(address), List.of(address));
        this.code.u8(0x40).u32(index);
    }

    /**
     * Emits a checked cross-memory copy.
     *
     * @param destination destination memory
     * @param source source memory
     * @throws NullPointerException if an argument is {@code null}
     */
    void memoryCopy(@NotNull final MemoryHandle destination,
            @NotNull final MemoryHandle source) {
        requireUsable();
        Objects.requireNonNull(destination, "destination");
        Objects.requireNonNull(source, "source");
        requireEitherBulkFeature("memory.copy");
        final int destinationIndex = this.context.memoryIndex(destination);
        final int sourceIndex = this.context.memoryIndex(source);
        final NumType destinationAddress = addressType(destination.type().limits().address());
        final NumType sourceAddress = addressType(source.type().limits().address());
        final NumType countAddress = minimumAddress(destinationAddress, sourceAddress);
        ensureWritable("memory.copy", 2 + unsignedLength(destinationIndex) + unsignedLength(sourceIndex));
        this.checker.apply(
                "memory.copy",
                List.of(destinationAddress, sourceAddress, countAddress),
                List.of());
        this.code.u8(0xFC).u32(10).u32(destinationIndex).u32(sourceIndex);
    }

    /**
     * Emits a memory fill using the memory's address width.
     *
     * @param memory module-owned memory
     * @throws NullPointerException if {@code memory} is {@code null}
     */
    void memoryFill(@NotNull final MemoryHandle memory) {
        requireUsable();
        Objects.requireNonNull(memory, "memory");
        requireEitherBulkFeature("memory.fill");
        final int index = this.context.memoryIndex(memory);
        final NumType address = addressType(memory.type().limits().address());
        ensureWritable("memory.fill", 2 + unsignedLength(index));
        this.checker.apply(
                "memory.fill",
                List.of(address, NumType.I32, address),
                List.of());
        this.code.u8(0xFC).u32(11).u32(index);
    }

    /**
     * Emits memory initialization and records use of the data index space.
     *
     * @param memory destination memory
     * @param segment source data segment
     * @throws NullPointerException if an argument is {@code null}
     */
    void memoryInit(@NotNull final MemoryHandle memory,
            @NotNull final DataHandle segment) {
        requireUsable();
        Objects.requireNonNull(memory, "memory");
        Objects.requireNonNull(segment, "segment");
        requireFeature("memory.init", WasmFeature.BULK_MEMORY);
        final int memoryIndex = this.context.memoryIndex(memory);
        final int segmentIndex = this.context.dataIndex(segment);
        final NumType address = addressType(memory.type().limits().address());
        ensureWritable("memory.init", 2 + unsignedLength(segmentIndex) + unsignedLength(memoryIndex));
        this.checker.apply(
                "memory.init",
                List.of(address, NumType.I32, NumType.I32),
                List.of());
        this.code.u8(0xFC).u32(8).u32(segmentIndex).u32(memoryIndex);
        this.context.recordDataIndexUse();
    }

    /**
     * Emits a data-segment discard and records use of the data index space.
     *
     * @param segment module-owned data segment
     * @throws NullPointerException if {@code segment} is {@code null}
     */
    void dataDrop(@NotNull final DataHandle segment) {
        requireUsable();
        Objects.requireNonNull(segment, "segment");
        requireFeature("data.drop", WasmFeature.BULK_MEMORY);
        final int index = this.context.dataIndex(segment);
        ensureWritable("data.drop", 2 + unsignedLength(index));
        this.checker.apply("data.drop", List.of(), List.of());
        this.code.u8(0xFC).u32(9).u32(index);
        this.context.recordDataIndexUse();
    }

    /**
     * Emits a vector constant from two raw little-endian halves.
     *
     * @param low raw low 64 bits
     * @param high raw high 64 bits
     */
    void v128Const(final long low, final long high) {
        requireUsable();
        requireFeature("v128.const", WasmFeature.SIMD);
        ensureWritable("v128.const", 18);
        this.checker.apply("v128.const", List.of(), List.of(VecType.V128));
        this.code.u8(0xFD).u32(12).f64Bits(low).f64Bits(high);
    }

    /**
     * Emits a SIMD operation with no immediate.
     *
     * @param operation SIMD operation descriptor
     * @throws NullPointerException if {@code operation} is {@code null}
     */
    void simd(@NotNull final SimdOp operation) {
        requireUsable();
        Objects.requireNonNull(operation, "operation");
        requireImmediate(operation, SimdOp.Immediate.NONE, "simd");
        requireSimdFeatures(operation);
        ensureWritable(operation.watName(), 1 + unsignedLength(operation.code()));
        this.checker.apply(
                operation.watName(), operation.signature().params(), operation.signature().results());
        this.code.u8(0xFD).u32(operation.code());
    }

    /**
     * Emits a SIMD lane operation with one checked lane byte.
     *
     * @param operation SIMD lane operation
     * @param lane lane index
     * @throws NullPointerException if {@code operation} is {@code null}
     */
    void simdLane(@NotNull final SimdOp operation, final int lane) {
        requireUsable();
        Objects.requireNonNull(operation, "operation");
        requireImmediate(operation, SimdOp.Immediate.LANE, "simdLane");
        requireLane(operation, lane);
        requireSimdFeatures(operation);
        ensureWritable(operation.watName(), 2 + unsignedLength(operation.code()));
        this.checker.apply(
                operation.watName(), operation.signature().params(), operation.signature().results());
        this.code.u8(0xFD).u32(operation.code()).u8(lane);
    }

    /**
     * Emits the fixed-width shuffle operation after copying and checking its lanes.
     *
     * @param lanes sixteen lane bytes
     * @throws NullPointerException if {@code lanes} is {@code null}
     * @throws IllegalArgumentException if the array length or a lane index is invalid
     */
    void simdShuffle(@NotNull final byte @NotNull [] lanes) {
        requireUsable();
        Objects.requireNonNull(lanes, "lanes");
        final byte[] laneCopy = lanes.clone();
        if (laneCopy.length != 16) {
            throw new IllegalArgumentException(
                    "i8x16.shuffle needs 16 lane indices, but " + laneCopy.length + " were given");
        }
        for (int index = 0; index < laneCopy.length; index++) {
            final int lane = laneCopy[index] & 0xFF;
            if (lane >= 32) {
                throw new IllegalArgumentException(
                        "i8x16.shuffle lane index " + lane + " at position " + index + " must be below 32");
            }
        }
        requireFeature("i8x16.shuffle", WasmFeature.SIMD);
        ensureWritable("i8x16.shuffle", 18);
        this.checker.apply(
                "i8x16.shuffle",
                List.of(VecType.V128, VecType.V128),
                List.of(VecType.V128));
        this.code.u8(0xFD).u32(13);
        for (final byte lane : laneCopy) {
            this.code.u8(lane & 0xFF);
        }
    }

    /**
     * Emits a SIMD memory operation with a checked memory argument.
     *
     * @param operation SIMD memory operation
     * @param memory module-owned memory
     * @param memArg alignment and offset
     * @throws NullPointerException if an argument is {@code null}
     */
    void simdMemory(@NotNull final SimdOp operation,
            @NotNull final MemoryHandle memory,
            @NotNull final MemArg memArg) {
        requireUsable();
        Objects.requireNonNull(operation, "operation");
        Objects.requireNonNull(memory, "memory");
        Objects.requireNonNull(memArg, "memArg");
        requireImmediate(operation, SimdOp.Immediate.MEMORY, "simdMemory");
        requireSimdFeatures(operation);
        final int memoryIndex = this.context.memoryIndex(memory);
        validateMemArg(operation.watName(), operation.naturalAlign(), memory, memArg);
        final ByteSink encoded = encodeMemArg(memoryIndex, memArg);
        final List<ValType> params = withAddress(
                addressType(memory.type().limits().address()), operation.signature().params());
        ensureWritable(operation.watName(), 1 + unsignedLength(operation.code()) + encoded.size());
        this.checker.apply(operation.watName(), params, operation.signature().results());
        this.code.u8(0xFD).u32(operation.code()).append(encoded);
    }

    /**
     * Emits a SIMD memory-lane operation with checked memory and lane immediates.
     *
     * @param operation SIMD memory-lane operation
     * @param memory module-owned memory
     * @param memArg alignment and offset
     * @param lane lane index
     * @throws NullPointerException if an argument is {@code null}
     */
    void simdMemoryLane(@NotNull final SimdOp operation,
            @NotNull final MemoryHandle memory,
            @NotNull final MemArg memArg,
            final int lane) {
        requireUsable();
        Objects.requireNonNull(operation, "operation");
        Objects.requireNonNull(memory, "memory");
        Objects.requireNonNull(memArg, "memArg");
        requireImmediate(operation, SimdOp.Immediate.MEMORY_LANE, "simdMemoryLane");
        requireLane(operation, lane);
        requireSimdFeatures(operation);
        final int memoryIndex = this.context.memoryIndex(memory);
        validateMemArg(operation.watName(), operation.naturalAlign(), memory, memArg);
        final ByteSink encoded = encodeMemArg(memoryIndex, memArg);
        final List<ValType> params = withAddress(
                addressType(memory.type().limits().address()), operation.signature().params());
        ensureWritable(operation.watName(), 2 + unsignedLength(operation.code()) + encoded.size());
        this.checker.apply(operation.watName(), params, operation.signature().results());
        this.code.u8(0xFD).u32(operation.code()).append(encoded).u8(lane);
    }

    /**
     * Emits a null reference of one checked heap type.
     *
     * @param type heap type of the null reference
     * @throws NullPointerException if {@code type} is {@code null}
     */
    void refNull(@NotNull final HeapType type) {
        requireUsable();
        Objects.requireNonNull(type, "type");
        this.context.requireHeapType(type, "ref.null");
        final ByteSink encodedType = new ByteSink();
        this.context.encodeHeapType(encodedType, type);
        ensureWritable("ref.null", 1 + encodedType.size());
        this.checker.apply("ref.null", List.of(), List.of(new RefType(true, type)));
        this.code.u8(0xD0).append(encodedType);
    }

    /**
     * Emits the reference null-test operation.
     */
    void refIsNull() {
        requireUsable();
        requireFeature("ref.is_null", WasmFeature.REFERENCE_TYPES);
        ensureWritable("ref.is_null", 1);
        this.checker.refIsNull();
        this.code.u8(0xD1);
    }

    /**
     * Emits a typed function reference and records its automatic declaration.
     *
     * @param function module-owned function
     * @throws NullPointerException if {@code function} is {@code null}
     */
    void refFunc(@NotNull final FuncHandle function) {
        requireUsable();
        Objects.requireNonNull(function, "function");
        requireFeature("ref.func", WasmFeature.REFERENCE_TYPES);
        final int index = this.context.functionIndex(function);
        final TypeHandle type = this.context.functionTypeHandle(function);
        ensureWritable("ref.func", 1 + unsignedLength(index));
        this.checker.apply(
                "ref.func",
                List.of(),
                List.of(new RefType(false, new HeapType.Indexed(type))));
        this.code.u8(0xD2).u32(index);
        this.context.declareBodyReference(function);
    }

    /**
     * Emits {@code ref.as_non_null} after checking its reference operand.
     */
    void refAsNonNull() {
        requireUsable();
        requireFeature("ref.as_non_null", WasmFeature.FUNCTION_REFERENCES);
        ensureWritable("ref.as_non_null", 1);
        this.checker.refAsNonNull();
        this.code.u8(0xD4);
    }

    /**
     * Emits {@code ref.eq} after checking two equality references.
     */
    void refEq() {
        requireUsable();
        requireFeature("ref.eq", WasmFeature.GC);
        ensureWritable("ref.eq", 1);
        this.checker.apply("ref.eq", List.of(RefType.EQREF, RefType.EQREF), List.of(NumType.I32));
        this.code.u8(0xD3);
    }

    /**
     * Emits {@code struct.new} for one committed structure type.
     *
     * @param type structure type handle
     * @throws NullPointerException if a reference argument is {@code null}
     */
    void structNew(@NotNull final TypeHandle type) {
        requireUsable();
        Objects.requireNonNull(type, "type");
        requireFeature("struct.new", WasmFeature.GC);
        final int index = this.context.typeIndex(type);
        final StructType structure = requireStruct("struct.new", type);
        final List<ValType> fields = new ArrayList<>(structure.fields().size());
        for (final FieldType field : structure.fields()) {
            fields.add(TypeRegistry.unpack(field.storage()));
        }
        ensureWritable("struct.new", 2 + unsignedLength(index));
        this.checker.apply("struct.new", fields, List.of(ref(type, false)));
        this.code.u8(0xFB).u32(0).u32(index);
    }

    /**
     * Emits {@code struct.new_default} after checking every field for a default value.
     *
     * @param type structure type handle
     * @throws NullPointerException if a reference argument is {@code null}
     */
    void structNewDefault(@NotNull final TypeHandle type) {
        requireUsable();
        Objects.requireNonNull(type, "type");
        requireFeature("struct.new_default", WasmFeature.GC);
        final int index = this.context.typeIndex(type);
        final StructType structure = requireStruct("struct.new_default", type);
        for (int fieldIndex = 0; fieldIndex < structure.fields().size(); fieldIndex++) {
            final StorageType storage = structure.fields().get(fieldIndex).storage();
            if (!TypeRegistry.isDefaultable(storage)) {
                throw instructionFailure(
                        "struct.new_default requires defaultable fields, but field " + fieldIndex + " of " + type
                                + " has the type " + storage,
                        "struct.new_default",
                        List.of());
            }
        }
        ensureWritable("struct.new_default", 2 + unsignedLength(index));
        this.checker.apply("struct.new_default", List.of(), List.of(ref(type, false)));
        this.code.u8(0xFB).u32(1).u32(index);
    }

    /**
     * Emits {@code struct.get} for one unpacked field.
     *
     * @param type structure type handle
     * @param field zero-based field index
     * @throws NullPointerException if a reference argument is {@code null}
     */
    void structGet(@NotNull final TypeHandle type, final int field) {
        requireUsable();
        Objects.requireNonNull(type, "type");
        requireNonNegative(field, "field");
        requireFeature("struct.get", WasmFeature.GC);
        final int index = this.context.typeIndex(type);
        final FieldType fieldType = requireField("struct.get", type, requireStruct("struct.get", type), field);
        if (fieldType.storage() instanceof StorageType.Packed) {
            throw instructionFailure(
                    "struct.get cannot read the packed field " + field + " of " + type
                            + "; use the signed overload",
                    "struct.get",
                    List.of());
        }
        ensureWritable("struct.get", 2 + unsignedLength(index) + unsignedLength(field));
        this.checker.apply(
                "struct.get", List.of(ref(type, true)), List.of(TypeRegistry.unpack(fieldType.storage())));
        this.code.u8(0xFB).u32(2).u32(index).u32(field);
    }

    /**
     * Emits {@code struct.get_s} or {@code struct.get_u} for one packed field.
     *
     * @param type structure type handle
     * @param field zero-based field index
     * @param signed whether the packed value is sign-extended
     * @throws NullPointerException if a reference argument is {@code null}
     */
    void structGet(@NotNull final TypeHandle type, final int field, final boolean signed) {
        requireUsable();
        Objects.requireNonNull(type, "type");
        requireNonNegative(field, "field");
        final String wat = signed ? "struct.get_s" : "struct.get_u";
        requireFeature(wat, WasmFeature.GC);
        final int index = this.context.typeIndex(type);
        final FieldType fieldType = requireField(wat, type, requireStruct(wat, type), field);
        if (!(fieldType.storage() instanceof StorageType.Packed)) {
            throw instructionFailure(
                    wat + " requires a packed field, but field " + field + " of " + type + " has the type "
                            + fieldType.storage(),
                    wat,
                    List.of());
        }
        ensureWritable(wat, 2 + unsignedLength(index) + unsignedLength(field));
        this.checker.apply(wat, List.of(ref(type, true)), List.of(NumType.I32));
        this.code.u8(0xFB).u32(signed ? 3 : 4).u32(index).u32(field);
    }

    /**
     * Emits {@code struct.set} for one mutable field.
     *
     * @param type structure type handle
     * @param field zero-based field index
     * @throws NullPointerException if a reference argument is {@code null}
     */
    void structSet(@NotNull final TypeHandle type, final int field) {
        requireUsable();
        Objects.requireNonNull(type, "type");
        requireNonNegative(field, "field");
        requireFeature("struct.set", WasmFeature.GC);
        final int index = this.context.typeIndex(type);
        final FieldType fieldType = requireField("struct.set", type, requireStruct("struct.set", type), field);
        if (fieldType.mutability() != Mutability.VAR) {
            throw instructionFailure(
                    "struct.set requires a mutable field, but field " + field + " of " + type + " is immutable",
                    "struct.set",
                    List.of());
        }
        ensureWritable("struct.set", 2 + unsignedLength(index) + unsignedLength(field));
        this.checker.apply(
                "struct.set", List.of(ref(type, true), TypeRegistry.unpack(fieldType.storage())), List.of());
        this.code.u8(0xFB).u32(5).u32(index).u32(field);
    }

    /**
     * Emits {@code array.new} for one committed array type.
     *
     * @param type array type handle
     * @throws NullPointerException if a reference argument is {@code null}
     */
    void arrayNew(@NotNull final TypeHandle type) {
        requireUsable();
        Objects.requireNonNull(type, "type");
        requireFeature("array.new", WasmFeature.GC);
        final int index = this.context.typeIndex(type);
        final ArrayType array = requireArray("array.new", type);
        ensureWritable("array.new", 2 + unsignedLength(index));
        this.checker.apply(
                "array.new", List.of(TypeRegistry.unpack(array.element().storage()), NumType.I32),
                List.of(ref(type, false)));
        this.code.u8(0xFB).u32(6).u32(index);
    }

    /**
     * Emits {@code array.new_default} after checking the element for a default value.
     *
     * @param type array type handle
     * @throws NullPointerException if a reference argument is {@code null}
     */
    void arrayNewDefault(@NotNull final TypeHandle type) {
        requireUsable();
        Objects.requireNonNull(type, "type");
        requireFeature("array.new_default", WasmFeature.GC);
        final int index = this.context.typeIndex(type);
        final ArrayType array = requireArray("array.new_default", type);
        if (!TypeRegistry.isDefaultable(array.element().storage())) {
            throw instructionFailure(
                    "array.new_default requires a defaultable element, but the element of " + type + " has the type "
                            + array.element().storage(),
                    "array.new_default",
                    List.of());
        }
        ensureWritable("array.new_default", 2 + unsignedLength(index));
        this.checker.apply("array.new_default", List.of(NumType.I32), List.of(ref(type, false)));
        this.code.u8(0xFB).u32(7).u32(index);
    }

    /**
     * Emits {@code array.new_fixed} without allocating in proportion to its immediate count.
     *
     * @param type array type handle
     * @param count number of element operands
     * @throws NullPointerException if a reference argument is {@code null}
     */
    void arrayNewFixed(@NotNull final TypeHandle type, final int count) {
        requireUsable();
        Objects.requireNonNull(type, "type");
        requireNonNegative(count, "count");
        requireFeature("array.new_fixed", WasmFeature.GC);
        final int index = this.context.typeIndex(type);
        final ArrayType array = requireArray("array.new_fixed", type);
        ensureWritable("array.new_fixed", 2 + unsignedLength(index) + unsignedLength(count));
        this.checker.applyRepeated(
                "array.new_fixed", TypeRegistry.unpack(array.element().storage()), count, ref(type, false));
        this.code.u8(0xFB).u32(8).u32(index).u32(count);
        this.maxArrayNewFixed = Math.max(this.maxArrayNewFixed, count);
    }

    /**
     * Emits {@code array.new_data} and records the module's data-index use.
     *
     * @param type array type handle
     * @param data data segment handle
     * @throws NullPointerException if a reference argument is {@code null}
     */
    void arrayNewData(@NotNull final TypeHandle type, @NotNull final DataHandle data) {
        requireUsable();
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(data, "data");
        requireFeature("array.new_data", WasmFeature.GC);
        final int typeIndex = this.context.typeIndex(type);
        final int dataIndex = this.context.dataIndex(data);
        final ArrayType array = requireArray("array.new_data", type);
        requireNumericStorage("array.new_data", type, array.element().storage());
        ensureWritable("array.new_data", 2 + unsignedLength(typeIndex) + unsignedLength(dataIndex));
        this.checker.apply("array.new_data", List.of(NumType.I32, NumType.I32), List.of(ref(type, false)));
        this.code.u8(0xFB).u32(9).u32(typeIndex).u32(dataIndex);
        this.context.recordDataIndexUse();
    }

    /**
     * Emits {@code array.new_elem} after checking the segment's reference type.
     *
     * @param type array type handle
     * @param element element segment handle
     * @throws NullPointerException if a reference argument is {@code null}
     */
    void arrayNewElem(@NotNull final TypeHandle type, @NotNull final ElemHandle element) {
        requireUsable();
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(element, "element");
        requireFeature("array.new_elem", WasmFeature.GC);
        final int typeIndex = this.context.typeIndex(type);
        final int elementIndex = this.context.elemIndex(element);
        final ArrayType array = requireArray("array.new_elem", type);
        final RefType target = requireReferenceStorage("array.new_elem", type, array.element().storage());
        final RefType source = this.context.elementType(element);
        if (!this.context.matches(source, target)) {
            throw instructionFailure(
                    "array.new_elem cannot copy element segment " + element + " of type " + source + " into " + type
                            + " with element type " + array.element().storage(),
                    "array.new_elem",
                    List.of());
        }
        ensureWritable("array.new_elem", 2 + unsignedLength(typeIndex) + unsignedLength(elementIndex));
        this.checker.apply("array.new_elem", List.of(NumType.I32, NumType.I32), List.of(ref(type, false)));
        this.code.u8(0xFB).u32(10).u32(typeIndex).u32(elementIndex);
    }

    /**
     * Emits {@code array.get} for one unpacked element.
     *
     * @param type array type handle
     * @throws NullPointerException if a reference argument is {@code null}
     */
    void arrayGet(@NotNull final TypeHandle type) {
        requireUsable();
        Objects.requireNonNull(type, "type");
        requireFeature("array.get", WasmFeature.GC);
        final int index = this.context.typeIndex(type);
        final ArrayType array = requireArray("array.get", type);
        if (array.element().storage() instanceof StorageType.Packed) {
            throw instructionFailure(
                    "array.get cannot read the packed element of " + type + "; use the signed overload",
                    "array.get",
                    List.of());
        }
        ensureWritable("array.get", 2 + unsignedLength(index));
        this.checker.apply(
                "array.get", List.of(ref(type, true), NumType.I32),
                List.of(TypeRegistry.unpack(array.element().storage())));
        this.code.u8(0xFB).u32(11).u32(index);
    }

    /**
     * Emits {@code array.get_s} or {@code array.get_u} for one packed element.
     *
     * @param type array type handle
     * @param signed whether the packed value is sign-extended
     * @throws NullPointerException if a reference argument is {@code null}
     */
    void arrayGet(@NotNull final TypeHandle type, final boolean signed) {
        requireUsable();
        Objects.requireNonNull(type, "type");
        final String wat = signed ? "array.get_s" : "array.get_u";
        requireFeature(wat, WasmFeature.GC);
        final int index = this.context.typeIndex(type);
        final ArrayType array = requireArray(wat, type);
        if (!(array.element().storage() instanceof StorageType.Packed)) {
            throw instructionFailure(
                    wat + " requires a packed element, but the element of " + type + " has the type "
                            + array.element().storage(),
                    wat,
                    List.of());
        }
        ensureWritable(wat, 2 + unsignedLength(index));
        this.checker.apply(wat, List.of(ref(type, true), NumType.I32), List.of(NumType.I32));
        this.code.u8(0xFB).u32(signed ? 12 : 13).u32(index);
    }

    /**
     * Emits {@code array.set} for one mutable array.
     *
     * @param type array type handle
     * @throws NullPointerException if a reference argument is {@code null}
     */
    void arraySet(@NotNull final TypeHandle type) {
        requireUsable();
        Objects.requireNonNull(type, "type");
        requireFeature("array.set", WasmFeature.GC);
        final int index = this.context.typeIndex(type);
        final ArrayType array = requireMutableArray("array.set", type);
        ensureWritable("array.set", 2 + unsignedLength(index));
        this.checker.apply(
                "array.set",
                List.of(ref(type, true), NumType.I32, TypeRegistry.unpack(array.element().storage())),
                List.of());
        this.code.u8(0xFB).u32(14).u32(index);
    }

    /**
     * Emits {@code array.len} for any nullable array reference.
     */
    void arrayLen() {
        requireUsable();
        requireFeature("array.len", WasmFeature.GC);
        ensureWritable("array.len", 2);
        this.checker.apply("array.len", List.of(RefType.ARRAYREF), List.of(NumType.I32));
        this.code.u8(0xFB).u32(15);
    }

    /**
     * Emits {@code array.fill} for one mutable array.
     *
     * @param type array type handle
     * @throws NullPointerException if a reference argument is {@code null}
     */
    void arrayFill(@NotNull final TypeHandle type) {
        requireUsable();
        Objects.requireNonNull(type, "type");
        requireFeature("array.fill", WasmFeature.GC);
        final int index = this.context.typeIndex(type);
        final ArrayType array = requireMutableArray("array.fill", type);
        ensureWritable("array.fill", 2 + unsignedLength(index));
        this.checker.apply(
                "array.fill",
                List.of(ref(type, true), NumType.I32, TypeRegistry.unpack(array.element().storage()), NumType.I32),
                List.of());
        this.code.u8(0xFB).u32(16).u32(index);
    }

    /**
     * Emits {@code array.copy} after checking destination mutability and element covariance.
     *
     * @param destination destination array type handle
     * @param source source array type handle
     * @throws NullPointerException if a reference argument is {@code null}
     */
    void arrayCopy(@NotNull final TypeHandle destination, @NotNull final TypeHandle source) {
        requireUsable();
        Objects.requireNonNull(destination, "destination");
        Objects.requireNonNull(source, "source");
        requireFeature("array.copy", WasmFeature.GC);
        final int destinationIndex = this.context.typeIndex(destination);
        final int sourceIndex = this.context.typeIndex(source);
        final ArrayType destinationArray = requireMutableArray("array.copy", destination);
        final ArrayType sourceArray = requireArray("array.copy", source);
        if (!storageMatches(sourceArray.element().storage(), destinationArray.element().storage())) {
            throw instructionFailure(
                    "array.copy cannot copy elements of " + source + " with element type "
                            + sourceArray.element().storage() + " into " + destination + " with element type "
                            + destinationArray.element().storage(),
                    "array.copy",
                    List.of());
        }
        ensureWritable(
                "array.copy", 2 + unsignedLength(destinationIndex) + unsignedLength(sourceIndex));
        this.checker.apply(
                "array.copy",
                List.of(ref(destination, true), NumType.I32, ref(source, true), NumType.I32, NumType.I32),
                List.of());
        this.code.u8(0xFB).u32(17).u32(destinationIndex).u32(sourceIndex);
    }

    /**
     * Emits {@code array.init_data} and records the module's data-index use.
     *
     * @param type destination array type handle
     * @param data source data segment handle
     * @throws NullPointerException if a reference argument is {@code null}
     */
    void arrayInitData(@NotNull final TypeHandle type, @NotNull final DataHandle data) {
        requireUsable();
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(data, "data");
        requireFeature("array.init_data", WasmFeature.GC);
        final int typeIndex = this.context.typeIndex(type);
        final int dataIndex = this.context.dataIndex(data);
        final ArrayType array = requireMutableArray("array.init_data", type);
        requireNumericStorage("array.init_data", type, array.element().storage());
        ensureWritable("array.init_data", 2 + unsignedLength(typeIndex) + unsignedLength(dataIndex));
        this.checker.apply(
                "array.init_data", List.of(ref(type, true), NumType.I32, NumType.I32, NumType.I32), List.of());
        this.code.u8(0xFB).u32(18).u32(typeIndex).u32(dataIndex);
        this.context.recordDataIndexUse();
    }

    /**
     * Emits {@code array.init_elem} after checking the segment's reference type.
     *
     * @param type destination array type handle
     * @param element source element segment handle
     * @throws NullPointerException if a reference argument is {@code null}
     */
    void arrayInitElem(@NotNull final TypeHandle type, @NotNull final ElemHandle element) {
        requireUsable();
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(element, "element");
        requireFeature("array.init_elem", WasmFeature.GC);
        final int typeIndex = this.context.typeIndex(type);
        final int elementIndex = this.context.elemIndex(element);
        final ArrayType array = requireMutableArray("array.init_elem", type);
        final RefType target = requireReferenceStorage("array.init_elem", type, array.element().storage());
        final RefType source = this.context.elementType(element);
        if (!this.context.matches(source, target)) {
            throw instructionFailure(
                    "array.init_elem cannot copy element segment " + element + " of type " + source + " into " + type
                            + " with element type " + array.element().storage(),
                    "array.init_elem",
                    List.of());
        }
        ensureWritable("array.init_elem", 2 + unsignedLength(typeIndex) + unsignedLength(elementIndex));
        this.checker.apply(
                "array.init_elem", List.of(ref(type, true), NumType.I32, NumType.I32, NumType.I32), List.of());
        this.code.u8(0xFB).u32(19).u32(typeIndex).u32(elementIndex);
    }

    /**
     * Emits {@code ref.test} after resolving its hierarchy root and heap-type immediate.
     *
     * @param type target reference type
     * @throws NullPointerException if a reference argument is {@code null}
     */
    void refTest(@NotNull final RefType type) {
        requireUsable();
        Objects.requireNonNull(type, "type");
        requireFeature("ref.test", WasmFeature.GC);
        this.context.requireHeapType(type.heapType(), "ref.test");
        final ByteSink encoded = new ByteSink();
        this.context.encodeHeapType(encoded, type.heapType());
        ensureWritable("ref.test", 2 + encoded.size());
        this.checker.apply(
                "ref.test",
                List.of(new RefType(true, this.context.topHeapType(type.heapType()))),
                List.of(NumType.I32));
        this.code.u8(0xFB).u32(type.nullable() ? 21 : 20).append(encoded);
    }

    /**
     * Emits {@code ref.cast} after resolving its hierarchy root and heap-type immediate.
     *
     * @param type target reference type
     * @throws NullPointerException if a reference argument is {@code null}
     */
    void refCast(@NotNull final RefType type) {
        requireUsable();
        Objects.requireNonNull(type, "type");
        requireFeature("ref.cast", WasmFeature.GC);
        this.context.requireHeapType(type.heapType(), "ref.cast");
        final ByteSink encoded = new ByteSink();
        this.context.encodeHeapType(encoded, type.heapType());
        ensureWritable("ref.cast", 2 + encoded.size());
        this.checker.apply(
                "ref.cast",
                List.of(new RefType(true, this.context.topHeapType(type.heapType()))),
                List.of(type));
        this.code.u8(0xFB).u32(type.nullable() ? 23 : 22).append(encoded);
    }

    /**
     * Emits {@code br_on_cast} with source and target reference immediates.
     *
     * @param label target label
     * @param source source reference type
     * @param target target reference type
     * @throws NullPointerException if a reference argument is {@code null}
     */
    void brOnCast(@NotNull final Label label,
            @NotNull final RefType source,
            @NotNull final RefType target) {
        branchOnCast("br_on_cast", 24, label, source, target, false);
    }

    /**
     * Emits {@code br_on_cast_fail} with source and target reference immediates.
     *
     * @param label target label
     * @param source source reference type
     * @param target target reference type
     * @throws NullPointerException if a reference argument is {@code null}
     */
    void brOnCastFail(@NotNull final Label label,
            @NotNull final RefType source,
            @NotNull final RefType target) {
        branchOnCast("br_on_cast_fail", 25, label, source, target, true);
    }

    /**
     * Emits {@code any.convert_extern} while preserving concrete operand nullability.
     */
    void anyConvertExtern() {
        requireUsable();
        requireFeature("any.convert_extern", WasmFeature.GC);
        ensureWritable("any.convert_extern", 2);
        this.checker.convertReference("any.convert_extern", AbsHeapType.EXTERN, AbsHeapType.ANY);
        this.code.u8(0xFB).u32(26);
    }

    /**
     * Emits {@code extern.convert_any} while preserving concrete operand nullability.
     */
    void externConvertAny() {
        requireUsable();
        requireFeature("extern.convert_any", WasmFeature.GC);
        ensureWritable("extern.convert_any", 2);
        this.checker.convertReference("extern.convert_any", AbsHeapType.ANY, AbsHeapType.EXTERN);
        this.code.u8(0xFB).u32(27);
    }

    /**
     * Emits {@code ref.i31} after consuming one {@code i32}.
     */
    void refI31() {
        requireUsable();
        requireFeature("ref.i31", WasmFeature.GC);
        ensureWritable("ref.i31", 2);
        this.checker.apply("ref.i31", List.of(NumType.I32), List.of(new RefType(false, AbsHeapType.I31)));
        this.code.u8(0xFB).u32(28);
    }

    /**
     * Emits {@code i31.get_s} or {@code i31.get_u}.
     *
     * @param signed whether the payload is sign-extended
     */
    void i31Get(final boolean signed) {
        requireUsable();
        final String wat = signed ? "i31.get_s" : "i31.get_u";
        requireFeature(wat, WasmFeature.GC);
        ensureWritable(wat, 2);
        this.checker.apply(wat, List.of(RefType.I31REF), List.of(NumType.I32));
        this.code.u8(0xFB).u32(signed ? 29 : 30);
    }

    /**
     * Emits a tagged throw after resolving the tag index.
     *
     * @param tag module-owned exception tag
     * @throws NullPointerException if {@code tag} is {@code null}
     */
    void throwTag(@NotNull final TagHandle tag) {
        requireUsable();
        Objects.requireNonNull(tag, "tag");
        requireFeature("throw", WasmFeature.EXCEPTIONS);
        final int index = this.context.tagIndex(tag);
        ensureWritable("throw", 1 + unsignedLength(index));
        this.checker.terminate("throw", tag.type().params());
        this.code.u8(0x08).u32(index);
    }

    /**
     * Emits {@code throw_ref} after checking its exception-reference operand.
     */
    void throwRef() {
        requireUsable();
        requireFeature("throw_ref", WasmFeature.EXCEPTIONS);
        ensureWritable("throw_ref", 1);
        this.checker.terminate("throw_ref", List.of(RefType.EXNREF));
        this.code.u8(0x0A);
    }

    /**
     * Emits an {@code i32.const} signed LEB immediate.
     *
     * @param value signed constant value
     * @throws WasmBuildException if the instruction limit is exceeded or another thread calls
     * @throws IllegalStateException if the encoder is closed or poisoned
     */
    void i32Const(final int value) {
        requireUsable();
        ensureWritable("i32.const", 1 + signedLength(value));
        this.checker.apply("i32.const", List.of(), List.of(de.splatgames.aether.nodes.wasm.type.NumType.I32));
        this.code.u8(0x41).s32(value);
    }

    /**
     * Emits an {@code i64.const} signed LEB immediate.
     *
     * @param value signed constant value
     * @throws WasmBuildException if the instruction limit is exceeded or another thread calls
     * @throws IllegalStateException if the encoder is closed or poisoned
     */
    void i64Const(final long value) {
        requireUsable();
        ensureWritable("i64.const", 1 + signedLength(value));
        this.checker.apply("i64.const", List.of(), List.of(de.splatgames.aether.nodes.wasm.type.NumType.I64));
        this.code.u8(0x42).s64(value);
    }

    /**
     * Emits an {@code f32.const} with unchanged raw bits.
     *
     * @param rawBits raw IEEE 754 bit pattern
     * @throws WasmBuildException if the instruction limit is exceeded or another thread calls
     * @throws IllegalStateException if the encoder is closed or poisoned
     */
    void f32ConstBits(final int rawBits) {
        requireUsable();
        ensureWritable("f32.const", 5);
        this.checker.apply(
                "f32.const", List.of(), List.of(de.splatgames.aether.nodes.wasm.type.NumType.F32));
        this.code.u8(0x43).f32Bits(rawBits);
    }

    /**
     * Emits an {@code f64.const} with unchanged raw bits.
     *
     * @param rawBits raw IEEE 754 bit pattern
     * @throws WasmBuildException if the instruction limit is exceeded or another thread calls
     * @throws IllegalStateException if the encoder is closed or poisoned
     */
    void f64ConstBits(final long rawBits) {
        requireUsable();
        ensureWritable("f64.const", 9);
        this.checker.apply(
                "f64.const", List.of(), List.of(de.splatgames.aether.nodes.wasm.type.NumType.F64));
        this.code.u8(0x44).f64Bits(rawBits);
    }

    /**
     * Emits one catalogued scalar numeric operation.
     *
     * @param operation operation descriptor
     * @throws NullPointerException if {@code operation} is {@code null}
     * @throws WasmBuildException if the feature or operands are invalid, the instruction limit is exceeded or another
     *         thread calls
     * @throws IllegalStateException if the encoder is closed or poisoned
     */
    void numeric(@NotNull final NumericOp operation) {
        requireUsable();
        Objects.requireNonNull(operation, "operation");
        final WasmFeature feature = operation.feature();
        if (feature != null) {
            requireFeature(operation.watName(), feature);
        }
        final int bytes = operation.prefix() == 0 ? 1 : 1 + unsignedLength(operation.code());
        ensureWritable(operation.watName(), bytes);
        this.checker.apply(
                operation.watName(), operation.signature().params(), operation.signature().results());
        if (operation.prefix() == 0) {
            this.code.u8(operation.code());
        } else {
            this.code.u8(operation.prefix()).u32(operation.code());
        }
    }

    /**
     * Emits {@code i32.add}.
     */
    void i32Add() {
        numeric(NumericOp.I32_ADD);
    }

    /**
     * Emits {@code i32.sub}.
     */
    void i32Sub() {
        numeric(NumericOp.I32_SUB);
    }

    /**
     * Emits {@code i32.mul}.
     */
    void i32Mul() {
        numeric(NumericOp.I32_MUL);
    }

    /**
     * Emits {@code i32.eqz}.
     */
    void i32Eqz() {
        numeric(NumericOp.I32_EQZ);
    }

    /**
     * Emits {@code i64.add}.
     */
    void i64Add() {
        numeric(NumericOp.I64_ADD);
    }

    /**
     * Emits {@code i64.sub}.
     */
    void i64Sub() {
        numeric(NumericOp.I64_SUB);
    }

    /**
     * Emits {@code i64.mul}.
     */
    void i64Mul() {
        numeric(NumericOp.I64_MUL);
    }

    /**
     * Returns an unmodifiable snapshot of the current innermost-frame operand stack.
     *
     * @return stack types from bottom to top
     * @throws WasmBuildException if another thread calls this encoder
     * @throws IllegalStateException if the encoder is closed or poisoned
     */
    @NotNull
    @Unmodifiable
    List<ValType> stack() {
        requireUsable();
        return this.checker.stack();
    }

    /**
     * Reports whether the current instruction position is unreachable.
     *
     * @return current innermost-frame reachability
     * @throws WasmBuildException if another thread calls this encoder
     * @throws IllegalStateException if the encoder is closed or poisoned
     */
    boolean isUnreachable() {
        requireUsable();
        return this.checker.isUnreachable();
    }

    /**
     * Returns the next instruction offset, excluding the locals vector.
     *
     * @return instruction-stream-relative byte offset
     * @throws WasmBuildException if another thread calls this encoder
     * @throws IllegalStateException if the encoder is closed or poisoned
     */
    @Range(from = 0, to = Integer.MAX_VALUE)
    int bodyOffset() {
        requireUsable();
        return this.code.size();
    }

    /**
     * Returns the fixed function label used by the top-level block view.
     *
     * @return body-owned function label
     */
    @NotNull
    Label functionLabel() {
        return this.frames.getFirst().label();
    }

    /**
     * Returns the arbitrary unescaped function name for bounded view descriptions.
     *
     * @return function debug name
     */
    @NotNull
    String functionName() {
        return this.functionName;
    }

    /**
     * Closes, validates and serializes this function body.
     *
     * @return the finished body bytes and rebased marks
     * @throws IllegalStateException if the encoder is closed or poisoned
     * @throws WasmBuildException if called from another thread, structured instructions remain open, the final stack is
     *         invalid or the body is too large
     */
    @NotNull
    public EncodedBody finish() {
        requireUsable();
        this.closed = true;
        if (this.frames.size() > 1) {
            final int open = this.frames.size() - 1;
            throw WasmBuildException.atInstruction(
                    "the body of function " + DebugNames.render(this.functionName) + " returned with " + open
                            + " structured " + (open == 1 ? "instruction" : "instructions") + " still open",
                    this.functionName,
                    this.code.size(),
                    "end",
                    List.of(),
                    this.checker.stack(),
                    this.lastMark);
        }
        if (this.hintPending) {
            throw WasmBuildException.atInstruction(
                    "the body of function " + DebugNames.render(this.functionName)
                            + " returned with a branch hint that no br_if or if follows",
                    this.functionName,
                    this.code.size(),
                    "end",
                    List.of(),
                    this.checker.stack(),
                    this.lastMark);
        }
        this.checker.finish();

        final ByteSink localsBytes = encodeLocals();
        final long bodySize = (long) localsBytes.size() + this.code.size() + 1;
        if (bodySize > ByteSink.MAX_SIZE) {
            throw WasmBuildException.of(
                    "the body of function " + DebugNames.render(this.functionName) + " would be " + bodySize
                            + " bytes; at most " + ByteSink.MAX_SIZE + " bytes can be encoded");
        }
        final ByteSink body = new ByteSink((int) bodySize);
        body.append(localsBytes).append(this.code).u8(0x0B);

        final List<OffsetMark> marks = new ArrayList<>(this.pendingMarks.size());
        for (final PendingMark mark : this.pendingMarks) {
            marks.add(new OffsetMark(localsBytes.size() + mark.instructionOffset(), mark.span()));
        }
        final List<EncodedBody.BranchHint> branchHints = new ArrayList<>(this.hints.size());
        for (final PendingHint hint : this.hints) {
            branchHints.add(new EncodedBody.BranchHint(
                    localsBytes.size() + hint.instructionOffset(), hint.likely()));
        }
        final NameMap.Builder localNames = NameMap.builder();
        for (final Local local : this.locals) {
            final String debugName = local.debugName();
            if (debugName != null && !debugName.isEmpty()) {
                localNames.add(local.index(), debugName);
            }
        }
        return new EncodedBody(
                this.functionIndex,
                this.functionName,
                body.toByteArray(),
                marks,
                this.locals.size(),
                localNames.build(),
                branchHints,
                this.maxArrayNewFixed);
    }

    /**
     * Closes this encoder without producing a body; repeated calls have no effect.
     *
     * @throws WasmBuildException if another thread closes the still-open encoder
     */
    public void close() {
        if (this.closed) {
            return;
        }
        requireOwner();
        this.closed = true;
    }

    /**
     * Resolves catch clauses against the enclosing frame stack and opens a {@code try_table} frame.
     *
     * @param type exception-region signature
     * @param catches caller-owned clauses
     * @param form callback or begin form
     * @param member public member that opened the frame
     * @return the new engine frame
     */
    @NotNull
    private Frame openTryTable(@NotNull final BlockType type,
            @NotNull final List<Catch> catches,
            @NotNull final Form form,
            @NotNull final String member) {
        final List<Catch> catchCopy = copyCatches(catches);
        requireFeature("try_table", WasmFeature.EXCEPTIONS);
        return openControl(
                member,
                form,
                "try_table",
                0x1F,
                OperatorChecker.FrameKind.TRY_TABLE,
                type,
                catchCopy);
    }

    /**
     * Opens one structured-control frame after checking its optional exception handlers.
     *
     * <p>When {@code catches} is present, the method encodes its vector after the block type and validates every
     * handler against the enclosing frame before entering the new {@code try_table} frame. A {@code null} value emits
     * no extra immediate bytes or pre-entry checks. That variation makes callback and begin forms share the same atomic
     * opening sequence without adding a Java frame around their user callbacks.
     *
     * @param member public builder member that opens the frame
     * @param form frame-closing form
     * @param instruction canonical opening instruction name
     * @param opcode one-byte opening opcode
     * @param kind checker frame kind
     * @param type public block signature
     * @param catches copied handler clauses, or {@code null} for an instruction without a handler vector
     * @return the newly opened engine frame
     * @throws NullPointerException if a required reference argument is {@code null}
     */
    @NotNull
    private Frame openControl(@NotNull final String member,
            @NotNull final Form form,
            @NotNull final String instruction,
            final int opcode,
            @NotNull final OperatorChecker.FrameKind kind,
            @NotNull final BlockType type,
            @Nullable final List<Catch> catches) {
        requireUsable();
        Objects.requireNonNull(member, "member");
        Objects.requireNonNull(form, "form");
        Objects.requireNonNull(instruction, "instruction");
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(type, "type");
        final int offset = this.code.size();
        final ResolvedBlock resolved = resolveBlockType(instruction, type);
        final ResolvedCatches resolvedCatches = catches == null
                ? new ResolvedCatches(List.of(), new ByteSink())
                : resolveCatches(catches);
        final ByteSink immediates = catches == null
                ? resolvedCatches.bytes()
                : new ByteSink().u32(catches.size()).append(resolvedCatches.bytes());
        ensureWritable(instruction, 1 + resolved.bytes().size() + immediates.size());
        for (int index = 0; index < resolvedCatches.clauses().size(); index++) {
            final ResolvedCatch clause = resolvedCatches.clauses().get(index);
            this.checker.checkCatch(index, clause.clause(), clause.depth(), clause.payload());
        }
        final String frameDescription = description(instruction, offset);
        this.checker.enter(
                instruction,
                kind,
                resolved.params(),
                resolved.results(),
                frameDescription);
        this.code.u8(opcode).append(resolved.bytes()).append(immediates);
        consumeBranchHint(offset);
        return pushFrame(member, form, frameDescription, offset);
    }

    /**
     * Copies a catch list while preserving a stable element-specific null failure.
     *
     * @param catches non-null caller list
     * @return mutable copy in encounter order
     */
    @NotNull
    private static List<Catch> copyCatches(@NotNull final List<Catch> catches) {
        final List<Catch> copy = new ArrayList<>(catches.size());
        for (int index = 0; index < catches.size(); index++) {
            copy.add(Objects.requireNonNull(catches.get(index), "catches[" + index + "]"));
        }
        return copy;
    }

    /**
     * Resolves and encodes catch clauses before the {@code try_table} frame exists.
     *
     * @param catches copied clauses
     * @return checker metadata and encoded clause bytes
     */
    @NotNull
    private ResolvedCatches resolveCatches(@NotNull final List<Catch> catches) {
        final List<ResolvedCatch> resolved = new ArrayList<>(catches.size());
        final ByteSink bytes = new ByteSink();
        for (final Catch clause : catches) {
            switch (clause) {
                case final Catch.Tag tagged -> {
                    final int tagIndex = this.context.tagIndex(tagged.tag());
                    final int depth = depth("try_table", tagged.target());
                    resolved.add(new ResolvedCatch("catch", depth, tagged.tag().type().params()));
                    bytes.u8(0x00).u32(tagIndex).u32(depth);
                }
                case final Catch.TagRef tagged -> {
                    final int tagIndex = this.context.tagIndex(tagged.tag());
                    final int depth = depth("try_table", tagged.target());
                    final List<ValType> payload = new ArrayList<>(tagged.tag().type().params());
                    payload.add(new RefType(false, AbsHeapType.EXN));
                    resolved.add(new ResolvedCatch("catch_ref", depth, payload));
                    bytes.u8(0x01).u32(tagIndex).u32(depth);
                }
                case final Catch.All all -> {
                    final int depth = depth("try_table", all.target());
                    resolved.add(new ResolvedCatch("catch_all", depth, List.of()));
                    bytes.u8(0x02).u32(depth);
                }
                case final Catch.AllRef all -> {
                    final int depth = depth("try_table", all.target());
                    resolved.add(new ResolvedCatch(
                            "catch_all_ref", depth, List.of(new RefType(false, AbsHeapType.EXN))));
                    bytes.u8(0x03).u32(depth);
                }
            }
        }
        return new ResolvedCatches(resolved, bytes);
    }

    /**
     * Opens, runs and closes one non-conditional callback-form frame.
     *
     * @param instruction canonical instruction name
     * @param opcode one-byte opening opcode
     * @param kind checker frame kind
     * @param type block signature
     * @param body callback run exactly once
     * @throws NullPointerException if {@code type} or {@code body} is {@code null}
     */
    void callbackControl(@NotNull final String instruction,
            final int opcode,
            @NotNull final OperatorChecker.FrameKind kind,
            @NotNull final BlockType type,
            @NotNull final Consumer<BlockCodeBuilder> body) {
        requireUsable();
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(body, "body");
        final Frame frame = openControl(
                instruction,
                Form.CALLBACK,
                instruction,
                opcode,
                kind,
                type,
                null);
        final CodeView view = new CodeView(this, frame.label(), frame.description());
        boolean completed = false;
        try {
            body.accept(view);
            completed = true;
        } finally {
            view.close();
            if (!completed) {
                poison(frame.openOffset());
            }
        }
        requireCallbackInnermost(frame);
        closeCallbackFrame(frame);
    }

    /**
     * Opens one begin-form frame after all module-dependent checks succeed.
     *
     * @param member public begin-form member name
     * @param instruction canonical instruction name
     * @param opcode one-byte opening opcode
     * @param kind checker frame kind
     * @param type block signature
     * @return body-owned frame label
     * @throws NullPointerException if {@code type} is {@code null}
     */
    @NotNull
    private Label beginControl(@NotNull final String member,
            @NotNull final String instruction,
            final int opcode,
            @NotNull final OperatorChecker.FrameKind kind,
            @NotNull final BlockType type) {
        requireUsable();
        Objects.requireNonNull(type, "type");
        return openControl(
                member,
                Form.BEGIN,
                instruction,
                opcode,
                kind,
                type,
                null).label();
    }

    /**
     * Resolves one public block type to checked parameter, result and binary values.
     *
     * @param instruction canonical opening instruction name
     * @param type public block type
     * @return resolved immutable block metadata
     */
    @NotNull
    private ResolvedBlock resolveBlockType(@NotNull final String instruction,
            @NotNull final BlockType type) {
        final ByteSink bytes = new ByteSink();
        return switch (type) {
            case BlockType.Empty.INSTANCE -> new ResolvedBlock(List.of(), List.of(), bytes.u8(0x40));
            case final BlockType.Single single -> {
                this.context.requireValType(single.type(), "the block type of " + instruction);
                this.context.encodeValType(bytes, single.type());
                yield new ResolvedBlock(List.of(), List.of(single.type()), bytes);
            }
            case final BlockType.Typed typed -> {
                requireFeature(instruction + " with a type-index block type", WasmFeature.MULTI_VALUE);
                final int typeIndex = this.context.typeIndex(typed.type());
                final CompositeType composite = this.context.composite(typed.type());
                if (!(composite instanceof final FuncType function)) {
                    throw WasmBuildException.inBody(
                            instruction + " needs a function type as its block type, but " + typed.type()
                                    + " is " + compositeKindWithArticle(composite) + " type",
                            this.functionName,
                            this.code.size(),
                            this.lastMark);
                }
                bytes.s33(typeIndex);
                yield new ResolvedBlock(function.params(), function.results(), bytes);
            }
        };
    }

    /**
     * Runs one callback with a newly created lifecycle-scoped view.
     *
     * @param frame callback frame
     * @param body callback run exactly once
     */
    private void runCallback(@NotNull final Frame frame,
            @NotNull final Consumer<BlockCodeBuilder> body) {
        runCallback(frame, body, new CodeView(this, frame.label(), frame.description()));
    }

    /**
     * Runs one callback with a supplied lifecycle-scoped view.
     *
     * @param frame callback frame
     * @param body callback run exactly once
     * @param view view passed to the callback
     */
    private void runCallback(@NotNull final Frame frame,
            @NotNull final Consumer<BlockCodeBuilder> body,
            @NotNull final CodeView view) {
        boolean completed = false;
        try {
            body.accept(view);
            completed = true;
        } finally {
            view.close();
            if (!completed) {
                poison(frame.openOffset());
            }
        }
    }

    /**
     * Requires a callback to return with exactly its own frame innermost.
     *
     * @param frame expected callback frame
     */
    private void requireCallbackInnermost(@NotNull final Frame frame) {
        if (this.poisoned != null) {
            requireUsable();
        }
        if (this.frames.getLast() == frame) {
            return;
        }
        final int index = this.frameIndex.get(frame.label());
        final int open = this.frames.size() - index - 1;
        poison(frame.openOffset());
        throw instructionFailure(
                frame.description() + " ended its callback with " + open + " structured "
                        + (open == 1 ? "instruction" : "instructions") + " still open",
                "end",
                List.of());
    }

    /**
     * Closes a callback frame and poisons the body if its implicit end fails.
     *
     * @param frame innermost callback frame
     */
    private void closeCallbackFrame(@NotNull final Frame frame) {
        try {
            ensureWritable("end", 1);
            this.checker.exit();
        } catch (final WasmBuildException failure) {
            poison(frame.openOffset());
            throw failure;
        }
        this.code.u8(0x0B);
        popFrame(frame);
    }

    /**
     * Pushes one engine frame and registers its identity label.
     *
     * @param member public builder member that opened the frame
     * @param form frame closing form
     * @param frameDescription bounded diagnostic description
     * @param offset opening instruction offset
     * @return the new frame
     */
    @NotNull
    private Frame pushFrame(@NotNull final String member,
            @NotNull final Form form,
            @NotNull final String frameDescription,
            final int offset) {
        final Label label = new Label();
        final Frame frame = new Frame(label, form, member, frameDescription, offset);
        this.frames.add(frame);
        this.frameIndex.put(label, this.frames.size() - 1);
        return frame;
    }

    /**
     * Removes a successfully closed innermost frame and its label.
     *
     * @param frame innermost frame
     */
    private void popFrame(@NotNull final Frame frame) {
        this.frames.removeLast();
        this.frameIndex.remove(frame.label());
    }

    /**
     * Resolves one currently open identity label to a relative branch depth.
     *
     * @param instruction canonical branch instruction name
     * @param label candidate label
     * @return zero-based relative depth
     * @throws NullPointerException if {@code label} is {@code null}
     */
    private int depth(@NotNull final String instruction, @NotNull final Label label) {
        Objects.requireNonNull(label, "label");
        final Integer index = this.frameIndex.get(label);
        if (index == null) {
            throw instructionFailure(
                    instruction + " targets a label that is not open in function "
                            + DebugNames.render(this.functionName),
                    instruction,
                    List.of());
        }
        return this.frames.size() - 1 - index;
    }

    /**
     * Requires a local identity created by this function body.
     *
     * @param instruction canonical local instruction name
     * @param local candidate local identity
     * @return the verified local
     * @throws NullPointerException if {@code local} is {@code null}
     */
    @NotNull
    private Local requireLocal(@NotNull final String instruction,
            @NotNull final Local local) {
        Objects.requireNonNull(local, "local");
        if (local.index() >= this.locals.size() || this.locals.get(local.index()) != local) {
            throw WasmBuildException.inBody(
                    instruction + " of " + local + " that does not belong to function "
                            + DebugNames.render(this.functionName),
                    this.functionName,
                    this.code.size(),
                    this.lastMark);
        }
        return local;
    }

    /**
     * Creates one structured body failure at the next instruction offset.
     *
     * @param detail failure detail
     * @param instruction canonical instruction name
     * @param expected expected operand sequence
     * @return the new build exception
     */
    @NotNull
    private WasmBuildException instructionFailure(@NotNull final String detail,
            @NotNull final String instruction,
            @NotNull final List<ValType> expected) {
        return WasmBuildException.atInstruction(
                detail,
                this.functionName,
                this.code.size(),
                instruction,
                expected,
                this.checker.stack(),
                this.lastMark);
    }

    /**
     * Marks the half-written body unusable after a structured callback failure.
     *
     * @param offset opening instruction offset
     */
    private void poison(final int offset) {
        this.poisoned = "the structured instruction at offset " + offset + " failed";
    }

    /**
     * Returns a bounded structured-instruction description.
     *
     * @param instruction {@code block}, {@code loop} or {@code if}
     * @param offset opening instruction offset
     * @return text beginning with {@code the}
     */
    @NotNull
    private static String description(@NotNull final String instruction, final int offset) {
        return "the " + instruction + " at offset " + offset;
    }

    /**
     * Emits one cast branch after resolving both heap-type immediates.
     *
     * @param wat canonical instruction name
     * @param subopcode unsigned GC subopcode
     * @param label target label
     * @param source source reference type
     * @param target target reference type
     * @param onFailure whether the branch is taken when the cast fails
     * @throws NullPointerException if a reference argument is {@code null}
     */
    private void branchOnCast(@NotNull final String wat,
            final int subopcode,
            @NotNull final Label label,
            @NotNull final RefType source,
            @NotNull final RefType target,
            final boolean onFailure) {
        requireUsable();
        Objects.requireNonNull(label, "label");
        Objects.requireNonNull(source, "source");
        Objects.requireNonNull(target, "target");
        requireFeature(wat, WasmFeature.GC);
        this.context.requireHeapType(source.heapType(), wat);
        this.context.requireHeapType(target.heapType(), wat);
        final int labelDepth = depth(wat, label);
        final ByteSink sourceBytes = new ByteSink();
        final ByteSink targetBytes = new ByteSink();
        this.context.encodeHeapType(sourceBytes, source.heapType());
        this.context.encodeHeapType(targetBytes, target.heapType());
        final int flags = (source.nullable() ? 1 : 0) | (target.nullable() ? 2 : 0);
        ensureWritable(
                wat,
                3 + unsignedLength(labelDepth) + sourceBytes.size() + targetBytes.size());
        this.checker.branchOnCast(wat, labelDepth, source, target, onFailure);
        this.code.u8(0xFB).u32(subopcode).u8(flags).u32(labelDepth).append(sourceBytes).append(targetBytes);
    }

    /**
     * Resolves and requires a structure composite.
     *
     * @param wat canonical instruction name
     * @param type candidate structure type handle
     * @return the resolved structure composite
     */
    @NotNull
    private StructType requireStruct(@NotNull final String wat, @NotNull final TypeHandle type) {
        final CompositeType composite = this.context.composite(type);
        if (composite instanceof final StructType structure) {
            return structure;
        }
        throw instructionFailure(
                wat + " needs a struct type, but " + type + " is "
                        + compositeKindWithArticle(composite) + " type",
                wat,
                List.of());
    }

    /**
     * Resolves and requires an array composite.
     *
     * @param wat canonical instruction name
     * @param type candidate array type handle
     * @return the resolved array composite
     */
    @NotNull
    private ArrayType requireArray(@NotNull final String wat, @NotNull final TypeHandle type) {
        final CompositeType composite = this.context.composite(type);
        if (composite instanceof final ArrayType array) {
            return array;
        }
        throw instructionFailure(
                wat + " needs an array type, but " + type + " is "
                        + compositeKindWithArticle(composite) + " type",
                wat,
                List.of());
    }

    /**
     * Resolves one structure field after checking the unsigned immediate range.
     *
     * @param wat canonical instruction name
     * @param type structure type handle
     * @param structure resolved structure composite
     * @param field zero-based field index
     * @return the resolved field
     */
    @NotNull
    private FieldType requireField(@NotNull final String wat,
            @NotNull final TypeHandle type,
            @NotNull final StructType structure,
            final int field) {
        if (field >= structure.fields().size()) {
            throw instructionFailure(
                    wat + " field " + field + " is out of range for " + type + " with "
                            + structure.fields().size() + " fields",
                    wat,
                    List.of());
        }
        return structure.fields().get(field);
    }

    /**
     * Resolves an array and requires a mutable element.
     *
     * @param wat canonical instruction name
     * @param type array type handle
     * @return the mutable array composite
     */
    @NotNull
    private ArrayType requireMutableArray(@NotNull final String wat, @NotNull final TypeHandle type) {
        final ArrayType array = requireArray(wat, type);
        if (array.element().mutability() != Mutability.VAR) {
            throw instructionFailure(
                    wat + " requires a mutable element, but " + type + " has an immutable element",
                    wat,
                    List.of());
        }
        return array;
    }

    /**
     * Requires a numeric or vector array element for a data-segment instruction.
     *
     * @param wat canonical instruction name
     * @param type array type handle
     * @param storage array element storage
     */
    private void requireNumericStorage(@NotNull final String wat,
            @NotNull final TypeHandle type,
            @NotNull final StorageType storage) {
        final ValType unpacked = TypeRegistry.unpack(storage);
        if (!(unpacked instanceof NumType) && !(unpacked instanceof VecType)) {
            throw instructionFailure(
                    wat + " requires a numeric or vector element, but " + type + " has the element type " + storage,
                    wat,
                    List.of());
        }
    }

    /**
     * Requires a reference-valued array element for an element-segment instruction.
     *
     * @param wat canonical instruction name
     * @param type array type handle
     * @param storage array element storage
     * @return the reference element type
     */
    @NotNull
    private RefType requireReferenceStorage(@NotNull final String wat,
            @NotNull final TypeHandle type,
            @NotNull final StorageType storage) {
        if (storage instanceof final StorageType.Value value && value.type() instanceof final RefType reference) {
            return reference;
        }
        throw instructionFailure(
                wat + " requires a reference element, but " + type + " has the element type " + storage,
                wat,
                List.of());
    }

    /**
     * Tests storage covariance for {@code array.copy}.
     *
     * @param sub source element storage
     * @param sup destination element storage
     * @return whether source elements fit the destination storage
     */
    private boolean storageMatches(@NotNull final StorageType sub, @NotNull final StorageType sup) {
        if (sub instanceof final StorageType.Packed subPacked
                && sup instanceof final StorageType.Packed supPacked) {
            return subPacked.type() == supPacked.type();
        }
        if (sub instanceof final StorageType.Value subValue
                && sup instanceof final StorageType.Value supValue) {
            return this.context.matches(subValue.type(), supValue.type());
        }
        return false;
    }

    /**
     * Creates a typed reference to one committed defined type.
     *
     * @param type defined type handle
     * @param nullable whether the reference accepts null
     * @return the reference type
     */
    @NotNull
    private static RefType ref(@NotNull final TypeHandle type, final boolean nullable) {
        return new RefType(nullable, new HeapType.Indexed(type));
    }

    /**
     * Rejects a negative unsigned immediate before module-dependent validation.
     *
     * @param value candidate immediate
     * @param name parameter name
     * @throws IllegalArgumentException if {@code value} is negative
     */
    private static void requireNonNegative(final int value, @NotNull final String name) {
        if (value < 0) {
            throw new IllegalArgumentException(name + " must be non-negative, but was " + value);
        }
    }

    /**
     * Returns the diagnostic kind of a composite with its indefinite article.
     *
     * @param composite resolved composite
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
     * Maps a memory or table address width to its operand value type.
     *
     * @param address declared address width
     * @return matching integer value type
     */
    @NotNull
    private static NumType addressType(@NotNull final AddressType address) {
        return switch (address) {
            case I32 -> NumType.I32;
            case I64 -> NumType.I64;
        };
    }

    /**
     * Selects the narrower address type used for a cross-storage count.
     *
     * @param first first address type
     * @param second second address type
     * @return {@code i32} when either operand is {@code i32}, otherwise {@code i64}
     */
    @NotNull
    private static NumType minimumAddress(@NotNull final NumType first,
            @NotNull final NumType second) {
        return first == NumType.I32 || second == NumType.I32 ? NumType.I32 : NumType.I64;
    }

    /**
     * Prepends one memory address operand to an operation signature.
     *
     * @param address memory address type
     * @param params operation-specific parameters
     * @return copied parameter list beginning with {@code address}
     */
    @NotNull
    private static List<ValType> withAddress(@NotNull final NumType address,
            @NotNull final List<ValType> params) {
        final List<ValType> combined = new ArrayList<>(params.size() + 1);
        combined.add(address);
        combined.addAll(params);
        return List.copyOf(combined);
    }

    /**
     * Requires the SIMD member selected by an operation's immediate class.
     *
     * @param operation operation descriptor
     * @param expected immediate class accepted by the called member
     * @param calledMember called builder member
     * @throws IllegalArgumentException if the operation uses another immediate class
     */
    private static void requireImmediate(@NotNull final SimdOp operation,
            @NotNull final SimdOp.Immediate expected,
            @NotNull final String calledMember) {
        if (operation.immediate() != expected) {
            throw new IllegalArgumentException(
                    operation.watName() + " must be emitted with " + simdMember(operation.immediate())
                            + ", not " + calledMember);
        }
    }

    /**
     * Requires a lane in an operation's fixed lane range.
     *
     * @param operation lane operation
     * @param lane candidate lane index
     * @throws IllegalArgumentException if {@code lane} is outside the operation's lane range
     */
    private static void requireLane(@NotNull final SimdOp operation, final int lane) {
        if (lane < 0 || lane >= operation.laneCount()) {
            throw new IllegalArgumentException(
                    "lane " + lane + " is out of range for " + operation.watName()
                            + ", which has " + operation.laneCount() + " lanes");
        }
    }

    /**
     * Returns the builder member required by one SIMD immediate class.
     *
     * @param immediate immediate class
     * @return canonical public member name
     */
    @NotNull
    private static String simdMember(@NotNull final SimdOp.Immediate immediate) {
        return switch (immediate) {
            case NONE -> "simd";
            case LANE -> "simdLane";
            case MEMORY -> "simdMemory";
            case MEMORY_LANE -> "simdMemoryLane";
            case SHUFFLE -> "simdShuffle";
        };
    }

    /**
     * Validates instruction-specific alignment and address-space offset constraints.
     *
     * @param instruction canonical load or store name
     * @param naturalAlign maximum accepted alignment exponent
     * @param memory target memory
     * @param memArg candidate memory argument
     */
    private void validateMemArg(@NotNull final String instruction,
            final int naturalAlign,
            @NotNull final MemoryHandle memory,
            @NotNull final MemArg memArg) {
        if (memArg.align() > naturalAlign) {
            throw WasmBuildException.inBody(
                    instruction + " alignment 2^" + memArg.align()
                            + " exceeds its natural alignment 2^" + naturalAlign,
                    this.functionName,
                    this.code.size(),
                    this.lastMark);
        }
        if (memory.type().limits().address() == AddressType.I32
                && Long.compareUnsigned(memArg.offset(), 0xFFFF_FFFFL) > 0) {
            throw WasmBuildException.inBody(
                    instruction + " offset " + Long.toUnsignedString(memArg.offset())
                            + " does not fit the 32-bit address space of " + memory,
                    this.functionName,
                    this.code.size(),
                    this.lastMark);
        }
    }

    /**
     * Encodes the multi-memory flag, optional memory index and unsigned offset.
     *
     * @param memoryIndex resolved memory index
     * @param memArg validated memory argument
     * @return complete memory-argument bytes
     */
    @NotNull
    private static ByteSink encodeMemArg(final int memoryIndex, @NotNull final MemArg memArg) {
        final ByteSink encoded = new ByteSink();
        if (memoryIndex == 0) {
            encoded.u32(memArg.align());
        } else {
            encoded.u32(memArg.align() | 0x40).u32(memoryIndex);
        }
        return encoded.u64(memArg.offset());
    }

    /**
     * Encodes declared locals as maximal adjacent runs of equal types.
     *
     * @return the complete locals vector
     */
    @NotNull
    private ByteSink encodeLocals() {
        final ByteSink localsBytes = new ByteSink();
        if (this.declared.isEmpty()) {
            localsBytes.u32(0);
            return localsBytes;
        }
        long runs = 1;
        for (int index = 1; index < this.declared.size(); index++) {
            if (!this.declared.get(index - 1).type().equals(this.declared.get(index).type())) {
                runs++;
            }
        }
        localsBytes.u32(runs);
        int start = 0;
        while (start < this.declared.size()) {
            final ValType localType = this.declared.get(start).type();
            int end = start + 1;
            while (end < this.declared.size() && localType.equals(this.declared.get(end).type())) {
                end++;
            }
            localsBytes.u32((long) end - start);
            this.context.encodeValType(localsBytes, localType);
            start = end;
        }
        return localsBytes;
    }

    /**
     * Requires fixed-width SIMD and any proposal feature carried by an operation.
     *
     * @param operation SIMD operation descriptor
     */
    private void requireSimdFeatures(@NotNull final SimdOp operation) {
        requireFeature(operation.watName(), WasmFeature.SIMD);
        if (operation.feature() != WasmFeature.SIMD) {
            requireFeature(operation.watName(), operation.feature());
        }
    }

    /**
     * Requires a feature for one instruction before stack or byte changes.
     *
     * @param instruction canonical instruction name
     * @param feature required feature
     */
    private void requireFeature(@NotNull final String instruction,
            @NotNull final WasmFeature feature) {
        if (!this.context.features().has(feature)) {
            throw WasmBuildException.inBody(
                    instruction + " requires the " + feature + " feature, which is not enabled",
                    this.functionName,
                    this.code.size(),
                    this.lastMark);
        }
    }

    /**
     * Requires one of the two standardized bulk-memory feature profiles.
     *
     * @param instruction canonical instruction name
     */
    private void requireEitherBulkFeature(@NotNull final String instruction) {
        if (!this.context.features().has(WasmFeature.BULK_MEMORY)
                && !this.context.features().has(WasmFeature.BULK_MEMORY_OPT)) {
            throw WasmBuildException.inBody(
                    instruction + " requires the BULK_MEMORY or BULK_MEMORY_OPT feature, neither of which is enabled",
                    this.functionName,
                    this.code.size(),
                    this.lastMark);
        }
    }

    /**
     * Consumes a pending hint after its target instruction was written successfully.
     *
     * @param instructionOffset instruction-stream-relative target offset
     */
    private void consumeBranchHint(final int instructionOffset) {
        if (!this.hintPending) {
            return;
        }
        this.hints.add(new PendingHint(instructionOffset, this.hintLikely));
        this.hintPending = false;
    }

    /**
     * Checks branch-hint placement and the configured byte bound before a checker mutation.
     *
     * @param instruction canonical instruction name
     * @param bytes exact number of bytes about to be appended
     */
    private void ensureWritable(@NotNull final String instruction, final int bytes) {
        if (this.hintPending && !instruction.equals("br_if") && !instruction.equals("if")) {
            throw instructionFailure(
                    "branchHint() must be followed directly by br_if or if, but " + instruction
                            + " follows it",
                    instruction,
                    List.of());
        }
        if ((long) this.code.size() + bytes > this.maxBodyBytes) {
            throw WasmBuildException.inBody(
                    "the body of function " + DebugNames.render(this.functionName) + " exceeds "
                            + this.maxBodyBytes + " bytes",
                    this.functionName,
                    this.code.size(),
                    this.lastMark);
        }
    }

    /**
     * Checks lifecycle, thread confinement and poison state in that order.
     *
     * @throws IllegalStateException if the body encoder is closed or poisoned
     * @throws WasmBuildException if another thread calls this encoder
     */
    void requireUsable() {
        if (this.closed) {
            throw new IllegalStateException(
                    "the code builder of function " + DebugNames.render(this.functionName) + " is closed");
        }
        requireOwner();
        if (this.poisoned != null) {
            throw new IllegalStateException(
                    "the code builder of function " + DebugNames.render(this.functionName)
                            + " is unusable because " + this.poisoned);
        }
    }

    /**
     * Requires the creating thread while the encoder is open.
     */
    private void requireOwner() {
        final Thread current = Thread.currentThread();
        if (current != this.owner) {
            throw WasmBuildException.of(
                    "the code builder of function " + DebugNames.render(this.functionName) + " is confined to thread "
                            + this.owner.getName() + "; called from thread " + current.getName());
        }
    }

    /**
     * Returns the minimal unsigned LEB length of a non-negative integer.
     *
     * @param value non-negative value
     * @return byte count
     */
    private static int unsignedLength(final int value) {
        int remaining = value;
        int length = 1;
        while ((remaining >>>= 7) != 0) {
            length++;
        }
        return length;
    }

    /**
     * Returns the minimal signed LEB length of a 32-bit value.
     *
     * @param value signed value
     * @return byte count
     */
    private static int signedLength(final int value) {
        return signedLength((long) value);
    }

    /**
     * Returns the minimal signed LEB length of a 64-bit value.
     *
     * @param value signed value
     * @return byte count
     */
    private static int signedLength(final long value) {
        long remaining = value;
        int length = 0;
        boolean more;
        do {
            final int low = (int) remaining & 0x7F;
            remaining >>= 7;
            final boolean sign = (low & 0x40) != 0;
            more = !(remaining == 0 && !sign || remaining == -1 && sign);
            length++;
        } while (more);
        return length;
    }

    /**
     * Holds one completely resolved block signature and its binary immediate.
     *
     * @param params frame parameter types
     * @param results frame result types
     * @param bytes encoded block type
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record ResolvedBlock(@NotNull List<ValType> params,
            @NotNull List<ValType> results,
            @NotNull ByteSink bytes) {

        /**
         * Copies type lists and rejects an absent byte sink.
         *
         * @throws NullPointerException if a component or type element is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        private ResolvedBlock {
            params = List.copyOf(params);
            results = List.copyOf(results);
            Objects.requireNonNull(bytes, "bytes");
        }
    }

    /**
     * Stores one resolved catch clause for non-mutating checker validation.
     *
     * @param clause canonical binary clause name
     * @param depth resolved enclosing-label depth
     * @param payload immutable handler payload types
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record ResolvedCatch(@NotNull String clause,
            int depth,
            @NotNull List<ValType> payload) {

        /**
         * Copies the payload and rejects absent metadata.
         *
         * @throws NullPointerException if a reference component or payload type is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        private ResolvedCatch {
            Objects.requireNonNull(clause, "clause");
            payload = List.copyOf(payload);
        }
    }

    /**
     * Groups resolved clauses with their complete binary vector entries.
     *
     * @param clauses resolved clauses in encounter order
     * @param bytes encoded clause bytes excluding the vector count
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record ResolvedCatches(@NotNull List<ResolvedCatch> clauses,
            @NotNull ByteSink bytes) {

        /**
         * Copies the clauses and rejects an absent byte sink.
         *
         * @throws NullPointerException if a component or clause is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        private ResolvedCatches {
            clauses = List.copyOf(clauses);
            Objects.requireNonNull(bytes, "bytes");
        }
    }

    /**
     * Stores one consumed branch hint before its locals-vector offset is known.
     *
     * @param instructionOffset instruction-stream-relative target offset
     * @param likely whether the branch condition is expected to be non-zero
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record PendingHint(int instructionOffset, boolean likely) {
    }

    /**
     * Stores one mark before its locals-vector offset is known.
     *
     * @param instructionOffset instruction-stream-relative byte offset
     * @param span source span
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record PendingMark(int instructionOffset, @NotNull Span span) {

        /**
         * Rejects an absent span.
         *
         * @throws NullPointerException if {@code span} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        private PendingMark {
            Objects.requireNonNull(span, "span");
        }
    }

    /**
     * Identifies who closes an engine frame.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private enum Form {
        /**
         * The implicit outer function frame.
         */
        FUNCTION,
        /**
         * A structured frame closed when its callback returns.
         */
        CALLBACK,
        /**
         * A structured frame closed by an explicit {@code end()}.
         */
        BEGIN
    }

    /**
     * Associates one open label with its public lifecycle and diagnostic context.
     *
     * @param label body-owned branch identity
     * @param form closing form
     * @param member public builder member that opened the frame
     * @param description bounded structured-instruction description
     * @param openOffset opening instruction offset
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Frame(@NotNull Label label,
            @NotNull Form form,
            @NotNull String member,
            @NotNull String description,
            int openOffset) {

        /**
         * Copies non-null frame metadata.
         *
         * @throws NullPointerException if a reference component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        private Frame {
            Objects.requireNonNull(label, "label");
            Objects.requireNonNull(form, "form");
            Objects.requireNonNull(member, "member");
            Objects.requireNonNull(description, "description");
        }
    }
}
