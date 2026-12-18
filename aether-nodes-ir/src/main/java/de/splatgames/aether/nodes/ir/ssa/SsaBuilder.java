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

package de.splatgames.aether.nodes.ir.ssa;

import de.splatgames.aether.nodes.ir.cfg.BlockCall;
import de.splatgames.aether.nodes.ir.cfg.BlockId;
import de.splatgames.aether.nodes.ir.cfg.Cfg;
import de.splatgames.aether.nodes.ir.cfg.Edge;
import de.splatgames.aether.nodes.ir.cfg.InstId;
import de.splatgames.aether.nodes.ir.cfg.InstructionSet;
import de.splatgames.aether.nodes.ir.cfg.ValueId;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Constructs static single-assignment form on demand with block parameters.
 *
 * <p>Each variable is identified by a caller-supplied immutable key. {@link #define} records the value most recently
 * emitted for a variable in a block, while {@link #use} finds or creates the value reaching that block. A block stays
 * unsealed while more predecessor terminators may be added. Calling {@link #seal} after the complete predecessor set
 * exists fills parameters that were requested earlier.
 *
 * <h2>Usage</h2>
 * The following loop leaves the header unsealed until its back edge exists.
 *
 * <!-- @formatter:off -->
 * {@snippet lang=java id=ssaLoop :
 * final Cfg<DemoInst> cfg = Cfg.create(INSTRUCTIONS);
 * final SsaBuilder<String, DemoInst> ssa = SsaBuilder.create(cfg, ZERO_HOOK);
 * final BlockId header = cfg.addBlock();
 * final BlockId body = cfg.addBlock();
 * final BlockId exit = cfg.addBlock();
 * final ValueId limit = cfg.result(cfg.append(cfg.entry(), new DemoInst.Literal(10)));
 * final ValueId initial = cfg.result(cfg.append(cfg.entry(), new DemoInst.Literal(0)));
 * ssa.define("counter", cfg.entry(), initial);
 * cfg.append(cfg.entry(), new DemoInst.Jump(new BlockCall(header, List.of())));
 * ssa.seal(cfg.entry());
 * final ValueId counter = ssa.use("counter", header);
 * final ValueId condition = cfg.result(cfg.append(header, new DemoInst.Add(counter, limit)));
 * cfg.append(header, new DemoInst.Branch(
 *         condition,
 *         new BlockCall(body, List.of()),
 *         new BlockCall(exit, List.of())));
 * ssa.seal(body);
 * final ValueId one = cfg.result(cfg.append(body, new DemoInst.Literal(1)));
 * final ValueId next = cfg.result(cfg.append(body, new DemoInst.Add(counter, one)));
 * ssa.define("counter", body, next);
 * cfg.append(body, new DemoInst.Jump(new BlockCall(header, List.of())));
 * ssa.seal(header);
 * ssa.seal(exit);
 * cfg.append(exit, new DemoInst.Return(ssa.use("counter", exit)));
 * return ssa.finish().parametersCreated();
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Sealing and finishing</h2>
 * A block is sealed as soon as every predecessor terminator that will target it has been emitted. Sealing too early
 * is not rejected because a mutable CFG may still represent that state; resulting structural or dominance problems
 * are reported by {@link de.splatgames.aether.nodes.ir.cfg.CfgVerifier}. {@link #finish} requires every live block,
 * including untouched blocks, to be sealed. A failed finish leaves the builder usable so the missing block can be
 * sealed and finishing retried.
 *
 * <p>Arguments for builder-created parameters are buffered until {@code finish()}. Between parameter creation and a
 * successful finish, incoming block calls intentionally carry fewer arguments than their targets declare. Finishing
 * appends all buffered arguments while rebuilding each source terminator at most once, then compacts aliases. The
 * separate {@link SsaMinimizer} is never run automatically.
 *
 * <h2>Mutation contract</h2>
 * The caller may append instructions and add blocks between builder calls. It does not remove definitions already
 * observed by the builder, mutate block parameters, or alter predecessor terminators after sealing their target. Two
 * builders do not operate on the same CFG at the same time. Violating these rules may leave malformed IR for the CFG
 * verifier or make an underlying CFG operation reject a removed value.
 *
 * <h2>Thread safety and lifecycle</h2>
 * A builder and its CFG are confined to one thread. After a successful {@code finish()}, mutation methods and another
 * finish throw {@link IllegalStateException}; {@link #isSealed} and {@link #toString} remain available.
 *
 * <h2>Performance</h2>
 * Definition is constant time. A cached use is amortised constant time. An uncached use walks a single-predecessor
 * chain once for that variable and memoizes every visited block. Filling one parameter performs one read per incoming
 * edge. Removing a trivial parameter additionally pays {@link Cfg#removeParameter(BlockId, int)}'s predecessor and
 * position-shift cost. Finishing takes {@code O(B + R + E * P + A)} for {@code B = blockCapacity()} allocated block
 * slots, {@code R} builder parameter records across all blocks, {@code E} inspected source edges, {@code P} builder
 * parameter records ever created for one target block, and {@code A} buffered arguments, plus one alias-compaction
 * pass. The {@code B} term includes untouched blocks checked for sealing. It scans retained removed-record slots while
 * locating surviving parameters. Deferred writes avoid a repeated terminator rebuild for every parameter argument.
 * All walks are iterative and bounded by the caller-owned CFG, so no cancellation overload is provided.
 *
 * @param <V> the immutable variable-key type
 * @param <I> the language-defined immutable instruction type
 * @author Erik Pförtner
 * @since 0.1.0
 * @see SsaHooks
 * @see SsaMinimizer
 */
public final class SsaBuilder<V, I> {

    /**
     * The mutable graph receiving parameters and deferred arguments.
     */
    @NotNull
    private final Cfg<I> cfg;

    /**
     * The language-specific undefined-value provider and observer.
     */
    @NotNull
    private final SsaHooks<V, I> hooks;

    /**
     * Per-block state indexed by stable block index.
     */
    @NotNull
    private final ArrayList<BlockState<V>> blocks;

    /**
     * Parameter metadata keyed by stable parameter value id.
     */
    @NotNull
    private final HashMap<ValueId, ParameterRecord<V>> parameters;

    /**
     * Parameters waiting for operand discovery.
     */
    @NotNull
    private final ArrayDeque<ValueId> pending;

    /**
     * Filled parameters waiting for triviality checks.
     */
    @NotNull
    private final ArrayDeque<ValueId> trivial;

    /**
     * Blocks on the current single-predecessor chain.
     */
    @NotNull
    private final BitSet onChain;

    /**
     * Number of parameters allocated by the builder.
     */
    private int parametersCreated;

    /**
     * Number of trivial parameters removed by the builder.
     */
    private int parametersRemoved;

    /**
     * Number of successful undefined-value hook calls.
     */
    private int undefinedReads;

    /**
     * Whether a callback is currently executing.
     */
    private boolean inHook;

    /**
     * Whether argument flushing and alias compaction completed.
     */
    private boolean finished;

    /**
     * Creates empty construction state for one CFG.
     *
     * @param cfg the mutable CFG
     * @param hooks the language-specific callbacks
     * @throws NullPointerException if either argument is {@code null}
     */
    private SsaBuilder(@NotNull final Cfg<I> cfg, @NotNull final SsaHooks<V, I> hooks) {
        this.cfg = Objects.requireNonNull(cfg, "cfg");
        this.hooks = Objects.requireNonNull(hooks, "hooks");
        this.blocks = new ArrayList<>();
        this.parameters = new HashMap<>();
        this.pending = new ArrayDeque<>();
        this.trivial = new ArrayDeque<>();
        this.onChain = new BitSet();
        this.parametersCreated = 0;
        this.parametersRemoved = 0;
        this.undefinedReads = 0;
        this.inHook = false;
        this.finished = false;
    }

    /**
     * Creates an SSA builder over one mutable CFG.
     *
     * @param <V> the immutable variable-key type
     * @param <I> the language-defined immutable instruction type
     * @param cfg the mutable CFG to extend
     * @param hooks the language-specific callbacks
     * @return a new unfinished builder
     * @throws NullPointerException if either argument is {@code null}
     */
    @NotNull
    @Contract("_, _ -> new")
    public static <V, I> SsaBuilder<V, I> create(@NotNull final Cfg<I> cfg,
            @NotNull final SsaHooks<V, I> hooks) {
        return new SsaBuilder<>(Objects.requireNonNull(cfg, "cfg"), Objects.requireNonNull(hooks, "hooks"));
    }

    /**
     * Records the current value of a variable at the end of a block.
     *
     * <p>A later definition in the same block replaces the earlier mapping. The CFG itself is not mutated and no
     * pending parameter is filled. If a hook violates its contract while a ready parameter is filled, the builder
     * rolls back that parameter's partial operands and leaves it ready for a later retry. A later {@link #finish()}
     * drains that retry before writing arguments, so the failure cannot leave a malformed deferred-argument list.
     *
     * @param variable the immutable variable key
     * @param block the live block containing the definition
     * @param value the live CFG value now assigned to the variable
     * @throws NullPointerException if an argument is {@code null}
     * @throws IndexOutOfBoundsException if the block or value is outside the CFG's allocated index space
     * @throws IllegalStateException if the block or value was removed, the builder is finished, or a hook re-enters
     *                               the builder
     */
    public void define(@NotNull final V variable,
            @NotNull final BlockId block,
            @NotNull final ValueId value) {
        Objects.requireNonNull(variable, "variable");
        Objects.requireNonNull(block, "block");
        Objects.requireNonNull(value, "value");
        this.requireOperational();
        this.requireLiveBlock(block);
        if (!this.cfg.isDefined(value)) {
            throw new IllegalStateException(value + " was removed");
        }
        this.state(block.index()).definitions.put(variable, value);
    }

    /**
     * Returns the value of a variable reaching the end of a block.
     *
     * <p>The operation memoizes its result, creates block parameters where control flow merges, fills every parameter
     * made ready by the read, and returns a terminal alias target.
     *
     * @param variable the immutable variable key
     * @param block the live block at which the value is read
     * @return the live reaching value after alias resolution
     * @throws NullPointerException if an argument is {@code null}
     * @throws IndexOutOfBoundsException if the block is outside the CFG's allocated index space
     * @throws IllegalStateException if the block was removed, the builder is finished, a hook violates its contract,
     *                               or a hook re-enters the builder
     */
    @NotNull
    public ValueId use(@NotNull final V variable, @NotNull final BlockId block) {
        Objects.requireNonNull(variable, "variable");
        Objects.requireNonNull(block, "block");
        this.requireOperational();
        this.requireLiveBlock(block);
        final ValueId value = this.read(variable, block.index());
        this.drain();
        return this.cfg.resolve(value);
    }

    /**
     * Declares that all predecessor terminators of a block have been emitted.
     *
     * <p>Parameters requested while the block was unsealed are filled in creation order. Repeating the call for an
     * already sealed block is a no-op.
     *
     * @param block the live block whose predecessor set is complete
     * @throws NullPointerException if {@code block} is {@code null}
     * @throws IndexOutOfBoundsException if the block is outside the CFG's allocated index space
     * @throws IllegalStateException if the block was removed, the builder is finished, a hook violates its contract,
     *                               or a hook re-enters the builder
     */
    public void seal(@NotNull final BlockId block) {
        Objects.requireNonNull(block, "block");
        this.requireOperational();
        this.requireLiveBlock(block);
        final BlockState<V> state = this.state(block.index());
        if (state.sealed) {
            return;
        }
        state.sealed = true;
        for (final ValueId parameter : state.incomplete.values()) {
            this.pending.addLast(parameter);
        }
        state.incomplete.clear();
        this.drain();
    }

    /**
     * Reports whether the builder has recorded a block as sealed.
     *
     * <p>The query accepts removed blocks in the allocated index space and remains available after finishing.
     *
     * @param block the allocated block index to inspect
     * @return {@code true} when {@link #seal(BlockId)} completed for the block
     * @throws NullPointerException if {@code block} is {@code null}
     * @throws IndexOutOfBoundsException if the block is outside the CFG's allocated index space
     */
    @Contract(pure = true)
    public boolean isSealed(@NotNull final BlockId block) {
        Objects.requireNonNull(block, "block");
        this.cfg.isLive(block);
        return block.index() < this.blocks.size() && this.blocks.get(block.index()).sealed;
    }

    /**
     * Flushes deferred block-call arguments, compacts aliases and completes construction.
     *
     * <p>Every live block must first be sealed, including blocks never passed to another builder method. If not, the
     * exception names the lowest-numbered unsealed block and leaves the builder usable. Each affected source
     * terminator is rebuilt at most once, with builder arguments appended after any pre-existing arguments.
     *
     * @return immutable counters for the completed construction
     * @throws IllegalStateException if a live block is unsealed, the builder already finished, a hook re-enters the
     *                               builder, or an instruction adapter fails to install the requested block calls
     * @throws NullPointerException if an instruction adapter returns {@code null}
     * @throws IllegalArgumentException if an instruction adapter rebuilds an incompatible terminator
     */
    @NotNull
    public SsaStatistics finish() {
        this.requireOperational();
        for (int index = 0; index < this.cfg.blockCapacity(); index++) {
            final BlockId block = new BlockId(index);
            if (this.cfg.isLive(block)
                    && (index >= this.blocks.size() || !this.blocks.get(index).sealed)) {
                throw new IllegalStateException(block + " is not sealed");
            }
        }
        this.drain();
        this.flushArguments();
        this.cfg.compactAliases();
        this.finished = true;
        return new SsaStatistics(this.parametersCreated, this.parametersRemoved, this.undefinedReads);
    }

    /**
     * Returns a bounded lifecycle and worklist summary.
     *
     * @return text such as {@code SsaBuilder[blocks=4, sealed=4, parameters=1, pending=0, finished=true]}
     */
    @NotNull
    @Override
    public String toString() {
        int sealedCount = 0;
        for (int index = 0; index < this.cfg.blockCapacity(); index++) {
            final BlockId block = new BlockId(index);
            if (this.cfg.isLive(block)
                    && index < this.blocks.size()
                    && this.blocks.get(index).sealed) {
                sealedCount++;
            }
        }
        return "SsaBuilder[blocks=" + this.cfg.blocks().size()
                + ", sealed=" + sealedCount
                + ", parameters=" + this.parametersCreated
                + ", pending=" + this.pending.size()
                + ", finished=" + this.finished + "]";
    }

    /**
     * Finds one reaching definition without recursively traversing control flow.
     *
     * @param variable the variable to read
     * @param startBlock the live starting block index
     * @return a possibly aliased reaching value
     */
    @NotNull
    private ValueId read(@NotNull final V variable, final int startBlock) {
        final ArrayList<Integer> chain = new ArrayList<>();
        int current = startBlock;
        ValueId value;
        try {
            while (true) {
                this.onChain.set(current);
                final BlockState<V> state = this.state(current);
                final ValueId stored = state.definitions.get(variable);
                if (stored != null) {
                    value = this.cfg.resolve(stored);
                    if (!stored.equals(value)) {
                        state.definitions.put(variable, value);
                    }
                    break;
                }
                if (!state.sealed) {
                    value = this.newParameter(variable, current);
                    state.incomplete.put(variable, value);
                    break;
                }
                final BlockId block = new BlockId(current);
                final List<Edge> predecessors = this.cfg.predecessors(block);
                if (predecessors.isEmpty()) {
                    value = this.undefinedValue(variable, block);
                    break;
                }
                if (predecessors.size() == 1) {
                    final int next = predecessors.getFirst().from().index();
                    if (this.onChain.get(next)) {
                        value = this.undefinedValue(variable, new BlockId(next));
                        break;
                    }
                    chain.add(current);
                    current = next;
                    continue;
                }
                value = this.newParameter(variable, current);
                state.definitions.put(variable, value);
                this.pending.addLast(value);
                break;
            }
            this.state(current).definitions.put(variable, value);
            for (final int block : chain) {
                this.state(block).definitions.put(variable, value);
            }
            return value;
        } finally {
            this.onChain.clear();
        }
    }

    /**
     * Fills every ready parameter and triggers trivial-parameter removal.
     */
    private void drain() {
        while (!this.pending.isEmpty()) {
            final ValueId parameter = this.pending.removeFirst();
            final ParameterRecord<V> record = this.requireParameter(parameter);
            if (record.removed || record.filled) {
                continue;
            }
            final int firstArgument = record.arguments.size();
            boolean filled = false;
            try {
                final long[] edges = this.blockEdges(record.block);
                for (final long edge : edges) {
                    final int source = unpackSource(edge);
                    record.arguments.add(this.cfg.resolve(this.read(record.variable, source)));
                }
                filled = true;
            } finally {
                if (!filled) {
                    record.arguments.subList(firstArgument, record.arguments.size()).clear();
                    this.pending.addFirst(parameter);
                }
            }
            for (int index = firstArgument; index < record.arguments.size(); index++) {
                final ValueId argument = record.arguments.get(index);
                final ParameterRecord<V> operand = this.parameters.get(argument);
                if (operand != null && !argument.equals(parameter)) {
                    operand.users.add(parameter);
                }
            }
            record.filled = true;
            this.trivial.addLast(parameter);
            this.cascade();
        }
    }

    /**
     * Rechecks parameter users after each successful trivial replacement.
     */
    private void cascade() {
        while (!this.trivial.isEmpty()) {
            final ValueId parameter = this.trivial.removeFirst();
            final ParameterRecord<V> record = this.requireParameter(parameter);
            if (record.removed || !record.filled) {
                continue;
            }
            ValueId replacement = null;
            boolean nonTrivial = false;
            for (final ValueId recorded : record.arguments) {
                final ValueId argument = this.cfg.resolve(recorded);
                if (argument.equals(parameter) || argument.equals(replacement)) {
                    continue;
                }
                if (replacement != null) {
                    nonTrivial = true;
                    break;
                }
                replacement = argument;
            }
            if (nonTrivial) {
                continue;
            }
            if (replacement == null) {
                replacement = this.undefinedValue(record.variable, new BlockId(record.block));
            }
            final ValueId terminal = this.cfg.resolve(replacement);
            if (!this.cfg.resolve(parameter).equals(terminal)) {
                this.cfg.alias(parameter, terminal);
            }
            final BlockState<V> block = this.state(record.block);
            this.cfg.removeParameter(new BlockId(record.block), this.cfgParameterIndex(block, record));
            record.removed = true;
            this.parametersRemoved++;
            this.invokeParameterRemoved(parameter, terminal);
            final ParameterRecord<V> replacementRecord = this.parameters.get(terminal);
            for (final ValueId user : record.users) {
                if (user.equals(parameter)) {
                    continue;
                }
                final ParameterRecord<V> userRecord = this.parameters.get(user);
                if (userRecord == null || userRecord.removed) {
                    continue;
                }
                this.trivial.addLast(user);
                if (replacementRecord != null) {
                    replacementRecord.users.add(user);
                }
            }
            record.users.clear();
        }
    }

    /**
     * Allocates and records one builder-owned block parameter.
     *
     * @param variable the represented variable
     * @param blockIndex the owning block index
     * @return the new live parameter value
     */
    @NotNull
    private ValueId newParameter(@NotNull final V variable, final int blockIndex) {
        final BlockId block = new BlockId(blockIndex);
        final BlockState<V> state = this.state(blockIndex);
        if (state.baseParameters < 0) {
            state.baseParameters = this.cfg.parameters(block).size();
        }
        final ValueId parameter = this.cfg.addParameter(block);
        final ParameterRecord<V> record = new ParameterRecord<>(
                variable,
                blockIndex,
                state.ssaParameters.size());
        state.ssaParameters.add(record);
        this.parameters.put(parameter, record);
        this.parametersCreated++;
        this.invokeParameterAdded(variable, block, parameter);
        return parameter;
    }

    /**
     * Calls the undefined-value hook under the re-entrancy and block-count guards.
     *
     * @param variable the undefined variable
     * @param block the discovery block
     * @return the hook's checked live value
     * @throws IllegalStateException if the hook violates its contract
     */
    @NotNull
    private ValueId undefinedValue(@NotNull final V variable, @NotNull final BlockId block) {
        final int blockCapacity = this.cfg.blockCapacity();
        final ValueId result;
        this.inHook = true;
        try {
            result = this.hooks.undefined(variable, block, this.cfg);
        } finally {
            this.inHook = false;
        }
        if (this.cfg.blockCapacity() != blockCapacity) {
            throw new IllegalStateException("SsaHooks.undefined changed the CFG block count");
        }
        if (result == null
                || result.index() >= this.cfg.valueCapacity()
                || !this.cfg.isDefined(result)) {
            throw new IllegalStateException("SsaHooks.undefined returned a value without a live CFG definition");
        }
        this.undefinedReads++;
        return result;
    }

    /**
     * Notifies the hook after allocating one parameter.
     *
     * @param variable the represented variable
     * @param block the owning block
     * @param parameter the new parameter value
     * @throws IllegalStateException if the hook changes the block count
     */
    private void invokeParameterAdded(@NotNull final V variable,
            @NotNull final BlockId block,
            @NotNull final ValueId parameter) {
        final int blockCapacity = this.cfg.blockCapacity();
        this.inHook = true;
        try {
            this.hooks.parameterAdded(variable, block, parameter);
        } finally {
            this.inHook = false;
        }
        if (this.cfg.blockCapacity() != blockCapacity) {
            throw new IllegalStateException("SsaHooks.parameterAdded changed the CFG block count");
        }
    }

    /**
     * Notifies the hook after removing one trivial parameter.
     *
     * @param parameter the removed parameter
     * @param replacement the terminal replacement value
     * @throws IllegalStateException if the hook changes the block count
     */
    private void invokeParameterRemoved(@NotNull final ValueId parameter,
            @NotNull final ValueId replacement) {
        final int blockCapacity = this.cfg.blockCapacity();
        this.inHook = true;
        try {
            this.hooks.parameterRemoved(parameter, replacement);
        } finally {
            this.inHook = false;
        }
        if (this.cfg.blockCapacity() != blockCapacity) {
            throw new IllegalStateException("SsaHooks.parameterRemoved changed the CFG block count");
        }
    }

    /**
     * Returns the stable sorted edge snapshot used by every parameter of a block.
     *
     * @param blockIndex the target block index
     * @return the builder-owned packed edge array
     */
    @NotNull
    private long[] blockEdges(final int blockIndex) {
        final BlockState<V> state = this.state(blockIndex);
        if (state.edges == null) {
            final List<Edge> predecessors = this.cfg.predecessors(new BlockId(blockIndex));
            final long[] edges = new long[predecessors.size()];
            for (int index = 0; index < predecessors.size(); index++) {
                final Edge edge = predecessors.get(index);
                edges[index] = packEdge(edge.from().index(), edge.successorIndex());
            }
            state.edges = edges;
        }
        return state.edges;
    }

    /**
     * Computes a builder parameter's current CFG position after earlier removals.
     *
     * @param block the owning builder state
     * @param record the surviving parameter record
     * @return its current block-parameter position
     */
    private int cfgParameterIndex(@NotNull final BlockState<V> block,
            @NotNull final ParameterRecord<V> record) {
        int survivingBefore = 0;
        for (int slot = 0; slot < record.slot; slot++) {
            if (!block.ssaParameters.get(slot).removed) {
                survivingBefore++;
            }
        }
        return block.baseParameters + survivingBefore;
    }

    /**
     * Rebuilds every affected source terminator once with all surviving arguments.
     *
     * @throws IllegalStateException if the instruction adapter does not preserve the requested successor calls
     */
    private void flushArguments() {
        final BitSet sources = new BitSet(this.cfg.blockCapacity());
        for (final BlockState<V> block : this.blocks) {
            if (!block.hasSurvivingParameters() || block.edges == null) {
                continue;
            }
            for (final long edge : block.edges) {
                sources.set(unpackSource(edge));
            }
        }
        final ArrayList<TerminatorRewrite<I>> rewrites = new ArrayList<>();
        final InstructionSet<I> instructionSet = this.cfg.instructionSet();
        for (int source = sources.nextSetBit(0); source >= 0; source = sources.nextSetBit(source + 1)) {
            final BlockId sourceBlock = new BlockId(source);
            if (!this.cfg.isLive(sourceBlock)) {
                continue;
            }
            final InstId terminator = this.cfg.terminator(sourceBlock);
            if (terminator == null) {
                continue;
            }
            final ArrayList<BlockCall> calls = new ArrayList<>(this.cfg.successors(sourceBlock));
            boolean changed = false;
            for (int successorIndex = 0; successorIndex < calls.size(); successorIndex++) {
                final BlockCall call = calls.get(successorIndex);
                final BlockId target = call.target();
                if (!this.cfg.isLive(target) || target.index() >= this.blocks.size()) {
                    continue;
                }
                final BlockState<V> targetState = this.blocks.get(target.index());
                if (!targetState.hasSurvivingParameters() || targetState.edges == null) {
                    continue;
                }
                final int edgeSlot = Arrays.binarySearch(
                        targetState.edges,
                        packEdge(source, successorIndex));
                if (edgeSlot < 0) {
                    continue;
                }
                final ArrayList<ValueId> arguments = new ArrayList<>(call.arguments());
                for (final ParameterRecord<V> parameter : targetState.ssaParameters) {
                    if (!parameter.removed) {
                        arguments.add(this.cfg.resolve(parameter.arguments.get(edgeSlot)));
                    }
                }
                calls.set(successorIndex, new BlockCall(target, arguments));
                changed = true;
            }
            if (!changed) {
                continue;
            }
            final List<BlockCall> requested = List.copyOf(calls);
            final I rebuilt = Objects.requireNonNull(
                    instructionSet.withSuccessors(this.cfg.instruction(terminator), requested),
                    "withSuccessors result");
            final List<BlockCall> installed = List.copyOf(Objects.requireNonNull(
                    instructionSet.successors(rebuilt),
                    "successors"));
            if (!installed.equals(requested)) {
                throw new IllegalStateException("InstructionSet.withSuccessors did not install the requested calls");
            }
            rewrites.add(new TerminatorRewrite<>(terminator, rebuilt));
        }
        for (final TerminatorRewrite<I> rewrite : rewrites) {
            this.cfg.replace(rewrite.terminator, rewrite.instruction);
        }
    }

    /**
     * Checks that a block index is allocated and live.
     *
     * @param block the block to validate
     * @throws IndexOutOfBoundsException if the block is outside the allocated space
     * @throws IllegalStateException if the block was removed
     */
    private void requireLiveBlock(@NotNull final BlockId block) {
        if (!this.cfg.isLive(block)) {
            throw new IllegalStateException(block + " was removed");
        }
    }

    /**
     * Checks that a mutating operation is outside callbacks and before finishing.
     *
     * @throws IllegalStateException if a hook is active or the builder is finished
     */
    private void requireOperational() {
        if (this.inHook) {
            throw new IllegalStateException("a hook must not call back into SsaBuilder");
        }
        if (this.finished) {
            throw new IllegalStateException("the builder is finished");
        }
    }

    /**
     * Returns or creates state for an allocated block index.
     *
     * @param blockIndex the allocated block index
     * @return mutable builder state for that block
     */
    @NotNull
    private BlockState<V> state(final int blockIndex) {
        while (this.blocks.size() <= blockIndex) {
            this.blocks.add(new BlockState<>());
        }
        return this.blocks.get(blockIndex);
    }

    /**
     * Returns metadata for one builder-created parameter.
     *
     * @param parameter the parameter value
     * @return its mutable construction record
     * @throws IllegalStateException if no record exists
     */
    @NotNull
    private ParameterRecord<V> requireParameter(@NotNull final ValueId parameter) {
        final ParameterRecord<V> record = this.parameters.get(parameter);
        if (record == null) {
            throw new IllegalStateException("no SSA parameter record for " + parameter);
        }
        return record;
    }

    /**
     * Packs an incoming edge identity into one sortable long.
     *
     * @param source the source block index
     * @param successorIndex the successor-call position
     * @return the packed edge identity
     */
    private static long packEdge(final int source, final int successorIndex) {
        return ((long) source << 32) | (successorIndex & 0xffff_ffffL);
    }

    /**
     * Extracts a source block index from a packed edge.
     *
     * @param packed the packed edge identity
     * @return the source block index
     */
    private static int unpackSource(final long packed) {
        return (int) (packed >>> 32);
    }

    /**
     * Stores all mutable SSA state associated with one block.
     *
     * @param <V> the immutable variable-key type
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class BlockState<V> {

        /**
         * Reaching definitions memoized by variable key.
         */
        @NotNull
        private final Map<V, ValueId> definitions;

        /**
         * Unfilled parameters in creation order.
         */
        @NotNull
        private final LinkedHashMap<V, ValueId> incomplete;

        /**
         * Builder-created parameters in creation order, including removed entries.
         */
        @NotNull
        private final ArrayList<ParameterRecord<V>> ssaParameters;

        /**
         * Whether the complete predecessor set was declared.
         */
        private boolean sealed;

        /**
         * Number of caller-owned parameters preceding builder parameters.
         */
        private int baseParameters;

        /**
         * Stable sorted incoming-edge snapshot, or {@code null} until first fill.
         */
        @Nullable
        private long[] edges;

        /**
         * Creates empty unsealed block state.
         */
        private BlockState() {
            this.definitions = new HashMap<>();
            this.incomplete = new LinkedHashMap<>();
            this.ssaParameters = new ArrayList<>();
            this.sealed = false;
            this.baseParameters = -1;
            this.edges = null;
        }

        /**
         * Reports whether at least one builder parameter still exists.
         *
         * @return {@code true} when a parameter record is not removed
         */
        private boolean hasSurvivingParameters() {
            for (final ParameterRecord<V> parameter : this.ssaParameters) {
                if (!parameter.removed) {
                    return true;
                }
            }
            return false;
        }
    }

    /**
     * Stores deferred operands and dependency users for one builder-created parameter.
     *
     * @param <V> the immutable variable-key type
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class ParameterRecord<V> {

        /**
         * Variable represented by the parameter.
         */
        @NotNull
        private final V variable;

        /**
         * Owning block index.
         */
        private final int block;

        /**
         * Creation-order slot within the owning builder state.
         */
        private final int slot;

        /**
         * Deferred arguments parallel to the owning block's edge snapshot.
         */
        @NotNull
        private final ArrayList<ValueId> arguments;

        /**
         * Parameters that recorded this value as an operand, with duplicates preserved.
         */
        @NotNull
        private final ArrayList<ValueId> users;

        /**
         * Whether all predecessor arguments have been recorded.
         */
        private boolean filled;

        /**
         * Whether the parameter has been removed from the CFG.
         */
        private boolean removed;

        /**
         * Creates empty metadata for a newly allocated parameter.
         *
         * @param variable the represented variable
         * @param block the owning block index
         * @param slot the creation-order slot
         */
        private ParameterRecord(@NotNull final V variable,
                final int block,
                final int slot) {
            this.variable = variable;
            this.block = block;
            this.slot = slot;
            this.arguments = new ArrayList<>();
            this.users = new ArrayList<>();
            this.filled = false;
            this.removed = false;
        }
    }

    /**
     * Holds one fully validated terminator replacement until the flush can apply all rewrites.
     *
     * @param <I> the language-defined immutable instruction type
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class TerminatorRewrite<I> {

        /**
         * Stable terminator slot to replace.
         */
        @NotNull
        private final InstId terminator;

        /**
         * Rebuilt compatible instruction.
         */
        @NotNull
        private final I instruction;

        /**
         * Stores one validated replacement.
         *
         * @param terminator the stable instruction slot
         * @param instruction the rebuilt instruction
         */
        private TerminatorRewrite(@NotNull final InstId terminator, @NotNull final I instruction) {
            this.terminator = terminator;
            this.instruction = instruction;
        }
    }
}
