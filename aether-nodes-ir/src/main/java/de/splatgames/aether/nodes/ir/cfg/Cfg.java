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

package de.splatgames.aether.nodes.ir.cfg;

import de.splatgames.aether.nodes.ir.graph.DirectedGraph;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;

/**
 * Stores one mutable control-flow graph with block parameters and stable dense identifiers.
 *
 * <p>A new graph contains the entry block {@code bb0}. Blocks hold ordered parameters and instructions, and at most
 * one final instruction may be a terminator. Terminators carry ordered {@link BlockCall block calls}; each call passes
 * values to the target's ordered parameters. Values have exactly one definition, either a block parameter or an
 * instruction result. Structural mismatches are accepted while the graph is being built and reported by
 * {@link CfgVerifier}; exceptions are reserved for API misuse.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=cfgBuild :
 * final Cfg<DemoInst> cfg = Cfg.create(INSTRUCTIONS);
 * final BlockId exit = cfg.addBlock();
 * final ValueId exitValue = cfg.addParameter(exit);
 * final ValueId literal = cfg.result(cfg.append(cfg.entry(), new DemoInst.Literal(7)));
 * cfg.append(cfg.entry(), new DemoInst.Jump(new BlockCall(exit, List.of(literal))));
 * cfg.append(exit, new DemoInst.Return(exitValue));
 * return cfg.blocks().size() + cfg.predecessors(exit).size();
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Mutation and identity</h2>
 * Block, instruction and value identifiers are never reused. Capacity accessors therefore describe the complete index
 * spaces, including removed entries. Every effective public mutation advances {@link #version()}; documented no-op
 * operations do not. {@link #copy()} preserves all identifiers but starts an independent version counter at zero.
 *
 * <h2>Aliases</h2>
 * {@link #alias(ValueId, ValueId)} records a temporary value substitution. {@link #resolve(ValueId)} follows and
 * compresses alias chains. {@link #compactAliases()} rewrites every live instruction through the instruction adapter
 * and clears the alias table before a graph crosses a verification boundary.
 *
 * <h2>Collections and graph view</h2>
 * Returned collections are immutable snapshots, except that the stored successor list itself is already immutable.
 * A returned snapshot remains safe to iterate after mutation. {@link #asGraph()} returns a live view whose
 * node space equals {@link #blockCapacity()}; callers keep the CFG unchanged for the duration of a graph algorithm.
 *
 * <h2>Thread safety</h2>
 * A CFG is confined to one thread. Concurrent reads are unsafe because {@link #resolve(ValueId)} compresses paths and
 * {@link #predecessors(BlockId)} sorts internal edge rows lazily.
 *
 * <h2>Performance and limits</h2>
 * Snapshot methods are linear in the returned index space or row size. Appending is amortised constant time plus the
 * result count. Insertion and instruction removal are linear in the owning block. Parameter removal is linear in the
 * predecessor count times the affected call size. Alias resolution is amortised near-constant. Blocks, instructions
 * and values each use at most {@value #MAX_CAPACITY} indices; one instruction produces at most 255 values. Operations
 * walk only the in-memory model supplied by the caller and therefore have no cancellation overload.
 *
 * @param <I> the language-defined immutable instruction type
 * @author Erik Pförtner
 * @since 0.1.0
 * @see InstructionSet
 * @see CfgVerifier
 * @see CfgPrinter
 */
public final class Cfg<I> {

    /**
     * Bounds growable index spaces to the JDK's conservative soft maximum array length.
     */
    static final int MAX_CAPACITY = Integer.MAX_VALUE - 8;

    /**
     * Marks a removed value slot.
     */
    private static final byte VALUE_REMOVED = 0;

    /**
     * Marks a block-parameter definition.
     */
    private static final byte VALUE_PARAMETER = 1;

    /**
     * Marks an instruction-result definition.
     */
    private static final byte VALUE_RESULT = 2;

    /**
     * Represents the distinguished entry block.
     */
    @NotNull
    private static final BlockId ENTRY = new BlockId(0);

    /**
     * Interprets language-defined instruction records.
     */
    @NotNull
    private final InstructionSet<I> instructionSet;

    /**
     * Stores block slots by stable identifier.
     */
    @NotNull
    private final ArrayList<BlockState> blockStates;

    /**
     * Stores instruction slots by stable identifier.
     */
    @NotNull
    private final ArrayList<InstructionState<I>> instructionStates;

    /**
     * Stores value-definition slots by stable identifier.
     */
    @NotNull
    private final ArrayList<ValueState> valueStates;

    /**
     * Caches the live directed-graph adapter.
     */
    @NotNull
    private final DirectedGraph graphView;

    /**
     * Maps value indices to terminal alias targets, with {@code -1} meaning no alias.
     */
    @NotNull
    private int[] aliases;

    /**
     * Counts currently recorded aliases for a constant-time emptiness check.
     */
    private int aliasCount;

    /**
     * Advances after every effective semantic mutation.
     */
    private long version;

    /**
     * Creates storage and optionally installs the entry block.
     *
     * @param instructionSet the instruction adapter shared for the graph's lifetime
     * @param initializeEntry whether to create the mandatory entry block
     * @throws NullPointerException if {@code instructionSet} is {@code null}
     */
    private Cfg(@NotNull final InstructionSet<I> instructionSet, final boolean initializeEntry) {
        this.instructionSet = Objects.requireNonNull(instructionSet, "instructionSet");
        this.blockStates = new ArrayList<>();
        this.instructionStates = new ArrayList<>();
        this.valueStates = new ArrayList<>();
        this.aliases = new int[8];
        Arrays.fill(this.aliases, -1);
        this.aliasCount = 0;
        this.version = 0L;
        if (initializeEntry) {
            this.blockStates.add(new BlockState());
        }
        this.graphView = new CfgGraph(this);
    }

    /**
     * Creates an empty CFG containing only its live entry block.
     *
     * @param <I> the language-defined immutable instruction type
     * @param instructions the adapter for every instruction stored in the graph
     * @return a new graph with entry {@code bb0} and version zero
     * @throws NullPointerException if {@code instructions} is {@code null}
     */
    @NotNull
    @Contract("_ -> new")
    public static <I> Cfg<I> create(@NotNull final InstructionSet<I> instructions) {
        return new Cfg<>(Objects.requireNonNull(instructions, "instructions"), true);
    }

    /**
     * Returns the adapter used to inspect and rebuild instructions.
     *
     * @return the adapter supplied at creation
     */
    @NotNull
    @Contract(pure = true)
    public InstructionSet<I> instructionSet() {
        return this.instructionSet;
    }

    /**
     * Returns the permanent entry block.
     *
     * @return {@code bb0}
     */
    @NotNull
    @Contract(pure = true)
    public BlockId entry() {
        return ENTRY;
    }

    /**
     * Appends a live, empty, unterminated block.
     *
     * @return the newly allocated stable block identifier
     * @throws IllegalStateException if the block index space reached {@value #MAX_CAPACITY}
     */
    @NotNull
    public BlockId addBlock() {
        if (this.blockStates.size() == MAX_CAPACITY) {
            throw new IllegalStateException("block capacity reached " + MAX_CAPACITY);
        }
        this.requireVersionAdvance();
        final BlockId result = new BlockId(this.blockStates.size());
        this.blockStates.add(new BlockState());
        this.bumpVersion();
        return result;
    }

    /**
     * Removes a non-entry block with no predecessors.
     *
     * <p>Outgoing edges, instructions, parameters and instruction results are removed. Stable identifiers are not
     * reused. A self-loop counts as a predecessor and must be removed with its terminator first.
     *
     * @param block the block to remove
     * @throws NullPointerException if {@code block} is {@code null}
     * @throws IllegalArgumentException if its index is outside {@code [0, blockCapacity())}
     * @throws IllegalStateException if the block is the entry, was already removed or still has predecessors
     */
    public void removeBlock(@NotNull final BlockId block) {
        Objects.requireNonNull(block, "block");
        if (block.index() >= this.blockStates.size()) {
            throw new IllegalArgumentException(
                    block + " is outside [0, " + this.blockStates.size() + ")");
        }
        final int blockIndex = block.index();
        final BlockState state = this.blockStates.get(blockIndex);
        if (blockIndex == 0) {
            throw new IllegalStateException("the entry block cannot be removed");
        }
        if (!state.live) {
            throw new IllegalStateException(block + " was already removed");
        }
        if (state.predecessorCount != 0) {
            throw new IllegalStateException(block + " still has " + state.predecessorCount + " predecessors");
        }
        this.requireVersionAdvance();
        this.removeOutgoingEdges(blockIndex);
        for (int position = 0; position < state.instructionCount; position++) {
            final int instructionIndex = state.instructions[position];
            final InstructionState<I> instruction = this.instructionStates.get(instructionIndex);
            this.removeInstructionValues(instruction);
            instruction.instruction = null;
        }
        for (int position = 0; position < state.parameterCount; position++) {
            this.valueStates.get(state.parameters[position]).kind = VALUE_REMOVED;
        }
        state.live = false;
        state.parameterCount = 0;
        state.instructionCount = 0;
        state.terminator = -1;
        state.successorCalls = List.of();
        state.successorTargets = new int[0];
        state.predecessorSlots = new int[0];
        this.bumpVersion();
    }

    /**
     * Reports whether a block index currently names a live block.
     *
     * @param block the block to inspect
     * @return {@code true} when the block was allocated and not removed
     * @throws NullPointerException if {@code block} is {@code null}
     * @throws IndexOutOfBoundsException if its index is outside {@code [0, blockCapacity())}
     */
    public boolean isLive(@NotNull final BlockId block) {
        return this.blockStates.get(this.checkedBlockIndex(block)).live;
    }

    /**
     * Returns live block identifiers in ascending index order.
     *
     * <p>A fresh immutable snapshot is built in {@code O(blockCapacity())}; callers repeatedly traversing the same
     * shape should hoist the snapshot out of their loop.
     *
     * @return a fresh immutable ordered snapshot
     */
    @NotNull
    @Unmodifiable
    public List<BlockId> blocks() {
        final ArrayList<BlockId> result = new ArrayList<>();
        for (int index = 0; index < this.blockStates.size(); index++) {
            if (this.blockStates.get(index).live) {
                result.add(new BlockId(index));
            }
        }
        return List.copyOf(result);
    }

    /**
     * Returns the exclusive upper bound of block identifiers ever allocated.
     *
     * @return a value of at least one
     */
    @Range(from = 1, to = Integer.MAX_VALUE)
    public int blockCapacity() {
        return this.blockStates.size();
    }

    /**
     * Appends one ordered parameter to a live block.
     *
     * <p>Incoming calls are not changed, so a temporary argument-count mismatch is valid until construction catches
     * up and verification reports it if it remains.
     *
     * @param block the block receiving the parameter
     * @return the newly allocated value identifier
     * @throws NullPointerException if {@code block} is {@code null}
     * @throws IndexOutOfBoundsException if its index is outside {@code [0, blockCapacity())}
     * @throws IllegalStateException if the block was removed or the value index space reached {@value #MAX_CAPACITY}
     */
    @NotNull
    public ValueId addParameter(@NotNull final BlockId block) {
        final int blockIndex = this.requireLiveBlock(block);
        this.requireValueCapacity(1);
        this.requireVersionAdvance();
        final BlockState state = this.blockStates.get(blockIndex);
        state.ensureParameterCapacity(state.parameterCount + 1);
        final int valueIndex = this.valueStates.size();
        state.parameters[state.parameterCount] = valueIndex;
        this.valueStates.add(new ValueState(VALUE_PARAMETER, blockIndex, state.parameterCount));
        state.parameterCount++;
        this.initializeAliasSlot(valueIndex);
        this.bumpVersion();
        return new ValueId(valueIndex);
    }

    /**
     * Removes one block parameter and the corresponding argument from each sufficiently long incoming call.
     *
     * <p>Calls too short to contain the position are left unchanged so incomplete construction remains representable.
     * Remaining parameter definition positions shift down by one. The operation costs {@code O(S + P * k)}, where
     * {@code S} is the successor-call count of distinct incoming source terminators, {@code P} is the incoming-call
     * count and {@code k} is the affected call length.
     *
     * @param block the block whose parameter is removed
     * @param index the parameter position to remove
     * @throws NullPointerException if {@code block} or an instruction-adapter result is {@code null}
     * @throws IndexOutOfBoundsException if the block or parameter index is outside its range
     * @throws IllegalStateException if the block was removed
     * @throws IllegalArgumentException if the instruction adapter rebuilds an incompatible terminator
     */
    public void removeParameter(@NotNull final BlockId block, final int index) {
        final int blockIndex = this.requireLiveBlock(block);
        final BlockState state = this.blockStates.get(blockIndex);
        Objects.checkIndex(index, state.parameterCount);
        this.requireVersionAdvance();

        final List<Edge> incoming = this.predecessors(block);
        final ArrayList<TerminatorRewrite<I>> rewrites = new ArrayList<>();
        for (int incomingIndex = 0; incomingIndex < incoming.size();) {
            final Edge firstEdge = incoming.get(incomingIndex);
            final BlockState source = this.blockStates.get(firstEdge.from().index());
            final ArrayList<BlockCall> calls = new ArrayList<>(source.successorCalls);
            boolean changed = false;
            do {
                final Edge edge = incoming.get(incomingIndex);
                final BlockCall oldCall = calls.get(edge.successorIndex());
                if (oldCall.arguments().size() > index) {
                    final ArrayList<ValueId> arguments = new ArrayList<>(oldCall.arguments());
                    arguments.remove(index);
                    calls.set(edge.successorIndex(), new BlockCall(oldCall.target(), arguments));
                    changed = true;
                }
                incomingIndex++;
            } while (incomingIndex < incoming.size()
                    && incoming.get(incomingIndex).from().equals(firstEdge.from()));
            if (!changed) {
                continue;
            }
            final InstructionState<I> terminator = this.instructionStates.get(source.terminator);
            final I current = Objects.requireNonNull(terminator.instruction, "terminator instruction");
            final List<BlockCall> requestedCalls = List.copyOf(calls);
            final I rebuilt = Objects.requireNonNull(
                    this.instructionSet.withSuccessors(current, requestedCalls),
                    "withSuccessors result");
            final PreparedInstruction<I> prepared = this.prepareInstruction(rebuilt);
            this.requireCompatibleReplacement(terminator, prepared);
            this.requireSameTargets(source.successorCalls, prepared.successors);
            if (!prepared.successors.equals(requestedCalls)) {
                throw new IllegalArgumentException("withSuccessors did not install the requested calls");
            }
            rewrites.add(new TerminatorRewrite<>(source, terminator, prepared));
        }

        final int removedValue = state.parameters[index];
        final int tailLength = state.parameterCount - index - 1;
        if (tailLength > 0) {
            System.arraycopy(state.parameters, index + 1, state.parameters, index, tailLength);
        }
        state.parameterCount--;
        this.valueStates.get(removedValue).kind = VALUE_REMOVED;
        for (int position = index; position < state.parameterCount; position++) {
            this.valueStates.get(state.parameters[position]).position = position;
        }
        for (final TerminatorRewrite<I> rewrite : rewrites) {
            rewrite.apply();
        }
        this.bumpVersion();
    }

    /**
     * Returns one block's parameters in position order.
     *
     * @param block the live block to inspect
     * @return a fresh immutable ordered snapshot
     * @throws NullPointerException if {@code block} is {@code null}
     * @throws IndexOutOfBoundsException if its index is outside {@code [0, blockCapacity())}
     * @throws IllegalStateException if the block was removed
     */
    @NotNull
    @Unmodifiable
    public List<ValueId> parameters(@NotNull final BlockId block) {
        final BlockState state = this.blockStates.get(this.requireLiveBlock(block));
        final ArrayList<ValueId> result = new ArrayList<>(state.parameterCount);
        for (int position = 0; position < state.parameterCount; position++) {
            result.add(new ValueId(state.parameters[position]));
        }
        return List.copyOf(result);
    }

    /**
     * Appends an instruction to an open live block.
     *
     * <p>The adapter's result count, terminator flag and successors are read once. Result identifiers are consecutive.
     * Installing a terminator records its calls and predecessor edges.
     *
     * @param block the block receiving the instruction
     * @param instruction the immutable instruction record
     * @return the newly allocated stable instruction identifier
     * @throws NullPointerException if either argument or an adapter result is {@code null}
     * @throws IndexOutOfBoundsException if {@code block} is outside the block index space
     * @throws IllegalStateException if the block was removed or already terminated, or an index space is exhausted
     * @throws IllegalArgumentException if the result count, non-terminator successors or a target is invalid
     */
    @NotNull
    public InstId append(@NotNull final BlockId block, @NotNull final I instruction) {
        final int blockIndex = this.requireLiveBlock(block);
        final BlockState state = this.blockStates.get(blockIndex);
        if (state.terminator >= 0) {
            throw new IllegalStateException(block + " is already terminated");
        }
        final PreparedInstruction<I> prepared = this.prepareInstruction(instruction);
        this.requireInstructionCapacity();
        this.requireValueCapacity(prepared.resultCount);
        this.requireVersionAdvance();
        final int instructionIndex = this.instructionStates.size();
        final InstructionState<I> instructionState = new InstructionState<>(
                prepared.instruction,
                blockIndex,
                this.valueStates.size(),
                prepared.resultCount,
                prepared.terminator);
        this.instructionStates.add(instructionState);
        this.allocateResults(instructionIndex, prepared.resultCount);
        state.ensureInstructionCapacity(state.instructionCount + 1);
        state.instructions[state.instructionCount++] = instructionIndex;
        if (prepared.terminator) {
            this.installTerminator(blockIndex, instructionIndex, prepared.successors);
        }
        this.bumpVersion();
        return new InstId(instructionIndex);
    }

    /**
     * Inserts a non-terminator immediately before a live anchor instruction.
     *
     * <p>The operation shifts the owning block's instruction row and is linear in its length. Repeating it {@code k}
     * times before one anchor costs {@code O(k * m)} for block length {@code m}; insertion order is preserved.
     *
     * @param anchor the instruction before which to insert
     * @param instruction the immutable non-terminating instruction record
     * @return the newly allocated stable instruction identifier
     * @throws NullPointerException if either argument or an adapter result is {@code null}
     * @throws IndexOutOfBoundsException if {@code anchor} is outside the instruction index space
     * @throws IllegalStateException if the anchor was removed or an index space is exhausted
     * @throws IllegalArgumentException if the inserted instruction is a terminator or has an invalid result count
     */
    @NotNull
    public InstId insertBefore(@NotNull final InstId anchor, @NotNull final I instruction) {
        final InstructionState<I> anchorState = this.requireLiveInstruction(anchor);
        final PreparedInstruction<I> prepared = this.prepareInstruction(instruction);
        if (prepared.terminator) {
            throw new IllegalArgumentException("a terminator cannot be inserted before " + anchor);
        }
        this.requireInstructionCapacity();
        this.requireValueCapacity(prepared.resultCount);
        this.requireVersionAdvance();
        final BlockState block = this.blockStates.get(anchorState.block);
        final int anchorPosition = this.findInstructionPosition(block, anchor.index());
        block.ensureInstructionCapacity(block.instructionCount + 1);
        System.arraycopy(
                block.instructions,
                anchorPosition,
                block.instructions,
                anchorPosition + 1,
                block.instructionCount - anchorPosition);
        final int instructionIndex = this.instructionStates.size();
        this.instructionStates.add(new InstructionState<>(
                prepared.instruction,
                anchorState.block,
                this.valueStates.size(),
                prepared.resultCount,
                false));
        this.allocateResults(instructionIndex, prepared.resultCount);
        block.instructions[anchorPosition] = instructionIndex;
        block.instructionCount++;
        this.bumpVersion();
        return new InstId(instructionIndex);
    }

    /**
     * Replaces a live instruction while preserving its result identifiers.
     *
     * <p>Result count and terminator status must remain unchanged. A terminator may change successor count; old edges
     * are removed and new edges installed. Passing the current instruction by identity is a no-op.
     *
     * @param instruction the instruction slot to replace
     * @param replacement the compatible immutable replacement
     * @throws NullPointerException if either argument or an adapter result is {@code null}
     * @throws IndexOutOfBoundsException if {@code instruction} is outside the instruction index space
     * @throws IllegalStateException if the instruction was removed
     * @throws IllegalArgumentException if result count, terminator status or a successor target is incompatible
     */
    @SuppressWarnings("ReferenceEquality")
    public void replace(@NotNull final InstId instruction, @NotNull final I replacement) {
        final InstructionState<I> state = this.requireLiveInstruction(instruction);
        final I checkedReplacement = Objects.requireNonNull(replacement, "replacement");
        if (state.instruction == checkedReplacement) {
            return;
        }
        final PreparedInstruction<I> prepared = this.prepareInstruction(checkedReplacement);
        this.requireCompatibleReplacement(state, prepared);
        this.requireVersionAdvance();
        if (state.terminator) {
            this.removeOutgoingEdges(state.block);
            state.instruction = checkedReplacement;
            this.installTerminator(state.block, instruction.index(), prepared.successors);
        } else {
            state.instruction = checkedReplacement;
        }
        this.bumpVersion();
    }

    /**
     * Removes one live instruction and all values it defines.
     *
     * <p>Uses are not checked eagerly. Removing a terminator drops its outgoing edges and leaves the block open. The
     * operation is linear in the owning block's instruction count.
     *
     * @param instruction the instruction to remove
     * @throws NullPointerException if {@code instruction} is {@code null}
     * @throws IndexOutOfBoundsException if its index is outside {@code [0, instructionCapacity())}
     * @throws IllegalStateException if it was already removed
     */
    public void remove(@NotNull final InstId instruction) {
        final InstructionState<I> state = this.requireLiveInstruction(instruction);
        this.requireVersionAdvance();
        final BlockState block = this.blockStates.get(state.block);
        final int position = this.findInstructionPosition(block, instruction.index());
        if (state.terminator) {
            this.removeOutgoingEdges(state.block);
        }
        final int tailLength = block.instructionCount - position - 1;
        if (tailLength > 0) {
            System.arraycopy(block.instructions, position + 1, block.instructions, position, tailLength);
        }
        block.instructionCount--;
        state.instruction = null;
        this.removeInstructionValues(state);
        this.bumpVersion();
    }

    /**
     * Returns a live instruction record.
     *
     * @param instruction the instruction identifier
     * @return the language-defined immutable instruction
     * @throws NullPointerException if {@code instruction} is {@code null}
     * @throws IndexOutOfBoundsException if its index is outside {@code [0, instructionCapacity())}
     * @throws IllegalStateException if it was removed
     */
    @NotNull
    public I instruction(@NotNull final InstId instruction) {
        return Objects.requireNonNull(this.requireLiveInstruction(instruction).instruction, "instruction");
    }

    /**
     * Returns the block containing a live instruction.
     *
     * @param instruction the instruction identifier
     * @return the owning block
     * @throws NullPointerException if {@code instruction} is {@code null}
     * @throws IndexOutOfBoundsException if its index is outside {@code [0, instructionCapacity())}
     * @throws IllegalStateException if it was removed
     */
    @NotNull
    public BlockId blockOf(@NotNull final InstId instruction) {
        return new BlockId(this.requireLiveInstruction(instruction).block);
    }

    /**
     * Reports whether an instruction index currently names a live instruction.
     *
     * @param instruction the instruction to inspect
     * @return {@code true} when the instruction was allocated and not removed
     * @throws NullPointerException if {@code instruction} is {@code null}
     * @throws IndexOutOfBoundsException if its index is outside {@code [0, instructionCapacity())}
     */
    public boolean isLive(@NotNull final InstId instruction) {
        return this.instructionStates.get(this.checkedInstructionIndex(instruction)).instruction != null;
    }

    /**
     * Returns one live block's instructions in program order.
     *
     * @param block the live block to inspect
     * @return a fresh immutable ordered snapshot
     * @throws NullPointerException if {@code block} is {@code null}
     * @throws IndexOutOfBoundsException if its index is outside {@code [0, blockCapacity())}
     * @throws IllegalStateException if the block was removed
     */
    @NotNull
    @Unmodifiable
    public List<InstId> instructions(@NotNull final BlockId block) {
        final BlockState state = this.blockStates.get(this.requireLiveBlock(block));
        final ArrayList<InstId> result = new ArrayList<>(state.instructionCount);
        for (int position = 0; position < state.instructionCount; position++) {
            result.add(new InstId(state.instructions[position]));
        }
        return List.copyOf(result);
    }

    /**
     * Returns one live block's terminator when present.
     *
     * @param block the live block to inspect
     * @return its terminator, or {@code null} while the block is open
     * @throws NullPointerException if {@code block} is {@code null}
     * @throws IndexOutOfBoundsException if its index is outside {@code [0, blockCapacity())}
     * @throws IllegalStateException if the block was removed
     */
    @Nullable
    public InstId terminator(@NotNull final BlockId block) {
        final BlockState state = this.blockStates.get(this.requireLiveBlock(block));
        return state.terminator < 0 ? null : new InstId(state.terminator);
    }

    /**
     * Returns the exclusive upper bound of instruction identifiers ever allocated.
     *
     * @return a non-negative capacity
     */
    @Range(from = 0, to = Integer.MAX_VALUE)
    public int instructionCapacity() {
        return this.instructionStates.size();
    }

    /**
     * Returns a live instruction's result values in result order.
     *
     * @param instruction the instruction to inspect
     * @return a fresh immutable ordered snapshot, possibly empty
     * @throws NullPointerException if {@code instruction} is {@code null}
     * @throws IndexOutOfBoundsException if its index is outside {@code [0, instructionCapacity())}
     * @throws IllegalStateException if it was removed
     */
    @NotNull
    @Unmodifiable
    public List<ValueId> results(@NotNull final InstId instruction) {
        final InstructionState<I> state = this.requireLiveInstruction(instruction);
        final int resultCount = Short.toUnsignedInt(state.resultCount);
        final ArrayList<ValueId> result = new ArrayList<>(resultCount);
        for (int position = 0; position < resultCount; position++) {
            result.add(new ValueId(state.firstResult + position));
        }
        return List.copyOf(result);
    }

    /**
     * Returns the only result of a live instruction.
     *
     * @param instruction the instruction to inspect
     * @return its sole result value
     * @throws NullPointerException if {@code instruction} is {@code null}
     * @throws IndexOutOfBoundsException if its index is outside {@code [0, instructionCapacity())}
     * @throws IllegalStateException if the instruction was removed or has a result count other than one
     */
    @NotNull
    public ValueId result(@NotNull final InstId instruction) {
        final InstructionState<I> state = this.requireLiveInstruction(instruction);
        final int resultCount = Short.toUnsignedInt(state.resultCount);
        if (resultCount != 1) {
            throw new IllegalStateException(instruction + " has " + resultCount + " results instead of 1");
        }
        return new ValueId(state.firstResult);
    }

    /**
     * Returns the current definition of a live value.
     *
     * <p>The returned parameter or result position is a snapshot and may shift after later mutations.
     *
     * @param value the value to inspect
     * @return a freshly built definition value
     * @throws NullPointerException if {@code value} is {@code null}
     * @throws IndexOutOfBoundsException if its index is outside {@code [0, valueCapacity())}
     * @throws IllegalStateException if its definition was removed
     */
    @NotNull
    public ValueDef definition(@NotNull final ValueId value) {
        final ValueState state = this.valueStates.get(this.checkedValueIndex(value));
        if (state.kind == VALUE_REMOVED) {
            throw new IllegalStateException(value + " was removed");
        }
        if (state.kind == VALUE_PARAMETER) {
            return new ValueDef.Parameter(new BlockId(state.owner), state.position);
        }
        return new ValueDef.Result(new InstId(state.owner), state.position);
    }

    /**
     * Reports whether a value index currently has a live definition.
     *
     * @param value the value to inspect
     * @return {@code true} for a live block parameter or instruction result
     * @throws NullPointerException if {@code value} is {@code null}
     * @throws IndexOutOfBoundsException if its index is outside {@code [0, valueCapacity())}
     */
    public boolean isDefined(@NotNull final ValueId value) {
        return this.valueStates.get(this.checkedValueIndex(value)).kind != VALUE_REMOVED;
    }

    /**
     * Returns the exclusive upper bound of value identifiers ever allocated.
     *
     * @return a non-negative capacity
     */
    @Range(from = 0, to = Integer.MAX_VALUE)
    public int valueCapacity() {
        return this.valueStates.size();
    }

    /**
     * Returns the cached block calls of a block's installed terminator.
     *
     * <p>The immutable list was captured when the terminator was installed and is returned in constant time. An open
     * or removed block has no successors.
     *
     * @param block the allocated block to inspect
     * @return the immutable successor calls in terminator order
     * @throws NullPointerException if {@code block} is {@code null}
     * @throws IndexOutOfBoundsException if its index is outside {@code [0, blockCapacity())}
     */
    @NotNull
    @Unmodifiable
    public List<BlockCall> successors(@NotNull final BlockId block) {
        return this.blockStates.get(this.checkedBlockIndex(block)).successorCalls;
    }

    /**
     * Returns incoming edge occurrences ordered by source and successor index.
     *
     * <p>The method accepts removed target blocks because a structurally invalid call may still reference one. It
     * lazily sorts the internal row after mutation, then returns a fresh immutable snapshot.
     *
     * @param block the allocated target block
     * @return a fresh immutable ordered edge snapshot
     * @throws NullPointerException if {@code block} is {@code null}
     * @throws IndexOutOfBoundsException if its index is outside {@code [0, blockCapacity())}
     */
    @NotNull
    @Unmodifiable
    public List<Edge> predecessors(@NotNull final BlockId block) {
        final int blockIndex = this.checkedBlockIndex(block);
        final BlockState state = this.blockStates.get(blockIndex);
        this.sortPredecessors(state);
        final ArrayList<Edge> result = new ArrayList<>(state.predecessorCount);
        for (int slot = 0; slot < state.predecessorCount; slot++) {
            final long packed = state.predecessors[slot];
            result.add(new Edge(
                    new BlockId(unpackSource(packed)),
                    unpackSuccessorIndex(packed),
                    new BlockId(blockIndex)));
        }
        return List.copyOf(result);
    }

    /**
     * Records that every use of one live value reads another live value.
     *
     * <p>The terminal target is stored, so alias chains stay shallow after ordinary use. Re-aliasing a source is an
     * error. Resolving both sides to the same value is rejected because it is either a self-alias or would create a
     * cycle.
     *
     * <!-- @formatter:off -->
     * {@snippet lang=java id=cfgAlias :
     * cfg.alias(oldValue, replacement);
     * final ValueId resolved = cfg.resolve(oldValue);
     * cfg.compactAliases();
     * return resolved + ":" + cfg.hasAliases();
     * }
     * <!-- @formatter:on -->
     *
     * @param from the live value whose uses are redirected
     * @param to the live target value
     * @throws NullPointerException if either argument is {@code null}
     * @throws IndexOutOfBoundsException if either index is outside {@code [0, valueCapacity())}
     * @throws IllegalStateException if either value was removed or {@code from} already has an alias
     * @throws IllegalArgumentException if both values resolve to the same terminal target
     */
    public void alias(@NotNull final ValueId from, @NotNull final ValueId to) {
        final int fromIndex = this.checkedValueIndex(from);
        final int toIndex = this.checkedValueIndex(to);
        if (this.valueStates.get(fromIndex).kind == VALUE_REMOVED) {
            throw new IllegalStateException(from + " was removed");
        }
        if (this.valueStates.get(toIndex).kind == VALUE_REMOVED) {
            throw new IllegalStateException(to + " was removed");
        }
        if (this.aliases[fromIndex] >= 0) {
            throw new IllegalStateException(from + " is already aliased");
        }
        final ValueId resolvedFrom = this.resolve(from);
        final ValueId resolvedTo = this.resolve(to);
        if (resolvedFrom.equals(resolvedTo)) {
            throw new IllegalArgumentException(from + " and " + to + " resolve to the same value");
        }
        this.requireVersionAdvance();
        this.aliases[fromIndex] = resolvedTo.index();
        this.aliasCount++;
        this.bumpVersion();
    }

    /**
     * Resolves a value through the current acyclic alias table and compresses the traversed path.
     *
     * @param value the allocated value to resolve
     * @return the terminal value with no alias
     * @throws NullPointerException if {@code value} is {@code null}
     * @throws IndexOutOfBoundsException if its index is outside {@code [0, valueCapacity())}
     */
    @NotNull
    public ValueId resolve(@NotNull final ValueId value) {
        final int start = this.checkedValueIndex(value);
        int root = start;
        while (this.aliases[root] >= 0) {
            root = this.aliases[root];
        }
        int cursor = start;
        while (this.aliases[cursor] >= 0 && this.aliases[cursor] != root) {
            final int next = this.aliases[cursor];
            this.aliases[cursor] = root;
            cursor = next;
        }
        return new ValueId(root);
    }

    /**
     * Reports whether at least one value alias remains recorded.
     *
     * @return {@code true} when {@link #compactAliases()} has work to do
     */
    @Contract(pure = true)
    public boolean hasAliases() {
        return this.aliasCount != 0;
    }

    /**
     * Rewrites every live instruction through the terminal alias mapping and clears all aliases.
     *
     * <p>Unchanged instructions are retained by identity. A rewritten terminator must preserve successor count and
     * target order; only ordinary operands and block-call arguments may change. Value identifiers outside the
     * allocated index space remain unchanged so {@link CfgVerifier} can report them. The operation is linear in live
     * instructions plus operands. With no aliases it is a no-op and does not advance the version.
     *
     * @throws NullPointerException if an adapter result is {@code null}
     * @throws IllegalArgumentException if an adapter changes result count, terminator status or successor targets
     */
    @SuppressWarnings("ReferenceEquality")
    public void compactAliases() {
        if (this.aliasCount == 0) {
            return;
        }
        this.requireVersionAdvance();
        final Object[] preparedReplacements = new Object[this.instructionStates.size()];
        for (int index = 0; index < this.instructionStates.size(); index++) {
            final InstructionState<I> state = this.instructionStates.get(index);
            if (state.instruction == null) {
                continue;
            }
            final I current = state.instruction;
            final I mapped = Objects.requireNonNull(
                    this.instructionSet.mapValues(current, this::resolveOperand),
                    "mapValues result");
            if (mapped == current) {
                continue;
            }
            final PreparedInstruction<I> prepared = this.prepareInstruction(mapped);
            this.requireCompatibleReplacement(state, prepared);
            if (state.terminator) {
                final BlockState block = this.blockStates.get(state.block);
                this.requireSameTargets(block.successorCalls, prepared.successors);
            }
            preparedReplacements[index] = prepared;
        }
        for (int index = 0; index < preparedReplacements.length; index++) {
            final Object stored = preparedReplacements[index];
            if (stored == null) {
                continue;
            }
            @SuppressWarnings("unchecked")
            final PreparedInstruction<I> prepared = (PreparedInstruction<I>) stored;
            final InstructionState<I> state = this.instructionStates.get(index);
            state.instruction = prepared.instruction;
            if (state.terminator) {
                this.blockStates.get(state.block).successorCalls = prepared.successors;
            }
        }
        Arrays.fill(this.aliases, 0, this.valueStates.size(), -1);
        this.aliasCount = 0;
        this.bumpVersion();
    }

    /**
     * Returns a live directed-graph view over the current block index space.
     *
     * <p>The view reflects later mutations and may be cached by the CFG. It remains valid only while the graph stays
     * unchanged for the duration of an algorithm call.
     *
     * @return the live dense graph view
     */
    @NotNull
    @Contract(pure = true)
    public DirectedGraph asGraph() {
        return this.graphView;
    }

    /**
     * Returns the graph's monotonic mutation token.
     *
     * @return zero for a new or copied graph, otherwise the number of effective mutations
     */
    @Range(from = 0, to = Long.MAX_VALUE)
    public long version() {
        return this.version;
    }

    /**
     * Creates a structurally independent graph with identical identifiers.
     *
     * <p>The copy shares the instruction adapter and immutable user instruction objects. Mutable arrays, block state
     * and aliases are copied. Its version starts at zero and later mutations of either graph do not affect the other.
     *
     * @return a new independent graph
     */
    @NotNull
    @Contract("-> new")
    public Cfg<I> copy() {
        final Cfg<I> result = new Cfg<>(this.instructionSet, false);
        for (final BlockState block : this.blockStates) {
            result.blockStates.add(new BlockState(block));
        }
        for (final InstructionState<I> instruction : this.instructionStates) {
            result.instructionStates.add(new InstructionState<>(instruction));
        }
        for (final ValueState value : this.valueStates) {
            result.valueStates.add(new ValueState(value));
        }
        result.aliases = Arrays.copyOf(this.aliases, this.aliases.length);
        result.aliasCount = this.aliasCount;
        result.version = 0L;
        return result;
    }

    /**
     * Returns a bounded summary of live blocks, live instructions, value capacity and version.
     *
     * @return a non-recursive summary such as {@code Cfg[blocks=4, instructions=9, values=7, version=12]}
     */
    @NotNull
    @Override
    public String toString() {
        int liveBlocks = 0;
        for (final BlockState block : this.blockStates) {
            if (block.live) {
                liveBlocks++;
            }
        }
        int liveInstructions = 0;
        for (final InstructionState<I> instruction : this.instructionStates) {
            if (instruction.instruction != null) {
                liveInstructions++;
            }
        }
        return "Cfg[blocks=" + liveBlocks
                + ", instructions=" + liveInstructions
                + ", values=" + this.valueStates.size()
                + ", version=" + this.version + "]";
    }

    /**
     * Returns the node count used by the package-private graph adapter.
     *
     * @return the block index-space size
     */
    @Range(from = 1, to = Integer.MAX_VALUE)
    int graphNodeCount() {
        return this.blockStates.size();
    }

    /**
     * Returns an allocated block's cached outgoing degree for the graph adapter.
     *
     * @param node the block index
     * @return zero for an open or removed block, otherwise the successor count
     * @throws IndexOutOfBoundsException if {@code node} is outside the block index space
     */
    @Range(from = 0, to = Integer.MAX_VALUE)
    int graphSuccessorCount(final int node) {
        final BlockState block = this.blockStates.get(Objects.checkIndex(node, this.blockStates.size()));
        return block.live ? block.successorTargets.length : 0;
    }

    /**
     * Returns one cached successor target for the graph adapter.
     *
     * @param node the source block index
     * @param index the successor position
     * @return the target block index
     * @throws IndexOutOfBoundsException if either index is outside its range
     */
    @Range(from = 0, to = Integer.MAX_VALUE)
    int graphSuccessor(final int node, final int index) {
        final BlockState block = this.blockStates.get(Objects.checkIndex(node, this.blockStates.size()));
        final int count = block.live ? block.successorTargets.length : 0;
        return block.successorTargets[Objects.checkIndex(index, count)];
    }

    /**
     * Returns an allocated block's incoming degree for the graph adapter.
     *
     * @param node the target block index
     * @return the predecessor count including parallel edges
     * @throws IndexOutOfBoundsException if {@code node} is outside the block index space
     */
    @Range(from = 0, to = Integer.MAX_VALUE)
    int graphPredecessorCount(final int node) {
        final BlockState block = this.blockStates.get(Objects.checkIndex(node, this.blockStates.size()));
        this.sortPredecessors(block);
        return block.predecessorCount;
    }

    /**
     * Returns one sorted predecessor source for the graph adapter.
     *
     * @param node the target block index
     * @param index the predecessor position
     * @return the source block index
     * @throws IndexOutOfBoundsException if either index is outside its range
     */
    @Range(from = 0, to = Integer.MAX_VALUE)
    int graphPredecessor(final int node, final int index) {
        final BlockState block = this.blockStates.get(Objects.checkIndex(node, this.blockStates.size()));
        this.sortPredecessors(block);
        return unpackSource(block.predecessors[Objects.checkIndex(index, block.predecessorCount)]);
    }

    /**
     * Counts all outgoing edge occurrences for a bounded graph-view summary.
     *
     * @return the total cached successor count
     */
    @Range(from = 0, to = Integer.MAX_VALUE)
    int graphEdgeCount() {
        long count = 0L;
        for (final BlockState block : this.blockStates) {
            if (block.live) {
                count += block.successorTargets.length;
            }
        }
        return (int) Math.min(count, Integer.MAX_VALUE);
    }

    /**
     * Validates and snapshots one instruction's structural observations.
     *
     * @param instruction the non-null user instruction
     * @return one prepared immutable observation
     * @throws NullPointerException if the instruction or successor list is {@code null}
     * @throws IllegalArgumentException if the result count, non-terminator successors or a target is invalid
     */
    @NotNull
    private PreparedInstruction<I> prepareInstruction(@NotNull final I instruction) {
        final I checked = Objects.requireNonNull(instruction, "instruction");
        final int resultCount = this.instructionSet.resultCount(checked);
        if (resultCount < 0 || resultCount > 255) {
            throw new IllegalArgumentException("instruction result count must be in [0, 255]: " + resultCount);
        }
        final boolean terminator = this.instructionSet.isTerminator(checked);
        final List<BlockCall> successors = List.copyOf(Objects.requireNonNull(
                this.instructionSet.successors(checked),
                "successors"));
        if (!terminator && !successors.isEmpty()) {
            throw new IllegalArgumentException("a non-terminator must not have successors");
        }
        for (final BlockCall successor : successors) {
            final int target = successor.target().index();
            if (target >= this.blockStates.size()) {
                throw new IllegalArgumentException(
                        "instruction " + checked + " targets " + successor.target()
                                + " outside [0, " + this.blockStates.size() + ")");
            }
        }
        return new PreparedInstruction<>(checked, resultCount, terminator, successors);
    }

    /**
     * Allocates consecutive value definitions for one instruction.
     *
     * @param instructionIndex the defining instruction index
     * @param resultCount the validated result arity
     */
    private void allocateResults(final int instructionIndex, final int resultCount) {
        for (int position = 0; position < resultCount; position++) {
            final int valueIndex = this.valueStates.size();
            this.valueStates.add(new ValueState(VALUE_RESULT, instructionIndex, position));
            this.initializeAliasSlot(valueIndex);
        }
    }

    /**
     * Installs one terminator's cached calls and inverse edge entries.
     *
     * @param blockIndex the source block index
     * @param instructionIndex the terminator instruction index
     * @param successors the validated immutable calls
     */
    private void installTerminator(final int blockIndex,
            final int instructionIndex,
            @NotNull final List<BlockCall> successors) {
        final BlockState source = this.blockStates.get(blockIndex);
        source.terminator = instructionIndex;
        source.successorCalls = successors;
        source.successorTargets = new int[successors.size()];
        source.predecessorSlots = new int[successors.size()];
        for (int successorIndex = 0; successorIndex < successors.size(); successorIndex++) {
            final int targetIndex = successors.get(successorIndex).target().index();
            source.successorTargets[successorIndex] = targetIndex;
            final BlockState target = this.blockStates.get(targetIndex);
            target.ensurePredecessorCapacity(target.predecessorCount + 1);
            final int slot = target.predecessorCount++;
            target.predecessors[slot] = packEdge(blockIndex, successorIndex);
            target.predecessorsSorted = false;
            source.predecessorSlots[successorIndex] = slot;
        }
    }

    /**
     * Removes every outgoing edge from one installed terminator using predecessor back-pointers.
     *
     * @param blockIndex the source block index
     */
    private void removeOutgoingEdges(final int blockIndex) {
        final BlockState source = this.blockStates.get(blockIndex);
        for (int successorIndex = 0; successorIndex < source.successorTargets.length; successorIndex++) {
            final BlockState target = this.blockStates.get(source.successorTargets[successorIndex]);
            final int slot = source.predecessorSlots[successorIndex];
            final int lastSlot = target.predecessorCount - 1;
            final long moved = target.predecessors[lastSlot];
            target.predecessorCount = lastSlot;
            if (slot != lastSlot) {
                target.predecessors[slot] = moved;
                final BlockState movedSource = this.blockStates.get(unpackSource(moved));
                movedSource.predecessorSlots[unpackSuccessorIndex(moved)] = slot;
            }
            target.predecessorsSorted = false;
        }
        source.terminator = -1;
        source.successorCalls = List.of();
        source.successorTargets = new int[0];
        source.predecessorSlots = new int[0];
    }

    /**
     * Sorts a predecessor row and rebuilds every affected source back-pointer.
     *
     * @param target the block whose row may be unsorted
     */
    private void sortPredecessors(@NotNull final BlockState target) {
        if (target.predecessorsSorted) {
            return;
        }
        Arrays.sort(target.predecessors, 0, target.predecessorCount);
        for (int slot = 0; slot < target.predecessorCount; slot++) {
            final long packed = target.predecessors[slot];
            final BlockState source = this.blockStates.get(unpackSource(packed));
            source.predecessorSlots[unpackSuccessorIndex(packed)] = slot;
        }
        target.predecessorsSorted = true;
    }

    /**
     * Marks every result of an instruction as removed.
     *
     * @param instruction the instruction state whose result interval is removed
     */
    private void removeInstructionValues(@NotNull final InstructionState<I> instruction) {
        final int count = Short.toUnsignedInt(instruction.resultCount);
        for (int position = 0; position < count; position++) {
            this.valueStates.get(instruction.firstResult + position).kind = VALUE_REMOVED;
        }
    }

    /**
     * Finds an instruction in its owning block's compact program-order row.
     *
     * @param block the owning block state
     * @param instructionIndex the instruction index to find
     * @return the row position
     * @throws IllegalStateException if internal ownership is inconsistent
     */
    private int findInstructionPosition(@NotNull final BlockState block, final int instructionIndex) {
        for (int position = 0; position < block.instructionCount; position++) {
            if (block.instructions[position] == instructionIndex) {
                return position;
            }
        }
        throw new IllegalStateException("instruction " + instructionIndex + " is absent from its owning block");
    }

    /**
     * Verifies that a prepared replacement preserves result count and terminator status.
     *
     * @param current the current stored state
     * @param replacement the prepared replacement
     * @throws IllegalArgumentException if either structural property changes
     */
    private void requireCompatibleReplacement(@NotNull final InstructionState<I> current,
            @NotNull final PreparedInstruction<I> replacement) {
        final int currentResultCount = Short.toUnsignedInt(current.resultCount);
        if (replacement.resultCount != currentResultCount) {
            throw new IllegalArgumentException(
                    "replacement has " + replacement.resultCount
                            + " results but current instruction has " + currentResultCount);
        }
        if (replacement.terminator != current.terminator) {
            throw new IllegalArgumentException("replacement changes terminator status");
        }
    }

    /**
     * Verifies that two successor lists preserve count and target order.
     *
     * @param current the installed calls
     * @param replacement the replacement calls
     * @throws IllegalArgumentException if a size or target differs
     */
    private void requireSameTargets(@NotNull final List<BlockCall> current,
            @NotNull final List<BlockCall> replacement) {
        if (current.size() != replacement.size()) {
            throw new IllegalArgumentException(
                    "replacement has " + replacement.size() + " successors but current instruction has "
                            + current.size());
        }
        for (int index = 0; index < current.size(); index++) {
            if (!current.get(index).target().equals(replacement.get(index).target())) {
                throw new IllegalArgumentException(
                        "replacement changes successor target at index " + index + " from "
                                + current.get(index).target() + " to " + replacement.get(index).target());
            }
        }
    }

    /**
     * Validates a block identifier against the allocated index space.
     *
     * @param block the identifier to check
     * @return its checked numeric index
     * @throws NullPointerException if {@code block} is {@code null}
     * @throws IndexOutOfBoundsException if the index is outside the allocated space
     */
    private int checkedBlockIndex(@NotNull final BlockId block) {
        Objects.requireNonNull(block, "block");
        return Objects.checkIndex(block.index(), this.blockStates.size());
    }

    /**
     * Validates that a block exists and remains live.
     *
     * @param block the identifier to check
     * @return its checked numeric index
     * @throws NullPointerException if {@code block} is {@code null}
     * @throws IndexOutOfBoundsException if the index is outside the allocated space
     * @throws IllegalStateException if the block was removed
     */
    private int requireLiveBlock(@NotNull final BlockId block) {
        final int index = this.checkedBlockIndex(block);
        if (!this.blockStates.get(index).live) {
            throw new IllegalStateException(block + " was removed");
        }
        return index;
    }

    /**
     * Validates an instruction identifier against the allocated index space.
     *
     * @param instruction the identifier to check
     * @return its checked numeric index
     * @throws NullPointerException if {@code instruction} is {@code null}
     * @throws IndexOutOfBoundsException if the index is outside the allocated space
     */
    private int checkedInstructionIndex(@NotNull final InstId instruction) {
        Objects.requireNonNull(instruction, "instruction");
        return Objects.checkIndex(instruction.index(), this.instructionStates.size());
    }

    /**
     * Validates that an instruction exists and remains live.
     *
     * @param instruction the identifier to check
     * @return its mutable internal state
     * @throws NullPointerException if {@code instruction} is {@code null}
     * @throws IndexOutOfBoundsException if the index is outside the allocated space
     * @throws IllegalStateException if the instruction was removed
     */
    @NotNull
    private InstructionState<I> requireLiveInstruction(@NotNull final InstId instruction) {
        final InstructionState<I> state = this.instructionStates.get(this.checkedInstructionIndex(instruction));
        if (state.instruction == null) {
            throw new IllegalStateException(instruction + " was removed");
        }
        return state;
    }

    /**
     * Resolves an allocated value alias while preserving an undefined value operand.
     *
     * <p>Instruction operands may temporarily refer outside the allocated index space while a client builds an
     * incomplete graph. Preserving that identifier lets the verifier report the structural defect after aliases have
     * been compacted.
     *
     * @param value the value operand to map
     * @return the resolved allocated value or the unchanged undefined operand
     * @throws NullPointerException if {@code value} is {@code null}
     */
    @NotNull
    private ValueId resolveOperand(@NotNull final ValueId value) {
        Objects.requireNonNull(value, "value");
        return value.index() < this.valueStates.size() ? this.resolve(value) : value;
    }

    /**
     * Validates a value identifier against the allocated index space.
     *
     * @param value the identifier to check
     * @return its checked numeric index
     * @throws NullPointerException if {@code value} is {@code null}
     * @throws IndexOutOfBoundsException if the index is outside the allocated space
     */
    private int checkedValueIndex(@NotNull final ValueId value) {
        Objects.requireNonNull(value, "value");
        return Objects.checkIndex(value.index(), this.valueStates.size());
    }

    /**
     * Checks that one more instruction index can be represented.
     *
     * @throws IllegalStateException if the instruction space reached its maximum
     */
    private void requireInstructionCapacity() {
        if (this.instructionStates.size() == MAX_CAPACITY) {
            throw new IllegalStateException("instruction capacity reached " + MAX_CAPACITY);
        }
    }

    /**
     * Checks that a requested number of value slots can be allocated.
     *
     * @param additional the non-negative number of values to allocate
     * @throws IllegalStateException if the value space would exceed its maximum
     */
    private void requireValueCapacity(final int additional) {
        if (additional > MAX_CAPACITY - this.valueStates.size()) {
            throw new IllegalStateException("value capacity would exceed " + MAX_CAPACITY);
        }
    }

    /**
     * Ensures the alias array covers a newly allocated value and initializes its sentinel.
     *
     * @param valueIndex the newly allocated value index
     */
    private void initializeAliasSlot(final int valueIndex) {
        if (valueIndex >= this.aliases.length) {
            final int oldLength = this.aliases.length;
            this.aliases = Arrays.copyOf(this.aliases, grownLength(oldLength, valueIndex + 1));
            Arrays.fill(this.aliases, oldLength, this.aliases.length, -1);
        }
        this.aliases[valueIndex] = -1;
    }

    /**
     * Rejects the unreachable version-overflow state before a mutation starts.
     *
     * @throws IllegalStateException if no larger version can be represented
     */
    private void requireVersionAdvance() {
        if (this.version == Long.MAX_VALUE) {
            throw new IllegalStateException("CFG version reached " + Long.MAX_VALUE);
        }
    }

    /**
     * Advances the mutation token after a completed effective change.
     */
    private void bumpVersion() {
        this.version++;
    }

    /**
     * Computes a bounded geometric capacity for one primitive array.
     *
     * @param current the current array length
     * @param required the minimum required length
     * @return a length in {@code [required, MAX_CAPACITY]}
     * @throws IllegalStateException if {@code required} exceeds the supported maximum
     */
    private static int grownLength(final int current, final int required) {
        if (required > MAX_CAPACITY) {
            throw new IllegalStateException("array capacity would exceed " + MAX_CAPACITY);
        }
        final long preferred = Math.max(8L, current + (long) (current >> 1) + 1L);
        return (int) Math.min(MAX_CAPACITY, Math.max(required, preferred));
    }

    /**
     * Packs a source block and successor position into one sortable positive long.
     *
     * @param source the non-negative source block index
     * @param successorIndex the non-negative successor position
     * @return the packed edge occurrence
     */
    private static long packEdge(final int source, final int successorIndex) {
        return ((long) source << Integer.SIZE) | Integer.toUnsignedLong(successorIndex);
    }

    /**
     * Extracts the source block from a packed edge occurrence.
     *
     * @param packed the packed edge
     * @return the non-negative source block index
     */
    private static int unpackSource(final long packed) {
        return (int) (packed >>> Integer.SIZE);
    }

    /**
     * Extracts the successor position from a packed edge occurrence.
     *
     * @param packed the packed edge
     * @return the non-negative successor position
     */
    private static int unpackSuccessorIndex(final long packed) {
        return (int) packed;
    }

    /**
     * Holds the mutable arrays and counters of one block slot.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class BlockState {

        /**
         * Reports whether the block may contain parameters and instructions.
         */
        private boolean live;

        /**
         * Stores parameter value indices in position order.
         */
        @NotNull
        private int[] parameters;

        /**
         * Counts the used prefix of {@link #parameters}.
         */
        private int parameterCount;

        /**
         * Stores instruction indices in program order.
         */
        @NotNull
        private int[] instructions;

        /**
         * Counts the used prefix of {@link #instructions}.
         */
        private int instructionCount;

        /**
         * Stores the terminator index, or {@code -1} while open.
         */
        private int terminator;

        /**
         * Stores packed incoming edge occurrences.
         */
        @NotNull
        private long[] predecessors;

        /**
         * Counts the used prefix of {@link #predecessors}.
         */
        private int predecessorCount;

        /**
         * Reports whether the used predecessor prefix is in canonical order.
         */
        private boolean predecessorsSorted;

        /**
         * Stores immutable calls captured from the installed terminator.
         */
        @NotNull
        private List<BlockCall> successorCalls;

        /**
         * Stores target block indices parallel to {@link #successorCalls}.
         */
        @NotNull
        private int[] successorTargets;

        /**
         * Stores inverse predecessor-array positions parallel to {@link #successorCalls}.
         */
        @NotNull
        private int[] predecessorSlots;

        /**
         * Creates one live, empty, unterminated block.
         */
        private BlockState() {
            this.live = true;
            this.parameters = new int[4];
            this.parameterCount = 0;
            this.instructions = new int[8];
            this.instructionCount = 0;
            this.terminator = -1;
            this.predecessors = new long[4];
            this.predecessorCount = 0;
            this.predecessorsSorted = true;
            this.successorCalls = List.of();
            this.successorTargets = new int[0];
            this.predecessorSlots = new int[0];
        }

        /**
         * Deep-copies one block's mutable arrays and counters.
         *
         * @param source the block state to copy
         */
        private BlockState(@NotNull final BlockState source) {
            this.live = source.live;
            this.parameters = Arrays.copyOf(source.parameters, source.parameters.length);
            this.parameterCount = source.parameterCount;
            this.instructions = Arrays.copyOf(source.instructions, source.instructions.length);
            this.instructionCount = source.instructionCount;
            this.terminator = source.terminator;
            this.predecessors = Arrays.copyOf(source.predecessors, source.predecessors.length);
            this.predecessorCount = source.predecessorCount;
            this.predecessorsSorted = source.predecessorsSorted;
            this.successorCalls = source.successorCalls;
            this.successorTargets = Arrays.copyOf(source.successorTargets, source.successorTargets.length);
            this.predecessorSlots = Arrays.copyOf(source.predecessorSlots, source.predecessorSlots.length);
        }

        /**
         * Grows parameter storage geometrically when needed.
         *
         * @param required the required used-prefix length
         */
        private void ensureParameterCapacity(final int required) {
            if (required > this.parameters.length) {
                this.parameters = Arrays.copyOf(this.parameters, grownLength(this.parameters.length, required));
            }
        }

        /**
         * Grows instruction storage geometrically when needed.
         *
         * @param required the required used-prefix length
         */
        private void ensureInstructionCapacity(final int required) {
            if (required > this.instructions.length) {
                this.instructions = Arrays.copyOf(this.instructions, grownLength(this.instructions.length, required));
            }
        }

        /**
         * Grows predecessor storage geometrically when needed.
         *
         * @param required the required used-prefix length
         */
        private void ensurePredecessorCapacity(final int required) {
            if (required > this.predecessors.length) {
                this.predecessors = Arrays.copyOf(
                        this.predecessors,
                        grownLength(this.predecessors.length, required));
            }
        }
    }

    /**
     * Holds the mutable lifecycle state and immutable shape of one instruction slot.
     *
     * @param <I> the language-defined instruction type
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class InstructionState<I> {

        /**
         * Stores the live instruction or {@code null} after removal.
         */
        @Nullable
        private I instruction;

        /**
         * Stores the owning block index.
         */
        private final int block;

        /**
         * Stores the first result value index.
         */
        private final int firstResult;

        /**
         * Stores the unsigned result count in eight useful bits.
         */
        private final short resultCount;

        /**
         * Reports whether the instruction closes its block.
         */
        private final boolean terminator;

        /**
         * Creates one live instruction slot.
         *
         * @param instruction the non-null user instruction
         * @param block the owning block index
         * @param firstResult the first result value index
         * @param resultCount the validated result count
         * @param terminator whether the instruction closes its block
         * @throws NullPointerException if {@code instruction} is {@code null}
         */
        private InstructionState(@NotNull final I instruction,
                final int block,
                final int firstResult,
                final int resultCount,
                final boolean terminator) {
            this.instruction = Objects.requireNonNull(instruction, "instruction");
            this.block = block;
            this.firstResult = firstResult;
            this.resultCount = (short) resultCount;
            this.terminator = terminator;
        }

        /**
         * Copies one instruction slot while sharing the immutable user instruction.
         *
         * @param source the slot to copy
         */
        private InstructionState(@NotNull final InstructionState<I> source) {
            this.instruction = source.instruction;
            this.block = source.block;
            this.firstResult = source.firstResult;
            this.resultCount = source.resultCount;
            this.terminator = source.terminator;
        }
    }

    /**
     * Holds the current definition kind, owner and position of one value slot.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class ValueState {

        /**
         * Stores one of the {@code VALUE_*} definition tags.
         */
        private byte kind;

        /**
         * Stores a block index for a parameter or instruction index for a result.
         */
        private final int owner;

        /**
         * Stores the current parameter or result position.
         */
        private int position;

        /**
         * Creates one live value-definition slot.
         *
         * @param kind the parameter or result tag
         * @param owner the defining block or instruction index
         * @param position the position within that definition site
         */
        private ValueState(final byte kind, final int owner, final int position) {
            this.kind = kind;
            this.owner = owner;
            this.position = position;
        }

        /**
         * Copies one value-definition slot.
         *
         * @param source the slot to copy
         */
        private ValueState(@NotNull final ValueState source) {
            this.kind = source.kind;
            this.owner = source.owner;
            this.position = source.position;
        }
    }

    /**
     * Stages one validated terminator replacement until parameter removal can commit atomically.
     *
     * @param <I> the language-defined instruction type
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class TerminatorRewrite<I> {

        /**
         * Stores the source block whose cached calls are replaced.
         */
        @NotNull
        private final BlockState source;

        /**
         * Stores the installed terminator slot whose instruction is replaced.
         */
        @NotNull
        private final InstructionState<I> terminator;

        /**
         * Stores the validated rebuilt instruction.
         */
        @NotNull
        private final I instruction;

        /**
         * Stores the validated replacement calls.
         */
        @NotNull
        private final List<BlockCall> successorCalls;

        /**
         * Starts one completed rewrite ready for an atomic parameter-removal commit.
         *
         * @param source the source block
         * @param terminator the source's live terminator state
         * @param prepared the validated replacement instruction and successor calls
         */
        private TerminatorRewrite(@NotNull final BlockState source,
                @NotNull final InstructionState<I> terminator,
                @NotNull final PreparedInstruction<I> prepared) {
            this.source = source;
            this.terminator = terminator;
            this.instruction = prepared.instruction;
            this.successorCalls = prepared.successors;
        }

        /**
         * Installs this completed rewrite into its source terminator.
         */
        private void apply() {
            this.terminator.instruction = this.instruction;
            this.source.successorCalls = this.successorCalls;
        }
    }

    /**
     * Freezes adapter observations made exactly once for one candidate instruction.
     *
     * @param <I> the language-defined instruction type
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class PreparedInstruction<I> {

        /**
         * Stores the checked non-null instruction.
         */
        @NotNull
        private final I instruction;

        /**
         * Stores the validated result count.
         */
        private final int resultCount;

        /**
         * Stores the captured terminator flag.
         */
        private final boolean terminator;

        /**
         * Stores the immutable captured successor list.
         */
        @NotNull
        private final List<BlockCall> successors;

        /**
         * Creates one immutable observation bundle.
         *
         * @param instruction the checked instruction
         * @param resultCount the validated result count
         * @param terminator the captured terminator flag
         * @param successors the immutable captured successors
         */
        private PreparedInstruction(@NotNull final I instruction,
                final int resultCount,
                final boolean terminator,
                @NotNull final List<BlockCall> successors) {
            this.instruction = instruction;
            this.resultCount = resultCount;
            this.terminator = terminator;
            this.successors = successors;
        }
    }
}
