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

package de.splatgames.aether.nodes.preprocess.pattern.internal;

import de.splatgames.aether.nodes.kind.BracketPair;
import de.splatgames.aether.nodes.preprocess.pattern.MacroRule;
import de.splatgames.aether.nodes.preprocess.pattern.MatcherNode;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Objects;

/**
 * Stores one matcher as a flat instruction program plus binder metadata.
 *
 * <p>Compilation uses explicit action stacks and therefore accepts matcher nesting independent of the Java call stack.
 * Repetition instructions hold direct jump indices, so matching never searches the recursive source records.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class CompiledRule {

    /**
     * Matches one exact significant token.
     */
    static final int TOKEN = 1;

    /**
     * Begins one delimited group and records its input partner.
     */
    static final int OPEN = 2;

    /**
     * Ends one delimited group at the recorded partner.
     */
    static final int CLOSE = 3;

    /**
     * Invokes one fragment and records its capture.
     */
    static final int BIND = 4;

    /**
     * Splits into repetition entry and optional zero-iteration exit.
     */
    static final int SEQUENCE = 5;

    /**
     * Splits after an iteration into exit and optional repeat paths.
     */
    static final int REPEAT_END = 6;

    /**
     * Accepts only at the selected input end.
     */
    static final int END = 7;

    /**
     * Marks an action that emits one matcher node.
     */
    private static final int ACTION_NODE = 1;

    /**
     * Marks an action that emits a delimited close.
     */
    private static final int ACTION_CLOSE = 2;

    /**
     * Marks an action that finishes and patches a repetition.
     */
    private static final int ACTION_REPEAT_END = 3;

    /**
     * Stores the source rule.
     */
    @NotNull
    private final MacroRule rule;

    /**
     * Stores the flat instruction sequence.
     */
    private final Instruction @NotNull [] instructions;

    /**
     * Stores binder names in matcher pre-order.
     */
    @NotNull
    private final List<String> binderNames;

    /**
     * Stores each binder's repetition depth.
     */
    private final int @NotNull [] binderDepths;

    /**
     * Stores the static outer-to-inner repetition sequence ids enclosing each binder.
     */
    private final int @NotNull [] @NotNull [] binderSequences;

    /**
     * Compiles one validated rule.
     *
     * @param rule the immutable source rule
     * @throws NullPointerException if {@code rule} is {@code null}
     */
    public CompiledRule(@NotNull final MacroRule rule) {
        this.rule = Objects.requireNonNull(rule, "rule");
        final IdentityHashMap<MatcherNode.Bind, Integer> binderIds = new IdentityHashMap<>();
        final List<String> names = new ArrayList<>();
        final List<Integer> depths = new ArrayList<>();
        final List<int[]> sequences = new ArrayList<>();
        collectBinders(rule.matcher(), binderIds, names, depths, sequences);
        this.binderNames = List.copyOf(names);
        this.binderDepths = depths.stream().mapToInt(Integer::intValue).toArray();
        this.binderSequences = sequences.toArray(int[][]::new);
        this.instructions = compile(rule.matcher(), binderIds);
    }

    /**
     * Collects binder ids and their static repetition paths in deterministic pre-order.
     *
     * @param roots the top-level matcher sequence
     * @param ids output identity map from binder records to ids
     * @param names output binder names
     * @param depths output binder depths
     * @param sequences output outer-to-inner sequence-id paths
     */
    private static void collectBinders(@NotNull final List<MatcherNode> roots,
            @NotNull final IdentityHashMap<MatcherNode.Bind, Integer> ids,
            @NotNull final List<String> names,
            @NotNull final List<Integer> depths,
            @NotNull final List<int[]> sequences) {
        final ArrayDeque<NodePath> pending = new ArrayDeque<>();
        for (int index = roots.size() - 1; index >= 0; index--) {
            pending.push(new NodePath(roots.get(index), null));
        }
        int nextSequence = 0;
        while (!pending.isEmpty()) {
            final NodePath current = pending.pop();
            if (current.node instanceof MatcherNode.Bind bind) {
                final int id = names.size();
                ids.put(bind, id);
                names.add(bind.name());
                depths.add(current.path == null ? 0 : current.path.depth);
                sequences.add(materializePath(current.path));
            } else if (current.node instanceof MatcherNode.Delimited delimited) {
                pushPath(delimited.body(), current.path, pending);
            } else if (current.node instanceof MatcherNode.Repeat repeat) {
                final SequencePath childPath = new SequencePath(current.path, nextSequence++);
                pushPath(repeat.body(), childPath, pending);
            }
        }
    }

    /**
     * Pushes child nodes with one immutable repetition path in reverse order.
     *
     * @param nodes the child sequence
     * @param path the static enclosing sequence path, or {@code null} at the root
     * @param pending the traversal stack
     */
    private static void pushPath(@NotNull final List<MatcherNode> nodes,
            @Nullable final SequencePath path,
            @NotNull final ArrayDeque<NodePath> pending) {
        for (int index = nodes.size() - 1; index >= 0; index--) {
            pending.push(new NodePath(nodes.get(index), path));
        }
    }

    /**
     * Materializes one parent-linked sequence path for a binder's immutable metadata.
     *
     * @param path the outer-to-inner path, or {@code null} at depth zero
     * @return the sequence ids in outer-to-inner order
     */
    private static int @NotNull [] materializePath(@Nullable final SequencePath path) {
        if (path == null) {
            return new int[0];
        }
        final int[] result = new int[path.depth];
        SequencePath current = path;
        for (int index = result.length - 1; index >= 0; index--) {
            result[index] = current.sequence;
            if (index > 0) {
                current = Objects.requireNonNull(current.parent, "parent");
            }
        }
        return result;
    }

    /**
     * Emits a flat program with direct repetition jumps.
     *
     * @param roots the top-level matcher sequence
     * @param binderIds binder identity ids
     * @return the compiled instruction array ending in {@link #END}
     */
    private static Instruction @NotNull [] compile(@NotNull final List<MatcherNode> roots,
            @NotNull final IdentityHashMap<MatcherNode.Bind, Integer> binderIds) {
        final List<Instruction> program = new ArrayList<>();
        final ArrayDeque<CompileAction> pending = new ArrayDeque<>();
        pushNodes(roots, pending);
        int nextSequence = 0;
        while (!pending.isEmpty()) {
            final CompileAction action = pending.pop();
            if (action.kind == ACTION_CLOSE) {
                program.add(new Instruction(CLOSE, action.payload, 0, 0, 0));
            } else if (action.kind == ACTION_REPEAT_END) {
                final int endInstruction = program.size();
                final int after = endInstruction + 1;
                program.add(new Instruction(
                        REPEAT_END,
                        action.payload,
                        action.first,
                        after,
                        action.sequence));
                program.get(action.instruction).second = after;
            } else {
                final MatcherNode node = action.node;
                if (node instanceof MatcherNode.Exact exact) {
                    program.add(new Instruction(TOKEN, exact, 0, 0, 0));
                } else if (node instanceof MatcherNode.Bind bind) {
                    program.add(new Instruction(BIND, bind, binderIds.get(bind), 0, 0));
                } else if (node instanceof MatcherNode.Delimited delimited) {
                    program.add(new Instruction(OPEN, delimited.pair(), 0, 0, 0));
                    pending.push(CompileAction.close(delimited.pair()));
                    pushNodes(delimited.body(), pending);
                } else {
                    final MatcherNode.Repeat repeat = (MatcherNode.Repeat) node;
                    final int sequence = nextSequence++;
                    final int instruction = program.size();
                    program.add(new Instruction(SEQUENCE, repeat.kind(), 0, -1, sequence));
                    final int first = program.size();
                    pending.push(CompileAction.repeatEnd(repeat, instruction, first, sequence));
                    pushNodes(repeat.body(), pending);
                }
            }
        }
        program.add(new Instruction(END, null, 0, 0, 0));
        return program.toArray(Instruction[]::new);
    }

    /**
     * Pushes node-emission actions in reverse order.
     *
     * @param nodes the sequence to emit
     * @param pending the compilation stack
     */
    private static void pushNodes(@NotNull final List<MatcherNode> nodes,
            @NotNull final ArrayDeque<CompileAction> pending) {
        for (int index = nodes.size() - 1; index >= 0; index--) {
            pending.push(CompileAction.node(nodes.get(index)));
        }
    }

    /**
     * Returns the source rule.
     *
     * @return the validated immutable rule
     */
    @NotNull
    public MacroRule rule() {
        return this.rule;
    }

    /**
     * Returns the program length.
     *
     * @return the positive instruction count including END
     */
    int size() {
        return this.instructions.length;
    }

    /**
     * Returns one instruction.
     *
     * @param location the program index
     * @return the mutable-at-construction, now frozen instruction
     */
    @NotNull
    Instruction instruction(final int location) {
        return this.instructions[location];
    }

    /**
     * Returns the number of binders.
     *
     * @return the binder count
     */
    int binderCount() {
        return this.binderNames.size();
    }

    /**
     * Returns one binder name.
     *
     * @param binder the binder id
     * @return the source matcher name
     */
    @NotNull
    String binderName(final int binder) {
        return this.binderNames.get(binder);
    }

    /**
     * Returns one binder's repetition depth.
     *
     * @param binder the binder id
     * @return the non-negative repetition depth
     */
    int binderDepth(final int binder) {
        return this.binderDepths[binder];
    }

    /**
     * Returns the static sequence id at one level of a binder's repetition path.
     *
     * @param binder the binder id
     * @param level the outer-to-inner repetition level
     * @return the compiled sequence id
     */
    int binderSequence(final int binder, final int level) {
        return this.binderSequences[binder][level];
    }

    /**
     * Represents one compact matcher instruction.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    static final class Instruction {

        /**
         * Stores the instruction opcode.
         */
        private final int opcode;

        /**
         * Stores an exact, bind, pair, repetition kind, or repetition node payload.
         */
        @Nullable
        private final Object payload;

        /**
         * Stores a binder id or repetition-first location.
         */
        private final int first;

        /**
         * Stores a patched repetition-after location.
         */
        private int second;

        /**
         * Stores the repetition sequence id.
         */
        private final int sequence;

        /**
         * Creates one instruction.
         *
         * @param opcode the opcode
         * @param payload the optional typed payload
         * @param first the first integer operand
         * @param second the second integer operand
         * @param sequence the sequence id
         */
        private Instruction(final int opcode,
                @Nullable final Object payload,
                final int first,
                final int second,
                final int sequence) {
            this.opcode = opcode;
            this.payload = payload;
            this.first = first;
            this.second = second;
            this.sequence = sequence;
        }

        /**
         * Returns the opcode.
         *
         * @return one of the enclosing instruction constants
         */
        int opcode() {
            return this.opcode;
        }

        /**
         * Returns and casts the payload.
         *
         * @param <T> the payload type
         * @param type the expected payload class
         * @return the non-null payload
         * @throws NullPointerException if the instruction has no payload
         * @throws ClassCastException if the payload has another type
         */
        @NotNull
        <T> T payload(@NotNull final Class<T> type) {
            return type.cast(Objects.requireNonNull(this.payload, "instruction payload"));
        }

        /**
         * Returns the optional raw payload for instructions where {@code null} has meaning.
         *
         * @return the payload, or {@code null}
         */
        @Nullable
        Object rawPayload() {
            return this.payload;
        }

        /**
         * Returns the first integer operand.
         *
         * @return the binder id or repetition-first location
         */
        int first() {
            return this.first;
        }

        /**
         * Returns the second integer operand.
         *
         * @return the repetition-after location
         */
        int second() {
            return this.second;
        }

        /**
         * Returns the repetition sequence id.
         *
         * @return the sequence id
         */
        int sequence() {
            return this.sequence;
        }
    }

    /**
     * Couples a matcher node with its static enclosing repetition path.
     *
     * @param node the matcher node
     * @param path the outer-to-inner path, or {@code null} at the root
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record NodePath(@NotNull MatcherNode node, @Nullable SequencePath path) {

        /**
         * Validates the matcher node.
         *
         * @throws NullPointerException if {@code node} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        private NodePath {
            Objects.requireNonNull(node, "node");
        }
    }

    /**
     * Stores one parent-linked repetition sequence id.
     *
     * @param parent the next outer sequence path, or {@code null} at depth one
     * @param sequence the current sequence id
     * @param depth the number of enclosing repetition sequences
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record SequencePath(@Nullable SequencePath parent, int sequence, int depth) {

        /**
         * Appends one sequence id to a parent path.
         *
         * @param parent the next outer path, or {@code null} at depth one
         * @param sequence the appended sequence id
         */
        private SequencePath(@Nullable final SequencePath parent, final int sequence) {
            this(parent, sequence, parent == null ? 1 : parent.depth + 1);
        }
    }

    /**
     * Represents one deferred compilation action without recursive compiler calls.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class CompileAction {

        /**
         * Stores the action kind.
         */
        private final int kind;

        /**
         * Stores a node for {@link #ACTION_NODE}.
         */
        @Nullable
        private final MatcherNode node;

        /**
         * Stores a pair or repetition node payload.
         */
        @Nullable
        private final Object payload;

        /**
         * Stores the sequence-entry instruction to patch.
         */
        private final int instruction;

        /**
         * Stores the first body instruction.
         */
        private final int first;

        /**
         * Stores the repetition sequence id.
         */
        private final int sequence;

        /**
         * Creates one deferred action.
         *
         * @param kind the action kind
         * @param node the optional matcher node
         * @param payload the optional close or repetition payload
         * @param instruction the sequence instruction index
         * @param first the first body instruction
         * @param sequence the sequence id
         */
        private CompileAction(final int kind,
                @Nullable final MatcherNode node,
                @Nullable final Object payload,
                final int instruction,
                final int first,
                final int sequence) {
            this.kind = kind;
            this.node = node;
            this.payload = payload;
            this.instruction = instruction;
            this.first = first;
            this.sequence = sequence;
        }

        /**
         * Creates a node-emission action.
         *
         * @param node the matcher node
         * @return the action
         */
        @NotNull
        private static CompileAction node(@NotNull final MatcherNode node) {
            return new CompileAction(ACTION_NODE, node, null, 0, 0, 0);
        }

        /**
         * Creates a delimited-close action.
         *
         * @param pair the configured pair, or {@code null} for any pair
         * @return the action
         */
        @NotNull
        private static CompileAction close(@Nullable final BracketPair pair) {
            return new CompileAction(ACTION_CLOSE, null, pair, 0, 0, 0);
        }

        /**
         * Creates a repetition-finalization action.
         *
         * @param repeat the source repetition
         * @param instruction the sequence instruction index
         * @param first the first body instruction
         * @param sequence the sequence id
         * @return the action
         */
        @NotNull
        private static CompileAction repeatEnd(@NotNull final MatcherNode.Repeat repeat,
                final int instruction,
                final int first,
                final int sequence) {
            return new CompileAction(ACTION_REPEAT_END, null, repeat, instruction, first, sequence);
        }
    }
}
