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

package de.splatgames.aether.nodes.tree;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.control.CancelledException;
import de.splatgames.aether.nodes.tree.internal.IdentityTable;
import de.splatgames.aether.nodes.tree.internal.LeafValues;
import de.splatgames.aether.nodes.tree.internal.RecordLayout;
import de.splatgames.aether.nodes.tree.internal.RecordLayout.Slot;
import de.splatgames.aether.nodes.tree.internal.StepCounter;
import org.jetbrains.annotations.CheckReturnValue;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.lang.invoke.MethodHandles;
import java.lang.reflect.Array;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Adapts plain immutable record families to rebuilding tree operations through caller-authorized method handles.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=recordTreesSetup :
 * private static final RecordTrees<Expr> TREES = RecordTrees.of(Expr.class, MethodHandles.lookup());
 *
 * public static long recordTreesSetup() {
 *     final Expr expression = new Add(new Num(3), new Mul(new Num(2), new Num(2)));
 *     return TREES.traversal().fold(expression, (node, children) -> {
 *         if (node instanceof Num number) {
 *             return number.value();
 *         }
 *         if (node instanceof Add) {
 *             return children.get(0) + children.get(1);
 *         }
 *         if (node instanceof Mul) {
 *             return children.get(0) * children.get(1);
 *         }
 *         return -children.getFirst();
 *     });
 * }
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Model</h2>
 * The node type is commonly an interface implemented by several record classes. A runtime record contributes child
 * occurrences through record components whose declared types can hold nodes, lists, optionals or arrays of nodes.
 * Primitive and unrelated components are shallow leaf data. Non-record node classes are atomic. Configured
 * {@linkplain Builder#leafType(Class) leaf types} take precedence over every child rule.
 *
 * <p>Layouts are discovered lazily per runtime class and cached in a private {@link ClassValue}. Every accessor and
 * canonical constructor handle comes from one of the supplied {@link MethodHandles.Lookup} objects; no accessibility
 * override is used. Keep one adapter per language in a {@code static final} field. When a short-lived adapter is
 * discarded, a class may retain its cached layout until another class-value operation prunes the stale entry.
 *
 * <h2>Identity and structure</h2>
 * {@link #withChildren(Object, List)} and {@link Rewriter} preserve an existing node whenever every child is identical.
 * {@link #equal(Object, Object)} and {@link #hash(Object)} provide iterative structural operations that do not invoke
 * recursive record equality or hashing for child nodes. {@link #dump(Object)} is iterative and deterministic for the
 * documented leaf value kinds. {@link #unshare(Object)} copies repeated record occurrences while leaving atomic nodes,
 * including enum constants, shared.
 *
 * <p>These operations require an acyclic node graph except that {@code equal(x, x)} returns immediately. A cycle in a
 * dump, non-identical equality comparison, hash, unsharing operation or rewrite is rejected with
 * {@link IllegalStateException}. Nested object-array leaf values must also be acyclic.
 * {@link Traversal#firstShared(Object)} detects both sharing and node-graph cycles.
 *
 * <h2>Performance</h2>
 * Generic traversal reads record components through method handles and allocates a child list per visited record.
 * It is intended for compilation passes rather than interpreter inner loops. Dumps of a chain of depth {@code d}
 * contain quadratic indentation characters; {@link Traversal} is appropriate for very deep trees.
 *
 * <h2>Thread safety</h2>
 * Instances are immutable and thread-safe. Per-call stacks and buffers are not shared. The cached {@link Traversal}
 * and default {@link Rewriter} are immutable; a separately configured rewriter becomes thread-confined when it retains
 * a mutable origins map.
 *
 * @param <N> the common node type
 * @author Erik Pförtner
 * @since 0.1.0
 * @see RebuildShape
 * @see Rewriter
 */
public final class RecordTrees<N> implements RebuildShape<N> {

    /**
     * Marks a shallow slot occupied by a child whose hash is folded separately.
     */
    private static final int NODE_MARKER = 0x4E4F4445;

    /**
     * Marks a null container in a shallow record hash.
     */
    private static final int NULL_MARKER = 0x4E554C4C;

    /**
     * Marks an empty optional in a shallow record hash.
     */
    private static final int EMPTY_MARKER = 0x454D5054;

    /**
     * Defines which runtime values are tree nodes.
     */
    @NotNull
    private final Class<N> nodeType;

    /**
     * Caller-authorized lookup capabilities in trial order.
     */
    @NotNull
    private final List<MethodHandles.Lookup> lookups;

    /**
     * Types whose assignable component values remain shallow data.
     */
    @NotNull
    private final List<Class<?>> leafTypes;

    /**
     * Caches one immutable layout per encountered runtime class for this adapter only.
     */
    @NotNull
    private final ClassValue<RecordLayout> layouts;

    /**
     * Shared immutable traversal facade over this shape.
     */
    @NotNull
    private final Traversal<N> traversal;

    /**
     * Shared immutable default rewriting facade over this shape.
     */
    @NotNull
    private final Rewriter<N> rewriter;

    /**
     * Creates an adapter from builder snapshots without computing any runtime-class layout.
     *
     * @param nodeType the common node type
     * @param lookups lookup capabilities in trial order
     * @param leafTypes configured leaf types
     */
    private RecordTrees(@NotNull final Class<N> nodeType,
            @NotNull final List<MethodHandles.Lookup> lookups,
            @NotNull final List<Class<?>> leafTypes) {
        this.nodeType = nodeType;
        this.lookups = lookups;
        this.leafTypes = leafTypes;
        this.layouts = new LayoutCache();
        this.traversal = Traversal.over(this);
        this.rewriter = Rewriter.over(this);
    }

    /**
     * Creates a record-tree adapter with one caller-supplied lookup and no configured leaf type.
     *
     * <p>Layout discovery remains lazy. The supplied lookup must reach every runtime record class encountered later;
     * use {@link #builder(Class)} when records span packages or selected node-shaped values must be leaves.
     *
     * @param <N> the common node type
     * @param nodeType the class or interface identifying node instances
     * @param lookup the caller's access capability
     * @return a new immutable adapter
     * @throws NullPointerException if {@code nodeType} or {@code lookup} is {@code null}
     * @throws IllegalArgumentException if {@code nodeType} is primitive or an array type
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "_, _ -> new", pure = true)
    public static <N> RecordTrees<N> of(@NotNull final Class<N> nodeType,
            @NotNull final MethodHandles.Lookup lookup) {
        return builder(nodeType).lookup(Objects.requireNonNull(lookup, "lookup")).build();
    }

    /**
     * Creates a mutable builder for multiple lookups and explicit leaf types.
     *
     * @param <N> the common node type
     * @param nodeType the class or interface identifying node instances
     * @return a new thread-confined builder
     * @throws NullPointerException if {@code nodeType} is {@code null}
     * @throws IllegalArgumentException if {@code nodeType} is primitive or an array type
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "_ -> new", pure = true)
    public static <N> Builder<N> builder(@NotNull final Class<N> nodeType) {
        return new Builder<>(requireNodeType(nodeType));
    }

    /**
     * Returns node-valued record components in declaration and container order.
     *
     * <p>Null components, null container elements and values that are not instances of the configured node type are
     * skipped. The result is a fresh unmodifiable list. A record component holding a mutable list violates the stable
     * child-list requirement if it changes during a traversal.
     *
     * @param node the node whose record components are inspected
     * @return a fresh unmodifiable list of child occurrences
     * @throws NullPointerException if {@code node} is {@code null}
     * @throws IllegalStateException if no supplied lookup can access the runtime record class
     * @throws RuntimeException if an overridden record accessor throws a runtime exception
     * @throws Error if an overridden record accessor throws an error
     */
    @NotNull
    @Unmodifiable
    @Override
    public List<? extends N> children(@NotNull final N node) {
        Objects.requireNonNull(node, "node");
        final RecordLayout layout = this.layout(node);
        if (layout.atomic()) {
            return List.of();
        }
        final List<N> result = new ArrayList<>();
        for (final Slot slot : layout.slots()) {
            final Object value = layout.value(slot, node);
            this.appendChildren(result, slot, value);
        }
        return result.isEmpty() ? List.of() : Collections.unmodifiableList(result);
    }

    /**
     * Reconstructs a record with positional child replacements and preserves identity when none changes.
     *
     * <p>Only positions reported by {@link #children(Object)} consume replacements. Null and non-node values keep their
     * container positions. Changed lists become immutable snapshots; a declared concrete list type that cannot hold
     * such a snapshot is rejected explicitly. Changed arrays use the declared component type rather than a covariant
     * runtime array type. A compact canonical constructor and an overridden accessor may normalize values or throw;
     * their runtime exceptions and errors propagate unchanged.
     *
     * @param node the node whose non-child record components are retained
     * @param children replacement child occurrences in document order
     * @return {@code node} when every replacement is identical, otherwise a newly constructed record
     * @throws NullPointerException if {@code node}, {@code children} or an element is {@code null}
     * @throws IllegalArgumentException if the child count differs, a replacement is incompatible with its component,
     *         or a declared list type cannot hold an immutable rebuilt list
     * @throws IllegalStateException if no supplied lookup can access the runtime record class
     * @throws RuntimeException if an accessor or canonical constructor throws a runtime exception
     * @throws Error if an accessor or canonical constructor throws an error
     */
    @NotNull
    @Override
    public N withChildren(@NotNull final N node, @NotNull final List<? extends N> children) {
        Objects.requireNonNull(node, "node");
        Objects.requireNonNull(children, "children");
        validateChildElements(children);
        final RecordLayout layout = this.layout(node);
        if (layout.atomic()) {
            if (!children.isEmpty()) {
                throw childCountFailure(node, children.size(), 0);
            }
            return node;
        }
        final Object[] values = this.values(layout, node);
        final int expected = this.childCount(layout, values);
        if (children.size() != expected) {
            throw childCountFailure(node, children.size(), expected);
        }
        final ReplacementState<N> state = new ReplacementState<>(
                this.nodeType, layout.type(), children, values.length);
        for (int index = 0; index < layout.slots().size(); index++) {
            final Slot slot = layout.slots().get(index);
            state.values[index] = state.replace(slot, values[index]);
        }
        if (!state.changed) {
            return node;
        }
        return this.castNode(layout.construct(state.values));
    }

    /**
     * Returns the cached traversal facade for the record shape.
     *
     * @return the same immutable traversal instance on every call
     */
    @NotNull
    @Contract(pure = true)
    public Traversal<N> traversal() {
        return this.traversal;
    }

    /**
     * Returns the cached default rewriting facade for the record shape.
     *
     * @return the same immutable rewriter instance on every call
     */
    @NotNull
    @Contract(pure = true)
    public Rewriter<N> rewriter() {
        return this.rewriter;
    }

    /**
     * Returns the class or interface used to recognize child values.
     *
     * @return the configured common node type
     */
    @NotNull
    @Contract(pure = true)
    public Class<N> nodeType() {
        return this.nodeType;
    }

    /**
     * Produces a deterministic indented record dump without recursive Java calls.
     *
     * <!-- @formatter:off -->
     * {@snippet lang=java id=recordTreesDump :
     * final Expr expression = new Add(new Num(1), new Neg(new Num(2)));
     * final String dump = TREES.dump(expression);
     * return dump;
     * }
     * <!-- @formatter:on -->
     *
     * <p>Every line, including the last, ends in {@code '\n'}. Record headers contain shallow leaf components in
     * declaration order; node-bearing components appear as indented lines. Atomic enum nodes use
     * {@code Type.CONSTANT}; other atomic nodes use {@link String#valueOf(Object)}. Arrays are rendered element-wise.
     *
     * @param root the root node
     * @return the complete dump text
     * @throws NullPointerException if {@code root} is {@code null}
     * @throws IllegalStateException if a class is inaccessible, a cycle occurs in the node graph or a nested
     *         object-array leaf, or the visit count exceeds {@link Integer#MAX_VALUE}
     * @throws RuntimeException if an accessor throws a runtime exception
     * @throws Error if an accessor throws an error
     */
    @NotNull
    public String dump(@NotNull final N root) {
        return this.dump(root, Cancellation.NONE);
    }

    /**
     * Produces a deterministic indented record dump with cooperative cancellation.
     *
     * <p>Cancellation is checked every 1,024 emitted node headers. Indentation makes a chain of depth {@code d}
     * produce a quadratic number of indentation characters.
     *
     * @param root the root node
     * @param cancellation the token checked at bounded intervals
     * @return the complete dump text with a final newline
     * @throws NullPointerException if {@code root} or {@code cancellation} is {@code null}
     * @throws CancelledException if cancellation is observed
     * @throws IllegalStateException if a class is inaccessible, a cycle occurs in the node graph or a nested
     *         object-array leaf, or the visit count exceeds {@link Integer#MAX_VALUE}
     * @throws RuntimeException if an accessor throws a runtime exception
     * @throws Error if an accessor throws an error
     */
    @NotNull
    public String dump(@NotNull final N root, @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(root, "root");
        Objects.requireNonNull(cancellation, "cancellation");
        final StringBuilder out = new StringBuilder();
        final ArrayDeque<DumpTask<N>> tasks = new ArrayDeque<>();
        final IdentityTable active = new IdentityTable(0);
        final StepCounter steps = new StepCounter(cancellation, "record dump");
        tasks.push(DumpTask.node(root, 0, ""));
        while (!tasks.isEmpty()) {
            final DumpTask<N> task = tasks.pop();
            if (task.leave) {
                active.remove(Objects.requireNonNull(task.node, "leave task node"));
                continue;
            }
            appendIndent(out, task.depth);
            if (task.node == null) {
                out.append(task.text).append('\n');
            } else {
                final N node = task.node;
                this.enterAcyclic(active, node);
                steps.step();
                out.append(task.text);
                this.appendHeader(out, node);
                out.append('\n');
                tasks.push(DumpTask.leave(node));
                this.pushSlotTasks(tasks, node, checkedDepth(task.depth));
            }
        }
        return out.toString();
    }

    /**
     * Compares two record trees structurally without recursive record equality on child nodes.
     *
     * <p>Identical references compare true immediately, including a cyclic object. Otherwise runtime classes, shallow
     * values and ordered child occurrences must all agree.
     *
     * @param first the first root
     * @param second the second root
     * @return {@code true} when the record trees are structurally equal
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalStateException if a runtime record class is inaccessible or a cycle occurs in the node graph
     *         or a nested object-array leaf
     * @throws RuntimeException if an overridden record accessor throws a runtime exception
     * @throws Error if an overridden record accessor throws an error
     */
    public boolean equal(@NotNull final N first, @NotNull final N second) {
        return this.equal(first, second, Cancellation.NONE);
    }

    /**
     * Compares two record trees structurally with cooperative cancellation.
     *
     * @param first the first root
     * @param second the second root
     * @param cancellation the token checked every 1,024 compared node pairs
     * @return {@code true} when the record trees are structurally equal
     * @throws NullPointerException if an argument is {@code null}
     * @throws CancelledException if cancellation is observed
     * @throws IllegalStateException if a runtime record class is inaccessible or a cycle occurs in the node graph
     *         or a nested object-array leaf
     * @throws RuntimeException if an overridden record accessor throws a runtime exception
     * @throws Error if an overridden record accessor throws an error
     */
    public boolean equal(@NotNull final N first,
            @NotNull final N second,
            @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(first, "first");
        Objects.requireNonNull(second, "second");
        Objects.requireNonNull(cancellation, "cancellation");
        if (sameIdentity(first, second)) {
            return true;
        }
        return this.equalAcyclic(first, second, cancellation);
    }

    /**
     * Computes an iterative structural hash for a record tree.
     *
     * <p>The hash is deterministic across JVM runs only when every leaf supplies a value-based stable
     * {@link Object#hashCode()} result. This framework guarantees that condition for {@code null}, strings,
     * characters, enum values, boxed primitives and arrays recursively containing only those values. Other leaf
     * classes contribute their own hash code; a leaf that inherits {@link Object#hashCode()} makes the result
     * identity-dependent across JVM runs.
     *
     * <p>For trees meeting that condition, the value is stable within a release and is not a persistent identifier.
     * Structurally equal trees have equal hashes; unequal trees may collide.
     *
     * @param root the root node
     * @return the structural hash
     * @throws NullPointerException if {@code root} is {@code null}
     * @throws IllegalStateException if a runtime record class is inaccessible or a cycle occurs in the node graph
     *         or a nested object-array leaf
     * @throws RuntimeException if an overridden record accessor throws a runtime exception
     * @throws Error if an overridden record accessor throws an error
     */
    public int hash(@NotNull final N root) {
        return this.hash(root, Cancellation.NONE);
    }

    /**
     * Computes an iterative structural hash with cooperative cancellation.
     *
     * <p>The hash is deterministic across JVM runs only when every leaf supplies a value-based stable
     * {@link Object#hashCode()} result. This framework guarantees that condition for {@code null}, strings,
     * characters, enum values, boxed primitives and arrays recursively containing only those values. Other leaf
     * classes contribute their own hash code; a leaf that inherits {@link Object#hashCode()} makes the result
     * identity-dependent across JVM runs.
     *
     * <p>For trees meeting that condition, the value is stable within a release and is not a persistent identifier.
     * Structurally equal trees have equal hashes; unequal trees may collide.
     *
     * @param root the root node
     * @param cancellation the token checked every 1,024 visited nodes
     * @return the structural hash
     * @throws NullPointerException if {@code root} or {@code cancellation} is {@code null}
     * @throws CancelledException if cancellation is observed
     * @throws IllegalStateException if a runtime record class is inaccessible or a cycle occurs in the node graph
     *         or a nested object-array leaf
     * @throws RuntimeException if an overridden record accessor throws a runtime exception
     * @throws Error if an overridden record accessor throws an error
     */
    public int hash(@NotNull final N root, @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(root, "root");
        Objects.requireNonNull(cancellation, "cancellation");
        return this.hashAcyclic(root, cancellation);
    }

    /**
     * Copies one record node without copying its children.
     *
     * <p>Every component is read through its accessor and passed to the canonical constructor. A zero-component record
     * therefore produces a distinct instance. An atomic non-record node, including an enum constant, is returned by
     * identity. A canonical constructor that normalizes inputs can make the copy differ from the source under the
     * user's own equality.
     *
     * @param node the node to copy shallowly
     * @return a new record instance, or {@code node} for an atomic class
     * @throws NullPointerException if {@code node} is {@code null}
     * @throws IllegalStateException if the runtime record class is inaccessible
     * @throws RuntimeException if an accessor or canonical constructor throws a runtime exception
     * @throws Error if an accessor or canonical constructor throws an error
     */
    @NotNull
    public N copy(@NotNull final N node) {
        Objects.requireNonNull(node, "node");
        final RecordLayout layout = this.layout(node);
        if (layout.atomic()) {
            return node;
        }
        return this.castNode(layout.construct(this.values(layout, node)));
    }

    /**
     * Removes repeated record-node identities from an acyclic graph without changing its structure.
     *
     * <!-- @formatter:off -->
     * {@snippet lang=java id=recordTreesUnshare :
     * final Expr shared = new Num(1);
     * final Expr expression = new Add(shared, shared);
     * final Expr unshared = TREES.unshare(expression);
     * return TREES.traversal().firstShared(expression) != null
     *         && TREES.traversal().firstShared(unshared) == null;
     * }
     * <!-- @formatter:on -->
     *
     * <p>A graph without sharing returns the original root. For each repeated record occurrence, the entire repeated
     * subtree receives fresh record instances. Atomic nodes cannot be copied and remain shared.
     *
     * @param root the root node
     * @return an equal root without shared record occurrences
     * @throws NullPointerException if {@code root} is {@code null}
     * @throws IllegalStateException if a class is inaccessible, the node graph contains a cycle or the visit
     *         count exceeds {@link Integer#MAX_VALUE}
     * @throws RuntimeException if an overridden record accessor throws a runtime exception
     * @throws Error if an overridden record accessor throws an error
     */
    @NotNull
    public N unshare(@NotNull final N root) {
        return this.unshare(root, Cancellation.NONE);
    }

    /**
     * Removes repeated record-node identities with cooperative cancellation.
     *
     * @param root the root node
     * @param cancellation the token checked every 1,024 visited occurrences
     * @return an equal root without shared record occurrences except atomic nodes
     * @throws NullPointerException if {@code root} or {@code cancellation} is {@code null}
     * @throws CancelledException if cancellation is observed
     * @throws IllegalStateException if a class is inaccessible, the node graph contains a cycle or the visit
     *         count exceeds {@link Integer#MAX_VALUE}
     * @throws RuntimeException if an overridden record accessor throws a runtime exception
     * @throws Error if an overridden record accessor throws an error
     */
    @NotNull
    public N unshare(@NotNull final N root, @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(root, "root");
        Objects.requireNonNull(cancellation, "cancellation");
        final StepCounter steps = new StepCounter(cancellation, "record unshare");
        final IdentityTable seen = new IdentityTable(0);
        final IdentityTable active = new IdentityTable(0);
        final List<UnshareFrame<N>> frames = new ArrayList<>();
        frames.add(this.unshareFrame(root, seen, active, steps));
        while (true) {
            final UnshareFrame<N> frame = frames.getLast();
            if (frame.cursor < frame.children.size()) {
                final int index = frame.cursor;
                frame.cursor++;
                final N child = checkedChild(frame.node, frame.children, index);
                frames.add(this.unshareFrame(child, seen, active, steps));
                continue;
            }
            final N result;
            if (frame.changed) {
                result = this.withChildren(frame.node, unsharedChildren(frame));
            } else if (frame.forceCopy) {
                result = this.copy(frame.node);
            } else {
                result = frame.node;
            }
            active.remove(frame.node);
            frames.removeLast();
            if (frames.isEmpty()) {
                return result;
            }
            this.integrateUnshared(frames.getLast(), result);
        }
    }

    /**
     * Returns a bounded configuration summary without computing a layout or rendering a tree.
     *
     * @return the node type, lookup count and configured leaf type names
     */
    @NotNull
    @Override
    public String toString() {
        return "RecordTrees[nodeType=" + this.nodeType.getName() + ", lookups=" + this.lookups.size()
                + ", leafTypes=" + classNames(this.leafTypes) + "]";
    }

    /**
     * Appends child occurrences from one classified component.
     *
     * @param out the destination child list
     * @param slot the component classification
     * @param value the nullable component value
     */
    private void appendChildren(@NotNull final List<N> out,
            @NotNull final Slot slot,
            @Nullable final Object value) {
        switch (slot.kind()) {
            case NODE -> this.appendIfNode(out, value);
            case LIST -> {
                if (value instanceof List<?> list) {
                    for (final Object element : list) {
                        this.appendIfNode(out, element);
                    }
                }
            }
            case OPTIONAL -> {
                if (value instanceof Optional<?> optional && optional.isPresent()) {
                    this.appendIfNode(out, optional.get());
                }
            }
            case ARRAY -> {
                if (value != null) {
                    final int length = Array.getLength(value);
                    for (int index = 0; index < length; index++) {
                        this.appendIfNode(out, Array.get(value, index));
                    }
                }
            }
            case LEAF -> {
                // Leaf components contribute no child occurrences.
            }
        }
    }

    /**
     * Adds a runtime value only when the configured node type accepts it.
     *
     * @param out the destination child list
     * @param value the nullable candidate
     */
    private void appendIfNode(@NotNull final List<N> out, @Nullable final Object value) {
        if (this.nodeType.isInstance(value)) {
            out.add(this.nodeType.cast(value));
        }
    }

    /**
     * Reads all record components exactly once in declaration order.
     *
     * @param layout the runtime record layout
     * @param node the accessor receiver
     * @return component values parallel to the layout slots
     */
    @NotNull
    private Object[] values(@NotNull final RecordLayout layout, @NotNull final N node) {
        final Object[] result = new Object[layout.slots().size()];
        for (int index = 0; index < layout.slots().size(); index++) {
            result[index] = layout.value(layout.slots().get(index), node);
        }
        return result;
    }

    /**
     * Counts child occurrences in an already-read component snapshot.
     *
     * @param layout the runtime record layout
     * @param values component values parallel to its slots
     * @return the number of positions that consume replacements
     */
    private int childCount(@NotNull final RecordLayout layout, @NotNull final Object[] values) {
        int result = 0;
        for (int index = 0; index < layout.slots().size(); index++) {
            final Slot slot = layout.slots().get(index);
            final Object value = values[index];
            result += switch (slot.kind()) {
                case NODE -> this.nodeType.isInstance(value) ? 1 : 0;
                case LIST -> countListNodes(value, this.nodeType);
                case OPTIONAL -> countOptionalNode(value, this.nodeType);
                case ARRAY -> countArrayNodes(value, this.nodeType);
                case LEAF -> 0;
            };
        }
        return result;
    }

    /**
     * Appends a runtime node header with declaration-ordered shallow leaves.
     *
     * @param out the destination builder
     * @param node the node being emitted
     */
    private void appendHeader(@NotNull final StringBuilder out, @NotNull final N node) {
        final RecordLayout layout = this.layout(node);
        if (layout.atomic()) {
            if (node instanceof Enum<?> enumValue) {
                out.append(enumValue.getDeclaringClass().getSimpleName()).append('.').append(enumValue.name());
            } else {
                out.append(String.valueOf(node));
            }
            return;
        }
        out.append(layout.type().getSimpleName());
        final StringBuilder leaves = new StringBuilder();
        for (final Slot slot : layout.slots()) {
            if (slot.kind() == RecordLayout.SlotKind.LEAF) {
                if (!leaves.isEmpty()) {
                    leaves.append(", ");
                }
                leaves.append(slot.name()).append('=');
                LeafValues.append(leaves, layout.value(slot, node));
            }
        }
        if (!leaves.isEmpty()) {
            out.append('(').append(leaves).append(')');
        }
    }

    /**
     * Pushes one node's non-leaf component lines in reverse order for stack-based forward emission.
     *
     * @param tasks the LIFO dump work stack
     * @param node the node whose component tasks are added
     * @param depth the component-line depth
     */
    private void pushSlotTasks(@NotNull final ArrayDeque<DumpTask<N>> tasks,
            @NotNull final N node,
            final int depth) {
        final RecordLayout layout = this.layout(node);
        if (layout.atomic()) {
            return;
        }
        for (int index = layout.slots().size() - 1; index >= 0; index--) {
            final Slot slot = layout.slots().get(index);
            final Object value = layout.value(slot, node);
            switch (slot.kind()) {
                case NODE -> this.pushNodeSlot(tasks, slot, value, depth);
                case LIST -> this.pushListSlot(tasks, slot, value, depth);
                case OPTIONAL -> this.pushOptionalSlot(tasks, slot, value, depth);
                case ARRAY -> this.pushArraySlot(tasks, slot, value, depth);
                case LEAF -> {
                    // Leaf values were emitted in the record header.
                }
            }
        }
    }

    /**
     * Pushes one direct-node component task.
     *
     * @param tasks the dump work stack
     * @param slot the component metadata
     * @param value the nullable component value
     * @param depth the line depth
     */
    private void pushNodeSlot(@NotNull final ArrayDeque<DumpTask<N>> tasks,
            @NotNull final Slot slot,
            @Nullable final Object value,
            final int depth) {
        if (value == null) {
            tasks.push(DumpTask.line(depth, slot.name() + ": null"));
        } else if (this.nodeType.isInstance(value)) {
            tasks.push(DumpTask.node(this.nodeType.cast(value), depth, slot.name() + ": "));
        } else {
            tasks.push(DumpTask.line(depth, slot.name() + "= " + leafText(value)));
        }
    }

    /**
     * Pushes one list component heading and its element tasks.
     *
     * @param tasks the dump work stack
     * @param slot the component metadata
     * @param value the nullable list value
     * @param depth the heading depth
     */
    private void pushListSlot(@NotNull final ArrayDeque<DumpTask<N>> tasks,
            @NotNull final Slot slot,
            @Nullable final Object value,
            final int depth) {
        if (value == null) {
            tasks.push(DumpTask.line(depth, slot.name() + ": null"));
            return;
        }
        final List<?> list = (List<?>) value;
        if (list.isEmpty()) {
            tasks.push(DumpTask.line(depth, slot.name() + ": []"));
            return;
        }
        final int elementDepth = checkedDepth(depth);
        for (int index = list.size() - 1; index >= 0; index--) {
            this.pushElement(tasks, list.get(index), elementDepth, index);
        }
        tasks.push(DumpTask.line(depth, slot.name() + ": [" + list.size() + "]"));
    }

    /**
     * Pushes one optional component task.
     *
     * @param tasks the dump work stack
     * @param slot the component metadata
     * @param value the nullable optional value
     * @param depth the line depth
     */
    private void pushOptionalSlot(@NotNull final ArrayDeque<DumpTask<N>> tasks,
            @NotNull final Slot slot,
            @Nullable final Object value,
            final int depth) {
        if (value == null) {
            tasks.push(DumpTask.line(depth, slot.name() + ": null"));
            return;
        }
        final Optional<?> optional = (Optional<?>) value;
        if (optional.isEmpty()) {
            tasks.push(DumpTask.line(depth, slot.name() + ": empty"));
            return;
        }
        final Object element = optional.get();
        if (this.nodeType.isInstance(element)) {
            tasks.push(DumpTask.node(this.nodeType.cast(element), depth, slot.name() + ": "));
        } else {
            tasks.push(DumpTask.line(depth, slot.name() + "= " + leafText(element)));
        }
    }

    /**
     * Pushes one array component heading and its element tasks.
     *
     * @param tasks the dump work stack
     * @param slot the component metadata
     * @param value the nullable array value
     * @param depth the heading depth
     */
    private void pushArraySlot(@NotNull final ArrayDeque<DumpTask<N>> tasks,
            @NotNull final Slot slot,
            @Nullable final Object value,
            final int depth) {
        if (value == null) {
            tasks.push(DumpTask.line(depth, slot.name() + ": null"));
            return;
        }
        final int length = Array.getLength(value);
        if (length == 0) {
            tasks.push(DumpTask.line(depth, slot.name() + ": []"));
            return;
        }
        final int elementDepth = checkedDepth(depth);
        for (int index = length - 1; index >= 0; index--) {
            this.pushElement(tasks, Array.get(value, index), elementDepth, index);
        }
        tasks.push(DumpTask.line(depth, slot.name() + ": [" + length + "]"));
    }

    /**
     * Pushes one indexed container element as a child node or shallow value line.
     *
     * @param tasks the dump work stack
     * @param element the nullable element
     * @param depth the element line depth
     * @param index the container index
     */
    private void pushElement(@NotNull final ArrayDeque<DumpTask<N>> tasks,
            @Nullable final Object element,
            final int depth,
            final int index) {
        if (element == null) {
            tasks.push(DumpTask.line(depth, "[" + index + "]= null"));
        } else if (this.nodeType.isInstance(element)) {
            tasks.push(DumpTask.node(this.nodeType.cast(element), depth, "[" + index + "]: "));
        } else {
            tasks.push(DumpTask.line(depth, "[" + index + "]= " + leafText(element)));
        }
    }

    /**
     * Compares two acyclic record trees with explicit ancestry tracking.
     *
     * @param first the first non-identical root
     * @param second the second non-identical root
     * @param cancellation the bounded-interval cancellation token
     * @return {@code true} when every corresponding position agrees
     * @throws IllegalStateException if either graph contains a cycle
     */
    private boolean equalAcyclic(@NotNull final N first,
            @NotNull final N second,
            @NotNull final Cancellation cancellation) {
        final IdentityTable activeFirst = new IdentityTable(0);
        final IdentityTable activeSecond = new IdentityTable(0);
        final StepCounter steps = new StepCounter(cancellation, "record equality");
        final List<EqualityFrame<N>> frames = new ArrayList<>();
        final EqualityFrame<N> root = this.equalityFrame(first, second, activeFirst, activeSecond, steps);
        if (root == null) {
            return false;
        }
        frames.add(root);
        while (!frames.isEmpty()) {
            final EqualityFrame<N> frame = frames.getLast();
            if (frame.cursor == frame.firstChildren.size()) {
                activeFirst.remove(frame.first);
                activeSecond.remove(frame.second);
                frames.removeLast();
                continue;
            }
            final int index = frame.cursor;
            frame.cursor++;
            final N left = checkedChild(frame.first, frame.firstChildren, index);
            final N right = checkedChild(frame.second, frame.secondChildren, index);
            final EqualityFrame<N> child = this.equalityFrame(left, right, activeFirst, activeSecond, steps);
            if (child == null) {
                return false;
            }
            frames.add(child);
        }
        return true;
    }

    /**
     * Enters one paired equality position after validating shallow data and child counts.
     *
     * @param first the first entering node
     * @param second the second entering node
     * @param activeFirst the first graph's active ancestor identities
     * @param activeSecond the second graph's active ancestor identities
     * @param steps the operation visit counter
     * @return the entered frame, or {@code null} when shallow data or child counts differ
     * @throws IllegalStateException if either entering node is already an ancestor
     */
    @Nullable
    private EqualityFrame<N> equalityFrame(@NotNull final N first,
            @NotNull final N second,
            @NotNull final IdentityTable activeFirst,
            @NotNull final IdentityTable activeSecond,
            @NotNull final StepCounter steps) {
        this.enterAcyclic(activeFirst, first);
        if (activeSecond.orderOf(second) != IdentityTable.ABSENT) {
            activeFirst.remove(first);
            throw cyclicNodeFailure();
        }
        activeSecond.add(second, null);
        steps.step();
        if (!this.shallowEqual(first, second)) {
            activeFirst.remove(first);
            activeSecond.remove(second);
            return null;
        }
        final List<? extends N> firstChildren = this.children(first);
        final List<? extends N> secondChildren = this.children(second);
        if (firstChildren.size() != secondChildren.size()) {
            activeFirst.remove(first);
            activeSecond.remove(second);
            return null;
        }
        return new EqualityFrame<>(first, second, firstChildren, secondChildren);
    }

    /**
     * Computes an acyclic structural hash in postorder while tracking active ancestors.
     *
     * @param root the root node
     * @param cancellation the bounded-interval cancellation token
     * @return the structural hash
     * @throws IllegalStateException if the graph contains a cycle
     */
    private int hashAcyclic(@NotNull final N root, @NotNull final Cancellation cancellation) {
        final IdentityTable active = new IdentityTable(0);
        final StepCounter steps = new StepCounter(cancellation, "record hash");
        final List<HashFrame<N>> frames = new ArrayList<>();
        frames.add(this.hashFrame(root, active, steps));
        while (true) {
            final HashFrame<N> frame = frames.getLast();
            if (frame.cursor < frame.children.size()) {
                final int index = frame.cursor;
                frame.cursor++;
                final N child = checkedChild(frame.node, frame.children, index);
                frames.add(this.hashFrame(child, active, steps));
                continue;
            }
            steps.step();
            int result = this.shallowHash(frame.node);
            for (final int childHash : frame.childHashes) {
                result = 31 * result + childHash;
            }
            active.remove(frame.node);
            frames.removeLast();
            if (frames.isEmpty()) {
                return result;
            }
            frames.getLast().childHashes[frames.getLast().cursor - 1] = result;
        }
    }

    /**
     * Enters one postorder hash position.
     *
     * @param node the entering node
     * @param active the active ancestor identities
     * @param steps the operation visit counter
     * @return the initialized frame
     * @throws IllegalStateException if the node is already an ancestor
     */
    @NotNull
    private HashFrame<N> hashFrame(@NotNull final N node,
            @NotNull final IdentityTable active,
            @NotNull final StepCounter steps) {
        this.enterAcyclic(active, node);
        steps.step();
        return new HashFrame<>(node, this.children(node));
    }

    /**
     * Registers a node as active after rejecting an ancestor back-edge.
     *
     * @param active the identity set of active ancestors
     * @param node the entering node
     * @throws IllegalStateException if the node is already an ancestor
     */
    private void enterAcyclic(@NotNull final IdentityTable active, @NotNull final N node) {
        if (active.orderOf(node) != IdentityTable.ABSENT) {
            throw cyclicNodeFailure();
        }
        active.add(node, null);
    }

    /**
     * Returns the common failure for a cycle that cannot be processed as a tree.
     *
     * @return the cycle failure
     */
    @NotNull
    private static IllegalStateException cyclicNodeFailure() {
        return new IllegalStateException("record tree operations require an acyclic node graph");
    }

    /**
     * Compares shallow data while leaving node-valued positions for the structural traversal.
     *
     * @param first the first node at a paired position
     * @param second the second node at a paired position
     * @return {@code true} when runtime class and non-child data agree
     */
    private boolean shallowEqual(@NotNull final N first, @NotNull final N second) {
        if (first.getClass() != second.getClass()) {
            return false;
        }
        final RecordLayout layout = this.layout(first);
        if (layout.atomic()) {
            return first.equals(second);
        }
        for (final Slot slot : layout.slots()) {
            final Object left = layout.value(slot, first);
            final Object right = layout.value(slot, second);
            if (!this.slotEqual(slot, left, right)) {
                return false;
            }
        }
        return true;
    }

    /**
     * Compares one slot's shallow values without descending into node instances.
     *
     * @param slot the component classification
     * @param first the first nullable component value
     * @param second the second nullable component value
     * @return {@code true} when the shallow values and child positions align
     */
    private boolean slotEqual(@NotNull final Slot slot,
            @Nullable final Object first,
            @Nullable final Object second) {
        return switch (slot.kind()) {
            case LEAF -> LeafValues.equal(first, second);
            case NODE -> this.elementEqual(first, second);
            case LIST -> this.listEqual(first, second);
            case OPTIONAL -> this.optionalEqual(first, second);
            case ARRAY -> this.arrayEqual(first, second);
        };
    }

    /**
     * Compares one potential child position, deferring two actual nodes to structural traversal.
     *
     * @param first the first nullable value
     * @param second the second nullable value
     * @return {@code true} when node status agrees and any non-node values are equal
     */
    private boolean elementEqual(@Nullable final Object first, @Nullable final Object second) {
        final boolean firstNode = this.nodeType.isInstance(first);
        final boolean secondNode = this.nodeType.isInstance(second);
        return firstNode == secondNode && (firstNode || LeafValues.equal(first, second));
    }

    /**
     * Compares list shape and shallow non-node elements.
     *
     * @param first the first nullable list
     * @param second the second nullable list
     * @return {@code true} when lengths and potential child positions align
     */
    private boolean listEqual(@Nullable final Object first, @Nullable final Object second) {
        if (first == null) {
            return second == null;
        }
        if (second == null) {
            return false;
        }
        final List<?> left = (List<?>) first;
        final List<?> right = (List<?>) second;
        if (left.size() != right.size()) {
            return false;
        }
        for (int index = 0; index < left.size(); index++) {
            if (!this.elementEqual(left.get(index), right.get(index))) {
                return false;
            }
        }
        return true;
    }

    /**
     * Compares optional presence and a present potential child value.
     *
     * @param first the first nullable optional
     * @param second the second nullable optional
     * @return {@code true} when nullness, presence and shallow values align
     */
    private boolean optionalEqual(@Nullable final Object first, @Nullable final Object second) {
        if (first == null) {
            return second == null;
        }
        if (second == null) {
            return false;
        }
        final Optional<?> left = (Optional<?>) first;
        final Optional<?> right = (Optional<?>) second;
        if (left.isPresent() != right.isPresent()) {
            return false;
        }
        return left.isEmpty() || this.elementEqual(left.get(), right.get());
    }

    /**
     * Compares array length and shallow non-node elements.
     *
     * @param first the first nullable array
     * @param second the second nullable array
     * @return {@code true} when lengths and potential child positions align
     */
    private boolean arrayEqual(@Nullable final Object first, @Nullable final Object second) {
        if (first == null) {
            return second == null;
        }
        if (second == null) {
            return false;
        }
        final int leftLength = Array.getLength(first);
        if (leftLength != Array.getLength(second)) {
            return false;
        }
        for (int index = 0; index < leftLength; index++) {
            if (!this.elementEqual(Array.get(first, index), Array.get(second, index))) {
                return false;
            }
        }
        return true;
    }

    /**
     * Computes one node's class- and shallow-data hash before child hashes are folded.
     *
     * <p>Container size or state is folded first, followed by one marker or leaf hash per element in document order.
     * Child node hashes are added later by {@link Traversal#structuralHash(Object, java.util.function.ToIntFunction)}.
     *
     * @param node the node being hashed
     * @return the shallow deterministic hash
     */
    private int shallowHash(@NotNull final N node) {
        final RecordLayout layout = this.layout(node);
        if (layout.atomic()) {
            return LeafValues.hash(node);
        }
        int result = node.getClass().getName().hashCode();
        for (final Slot slot : layout.slots()) {
            final Object value = layout.value(slot, node);
            switch (slot.kind()) {
                case LEAF -> result = 31 * result + LeafValues.hash(value);
                case NODE -> result = 31 * result + this.elementHash(value);
                case LIST -> {
                    if (value == null) {
                        result = 31 * result + NULL_MARKER;
                    } else {
                        final List<?> list = (List<?>) value;
                        result = 31 * result + list.size();
                        for (final Object element : list) {
                            result = 31 * result + this.elementHash(element);
                        }
                    }
                }
                case OPTIONAL -> {
                    if (value == null) {
                        result = 31 * result + NULL_MARKER;
                    } else {
                        final Optional<?> optional = (Optional<?>) value;
                        result = 31 * result
                                + (optional.isEmpty() ? EMPTY_MARKER : this.elementHash(optional.get()));
                    }
                }
                case ARRAY -> {
                    if (value == null) {
                        result = 31 * result + NULL_MARKER;
                    } else {
                        final int length = Array.getLength(value);
                        result = 31 * result + length;
                        for (int index = 0; index < length; index++) {
                            result = 31 * result + this.elementHash(Array.get(value, index));
                        }
                    }
                }
            }
        }
        return result;
    }

    /**
     * Hashes a potential child as a marker or shallow leaf value.
     *
     * @param value the nullable candidate
     * @return the node marker or leaf hash
     */
    private int elementHash(@Nullable final Object value) {
        return this.nodeType.isInstance(value) ? NODE_MARKER : LeafValues.hash(value);
    }

    /**
     * Creates one postorder unsharing frame and records whether the occurrence repeats.
     *
     * @param node the occurrence entering the walk
     * @param seen identity set of earlier entered occurrences
     * @param active identity set of active ancestor occurrences
     * @param steps the visit counter
     * @return a fresh unsharing frame
     */
    @NotNull
    private UnshareFrame<N> unshareFrame(@NotNull final N node,
            @NotNull final IdentityTable seen,
            @NotNull final IdentityTable active,
            @NotNull final StepCounter steps) {
        this.enterAcyclic(active, node);
        steps.step();
        final boolean forceCopy = seen.orderOf(node) != IdentityTable.ABSENT;
        if (!forceCopy) {
            seen.add(node, null);
        }
        return new UnshareFrame<>(node, this.children(node), forceCopy);
    }

    /**
     * Stores one completed unshared child in its parent frame.
     *
     * @param parent the active parent frame
     * @param result the completed child result
     */
    private void integrateUnshared(@NotNull final UnshareFrame<N> parent, @NotNull final N result) {
        final int index = parent.cursor - 1;
        final N previous = checkedChild(parent.node, parent.children, index);
        parent.newChildren[index] = result;
        if (!sameIdentity(previous, result)) {
            parent.changed = true;
        }
    }

    /**
     * Returns the lazily cached layout for one node's runtime class.
     *
     * @param node the runtime-class source
     * @return the adapter-local layout
     */
    @NotNull
    private RecordLayout layout(@NotNull final N node) {
        return this.layouts.get(node.getClass());
    }

    /**
     * Casts a constructed record through the configured node type and explains a broken record-family contract.
     *
     * @param value the constructor result
     * @return the typed node
     * @throws IllegalStateException if the result is not an instance of the configured node type
     */
    @NotNull
    private N castNode(@NotNull final Object value) {
        if (!this.nodeType.isInstance(value)) {
            throw new IllegalStateException("record constructor returned " + value.getClass().getName()
                    + ", which is not an instance of node type " + this.nodeType.getName());
        }
        return this.nodeType.cast(value);
    }

    /**
     * Validates and returns a common node type suitable for record-family adaptation.
     *
     * @param <N> the common node type
     * @param nodeType the candidate class
     * @return the same validated class
     * @throws NullPointerException if {@code nodeType} is {@code null}
     * @throws IllegalArgumentException if it is primitive or an array type
     */
    @NotNull
    private static <N> Class<N> requireNodeType(@NotNull final Class<N> nodeType) {
        Objects.requireNonNull(nodeType, "nodeType");
        if (nodeType.isPrimitive() || nodeType.isArray()) {
            throw new IllegalArgumentException(
                    "nodeType " + nodeType.getName() + " must be a class or interface");
        }
        return nodeType;
    }

    /**
     * Rejects a null replacement element before any record accessor or constructor is invoked.
     *
     * @param children replacement child occurrences
     * @throws NullPointerException if an element is {@code null}
     */
    private static void validateChildElements(@NotNull final List<?> children) {
        for (int index = 0; index < children.size(); index++) {
            if (children.get(index) == null) {
                throw new NullPointerException("children contains null at index " + index);
            }
        }
    }

    /**
     * Counts runtime node instances in a nullable list component.
     *
     * @param value the nullable list value
     * @param nodeType the common node type
     * @return the number of recognized node elements
     */
    private static int countListNodes(@Nullable final Object value, @NotNull final Class<?> nodeType) {
        if (value == null) {
            return 0;
        }
        int result = 0;
        for (final Object element : (List<?>) value) {
            if (nodeType.isInstance(element)) {
                result++;
            }
        }
        return result;
    }

    /**
     * Counts the potential node inside a nullable optional component.
     *
     * @param value the nullable optional value
     * @param nodeType the common node type
     * @return one for a present recognized node, otherwise zero
     */
    private static int countOptionalNode(@Nullable final Object value, @NotNull final Class<?> nodeType) {
        if (!(value instanceof Optional<?> optional) || optional.isEmpty()) {
            return 0;
        }
        return nodeType.isInstance(optional.get()) ? 1 : 0;
    }

    /**
     * Counts runtime node instances in a nullable array component.
     *
     * @param value the nullable array value
     * @param nodeType the common node type
     * @return the number of recognized node elements
     */
    private static int countArrayNodes(@Nullable final Object value, @NotNull final Class<?> nodeType) {
        if (value == null) {
            return 0;
        }
        int result = 0;
        final int length = Array.getLength(value);
        for (int index = 0; index < length; index++) {
            if (nodeType.isInstance(Array.get(value, index))) {
                result++;
            }
        }
        return result;
    }

    /**
     * Creates a child-count contract failure with the node class and both counts.
     *
     * @param node the node being rebuilt
     * @param actual the supplied replacement count
     * @param expected the current child count
     * @return the failure ready to throw
     */
    @NotNull
    private static IllegalArgumentException childCountFailure(@NotNull final Object node,
            final int actual,
            final int expected) {
        return new IllegalArgumentException("record class " + node.getClass().getName() + " has " + expected
                + " children but received " + actual + " replacements");
    }

    /**
     * Renders a shallow value through the shared deterministic leaf rules.
     *
     * @param value the nullable leaf value
     * @return the rendered leaf text
     */
    @NotNull
    private static String leafText(@Nullable final Object value) {
        final StringBuilder result = new StringBuilder();
        LeafValues.append(result, value);
        return result.toString();
    }

    /**
     * Appends two spaces per nesting level without platform-dependent line handling.
     *
     * @param out the dump destination
     * @param depth the non-negative nesting depth
     */
    private static void appendIndent(@NotNull final StringBuilder out, final int depth) {
        for (int index = 0; index < depth; index++) {
            out.append("  ");
        }
    }

    /**
     * Increments a dump depth without integer wraparound.
     *
     * @param depth the current non-negative depth
     * @return the next depth
     * @throws IllegalStateException if the depth is already {@link Integer#MAX_VALUE}
     */
    private static int checkedDepth(final int depth) {
        if (depth == Integer.MAX_VALUE) {
            throw new IllegalStateException("the record dump nesting depth exceeds " + Integer.MAX_VALUE);
        }
        return depth + 1;
    }

    /**
     * Reads one validated child occurrence and explains a shape-contract null.
     *
     * @param <N> the node type
     * @param parent the parent node used in the message
     * @param children the stable child list
     * @param index the child index
     * @return the non-null child
     * @throws NullPointerException if the selected child is {@code null}
     */
    @NotNull
    private static <N> N checkedChild(@NotNull final N parent,
            @NotNull final List<? extends N> children,
            final int index) {
        final N child = children.get(index);
        if (child == null) {
            throw new NullPointerException("record tree returned a null child at index " + index
                    + " of a node of type " + parent.getClass().getName());
        }
        return child;
    }

    /**
     * Copies completed unsharing children into a typed list.
     *
     * @param <N> the node type
     * @param frame the completed changed frame
     * @return replacement children in document order
     */
    @NotNull
    @SuppressWarnings("unchecked")
    private static <N> List<N> unsharedChildren(@NotNull final UnshareFrame<N> frame) {
        final List<N> result = new ArrayList<>(frame.newChildren.length);
        for (final Object child : frame.newChildren) {
            result.add((N) child);
        }
        return result;
    }

    /**
     * Formats classes as fully qualified names in insertion order.
     *
     * @param types the configured class list
     * @return a bounded bracketed name list
     */
    @NotNull
    private static String classNames(@NotNull final List<Class<?>> types) {
        final StringBuilder result = new StringBuilder("[");
        for (int index = 0; index < types.size(); index++) {
            if (index > 0) {
                result.append(", ");
            }
            result.append(types.get(index).getName());
        }
        return result.append(']').toString();
    }

    /**
     * Compares references by identity without invoking record equality.
     *
     * @param first the first nullable reference
     * @param second the second nullable reference
     * @return {@code true} only for the same reference
     */
    @SuppressWarnings("ReferenceEquality")
    private static boolean sameIdentity(@Nullable final Object first, @Nullable final Object second) {
        return first == second;
    }

    /**
     * Builds reusable record-tree adapters while confined to one thread.
     *
     * <h2>Example</h2>
     * <!-- @formatter:off -->
     * {@snippet lang=java id=recordTreesBuilder :
     * final RecordTrees<Expr> trees = RecordTrees.builder(Expr.class)
     *         .lookup(MethodHandles.publicLookup())
     *         .lookup(MethodHandles.lookup())
     *         .leafType(Span.class)
     *         .build();
     * return trees;
     * }
     * <!-- @formatter:on -->
     *
     * <p>Lookups are tried in insertion order and duplicates are retained. Leaf types also retain insertion order and
     * win over node and container classification. Each {@link #build()} snapshots the current lists into a distinct
     * immutable adapter with its own layout cache; the builder remains reusable.
     *
     * @param <N> the common node type
     * @author Erik Pförtner
     * @since 0.1.0
     * @see RecordTrees#of(Class, MethodHandles.Lookup)
     */
    public static final class Builder<N> {

        /**
         * Common node type already validated by the enclosing factory.
         */
        @NotNull
        private final Class<N> nodeType;

        /**
         * Mutable lookup sequence in caller insertion order.
         */
        @NotNull
        private final List<MethodHandles.Lookup> lookups = new ArrayList<>();

        /**
         * Mutable leaf-type sequence in caller insertion order.
         */
        @NotNull
        private final List<Class<?>> leafTypes = new ArrayList<>();

        /**
         * Starts an empty thread-confined configuration.
         *
         * @param nodeType the validated common node type
         */
        private Builder(@NotNull final Class<N> nodeType) {
            this.nodeType = nodeType;
        }

        /**
         * Appends a caller-supplied lookup capability.
         *
         * <p>Duplicates are retained. Runtime record layouts try lookups in this order until one can access the class,
         * all component accessors and the canonical constructor.
         *
         * @param lookup the access capability to append
         * @return this builder
         * @throws NullPointerException if {@code lookup} is {@code null}
         */
        @NotNull
        @CheckReturnValue
        @Contract(value = "_ -> this", mutates = "this")
        public Builder<N> lookup(@NotNull final MethodHandles.Lookup lookup) {
            this.lookups.add(Objects.requireNonNull(lookup, "lookup"));
            return this;
        }

        /**
         * Appends a type whose assignable component values are always shallow leaves.
         *
         * <p>Leaf classification precedes every node and container rule, so naming a node subtype deliberately hides
         * values of that subtype from traversal.
         *
         * @param type the leaf supertype to append
         * @return this builder
         * @throws NullPointerException if {@code type} is {@code null}
         */
        @NotNull
        @CheckReturnValue
        @Contract(value = "_ -> this", mutates = "this")
        public Builder<N> leafType(@NotNull final Class<?> type) {
            this.leafTypes.add(Objects.requireNonNull(type, "type"));
            return this;
        }

        /**
         * Builds a distinct immutable adapter from snapshots of the current configuration.
         *
         * @return a new record-tree adapter with an independent layout cache
         * @throws IllegalStateException if no lookup has been added
         */
        @NotNull
        @CheckReturnValue
        @Contract(value = "-> new", pure = true)
        public RecordTrees<N> build() {
            if (this.lookups.isEmpty()) {
                throw new IllegalStateException(
                        "at least one lookup is required; call lookup(MethodHandles.lookup())");
            }
            return new RecordTrees<>(this.nodeType, List.copyOf(this.lookups), List.copyOf(this.leafTypes));
        }

        /**
         * Returns a bounded summary of the mutable configuration.
         *
         * @return the node type, lookup count and configured leaf type names
         */
        @NotNull
        @Override
        public String toString() {
            return "RecordTrees.Builder[nodeType=" + this.nodeType.getName() + ", lookups=" + this.lookups.size()
                    + ", leafTypes=" + classNames(this.leafTypes) + "]";
        }
    }

    /**
     * Applies positional replacements to one record's already-read component values.
     *
     * @param <N> the common node type
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class ReplacementState<N> {

        /**
         * Runtime class required of every supplied replacement.
         */
        @NotNull
        private final Class<N> nodeType;

        /**
         * Record class named in compatibility failures.
         */
        @NotNull
        private final Class<?> recordType;

        /**
         * Positional replacement child occurrences.
         */
        @NotNull
        private final List<? extends N> replacements;

        /**
         * New record component values parallel to layout slots.
         */
        @NotNull
        private final Object[] values;

        /**
         * Index of the next replacement child occurrence.
         */
        private int cursor;

        /**
         * Reports whether any replacement differs by identity.
         */
        private boolean changed;

        /**
         * Creates an empty component result buffer for one rebuild.
         *
         * @param nodeType the common node type
         * @param recordType the runtime record class
         * @param replacements positional replacement children
         * @param componentCount the number of record components
         */
        private ReplacementState(@NotNull final Class<N> nodeType,
                @NotNull final Class<?> recordType,
                @NotNull final List<? extends N> replacements,
                final int componentCount) {
            this.nodeType = nodeType;
            this.recordType = recordType;
            this.replacements = replacements;
            this.values = new Object[componentCount];
        }

        /**
         * Rebuilds one component according to its slot classification.
         *
         * @param slot the component metadata
         * @param value the old nullable component value
         * @return the old or rebuilt component value
         */
        @Nullable
        private Object replace(@NotNull final Slot slot, @Nullable final Object value) {
            return switch (slot.kind()) {
                case NODE -> this.replaceNode(slot, value);
                case LIST -> this.replaceList(slot, value);
                case OPTIONAL -> this.replaceOptional(slot, value);
                case ARRAY -> this.replaceArray(slot, value);
                case LEAF -> value;
            };
        }

        /**
         * Replaces one direct node component only when its old value is a recognized node.
         *
         * @param slot the component metadata
         * @param value the old nullable component value
         * @return the old value or positional replacement
         */
        @Nullable
        private Object replaceNode(@NotNull final Slot slot, @Nullable final Object value) {
            if (!this.nodeType.isInstance(value)) {
                return value;
            }
            final N replacement = this.next(slot, slot.rawType());
            if (!sameIdentity(value, replacement)) {
                this.changed = true;
                return replacement;
            }
            return value;
        }

        /**
         * Replaces recognized node elements while preserving null and non-node list positions.
         *
         * @param slot the component metadata
         * @param value the nullable old list
         * @return the original list or an immutable rebuilt list
         * @throws IllegalArgumentException if the declared raw list type cannot hold the immutable rebuilt list
         */
        @Nullable
        private Object replaceList(@NotNull final Slot slot, @Nullable final Object value) {
            if (value == null) {
                return null;
            }
            final List<?> original = (List<?>) value;
            final List<Object> elements = new ArrayList<>(original);
            final boolean[] slotChanged = {false};
            for (int index = 0; index < original.size(); index++) {
                final Object element = original.get(index);
                if (this.nodeType.isInstance(element)) {
                    final N replacement = this.next(slot, Objects.requireNonNull(slot.elementType(), "elementType"));
                    if (!sameIdentity(element, replacement)) {
                        elements.set(index, replacement);
                        slotChanged[0] = true;
                    }
                }
            }
            if (!slotChanged[0]) {
                return value;
            }
            final List<Object> rebuilt = containsNull(elements)
                    ? Collections.unmodifiableList(new ArrayList<>(elements))
                    : List.copyOf(elements);
            if (!slot.rawType().isInstance(rebuilt)) {
                throw new IllegalArgumentException("record class " + this.recordType.getName() + " component "
                        + slot.name() + " declares " + slot.rawType().getName()
                        + ", which cannot hold the immutable rebuilt list type " + rebuilt.getClass().getName());
            }
            this.changed = true;
            return rebuilt;
        }

        /**
         * Replaces a present recognized optional value.
         *
         * @param slot the component metadata
         * @param value the nullable old optional
         * @return the original optional or one containing the positional replacement
         */
        @Nullable
        private Object replaceOptional(@NotNull final Slot slot, @Nullable final Object value) {
            if (!(value instanceof Optional<?> optional) || optional.isEmpty()
                    || !this.nodeType.isInstance(optional.get())) {
                return value;
            }
            final Object old = optional.get();
            final N replacement = this.next(slot, Objects.requireNonNull(slot.elementType(), "elementType"));
            if (sameIdentity(old, replacement)) {
                return value;
            }
            this.changed = true;
            return Optional.of(replacement);
        }

        /**
         * Replaces recognized array elements and allocates with the declared component type when changed.
         *
         * @param slot the component metadata
         * @param value the nullable old array
         * @return the original array or a rebuilt declared-component array
         */
        @Nullable
        private Object replaceArray(@NotNull final Slot slot, @Nullable final Object value) {
            if (value == null) {
                return null;
            }
            final int length = Array.getLength(value);
            final Object[] elements = new Object[length];
            final boolean[] slotChanged = {false};
            final Class<?> elementType = Objects.requireNonNull(slot.elementType(), "elementType");
            for (int index = 0; index < length; index++) {
                final Object element = Array.get(value, index);
                if (this.nodeType.isInstance(element)) {
                    final N replacement = this.next(slot, elementType);
                    elements[index] = replacement;
                    if (!sameIdentity(element, replacement)) {
                        slotChanged[0] = true;
                    }
                } else {
                    elements[index] = element;
                }
            }
            if (!slotChanged[0]) {
                return value;
            }
            final Object rebuilt = Array.newInstance(elementType, length);
            for (int index = 0; index < length; index++) {
                Array.set(rebuilt, index, elements[index]);
            }
            this.changed = true;
            return rebuilt;
        }

        /**
         * Consumes and validates the next positional replacement.
         *
         * @param slot the component receiving the replacement
         * @param expectedType the declared direct or element type
         * @return the compatible non-null replacement
         * @throws IllegalArgumentException if the replacement is not a node or cannot inhabit the declared type
         */
        @NotNull
        private N next(@NotNull final Slot slot, @NotNull final Class<?> expectedType) {
            final int index = this.cursor;
            final N replacement = this.replacements.get(index);
            this.cursor++;
            if (!this.nodeType.isInstance(replacement) || !expectedType.isInstance(replacement)) {
                throw new IllegalArgumentException("record class " + this.recordType.getName() + " component "
                        + slot.name() + " cannot accept child replacement at index " + index + " of type "
                        + replacement.getClass().getName() + "; expected node type " + this.nodeType.getName()
                        + " compatible with " + expectedType.getName());
            }
            return replacement;
        }

        /**
         * Reports whether a rebuilt list must use the null-tolerant unmodifiable wrapper.
         *
         * @param values the rebuilt mutable element list
         * @return {@code true} when any element is {@code null}
         */
        private static boolean containsNull(@NotNull final List<?> values) {
            for (final Object value : values) {
                if (value == null) {
                    return true;
                }
            }
            return false;
        }
    }

    /**
     * Holds one active paired equality position.
     *
     * @param <N> the common node type
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class EqualityFrame<N> {

        /**
         * First node at the paired position.
         */
        @NotNull
        private final N first;

        /**
         * Second node at the paired position.
         */
        @NotNull
        private final N second;

        /**
         * First node's stable child occurrences.
         */
        @NotNull
        private final List<? extends N> firstChildren;

        /**
         * Second node's stable child occurrences.
         */
        @NotNull
        private final List<? extends N> secondChildren;

        /**
         * Index of the next child pair to enter.
         */
        private int cursor;

        /**
         * Creates one paired equality frame.
         *
         * @param first the first node
         * @param second the second node
         * @param firstChildren the first node's children
         * @param secondChildren the second node's children
         */
        private EqualityFrame(@NotNull final N first,
                @NotNull final N second,
                @NotNull final List<? extends N> firstChildren,
                @NotNull final List<? extends N> secondChildren) {
            this.first = first;
            this.second = second;
            this.firstChildren = firstChildren;
            this.secondChildren = secondChildren;
        }
    }

    /**
     * Holds one active postorder structural-hash position.
     *
     * @param <N> the common node type
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class HashFrame<N> {

        /**
         * Node whose child hashes are pending.
         */
        @NotNull
        private final N node;

        /**
         * Stable child occurrences in document order.
         */
        @NotNull
        private final List<? extends N> children;

        /**
         * Completed child hashes parallel to {@link #children}.
         */
        @NotNull
        private final int[] childHashes;

        /**
         * Index of the next child to enter.
         */
        private int cursor;

        /**
         * Creates one postorder hash frame.
         *
         * @param node the entered node
         * @param children its stable child occurrences
         */
        private HashFrame(@NotNull final N node, @NotNull final List<? extends N> children) {
            this.node = node;
            this.children = children;
            this.childHashes = new int[children.size()];
        }
    }

    /**
     * Represents one pending dump line or node header.
     *
     * @param <N> the common node type
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class DumpTask<N> {

        /**
         * Node to render, or {@code null} for a complete text line.
         */
        @Nullable
        private final N node;

        /**
         * Node prefix or complete non-node line text.
         */
        @NotNull
        private final String text;

        /**
         * Two-space indentation depth.
         */
        private final int depth;

        /**
         * Reports whether this task removes a completed node from active ancestry.
         */
        private final boolean leave;

        /**
         * Creates one immutable dump task.
         *
         * @param node the nullable node distinguishing a node task from a line task
         * @param text the prefix or line text
         * @param depth the indentation depth
         * @param leave whether this is a completed-node task
         */
        private DumpTask(@Nullable final N node, @NotNull final String text, final int depth, final boolean leave) {
            this.node = node;
            this.text = text;
            this.depth = depth;
            this.leave = leave;
        }

        /**
         * Creates a node-header task.
         *
         * @param <N> the common node type
         * @param node the node to render
         * @param depth the indentation depth
         * @param prefix the text before the node header
         * @return the node task
         */
        @NotNull
        private static <N> DumpTask<N> node(@NotNull final N node,
                final int depth,
                @NotNull final String prefix) {
            return new DumpTask<>(node, prefix, depth, false);
        }

        /**
         * Creates a complete non-node line task.
         *
         * @param <N> the common node type
         * @param depth the indentation depth
         * @param text the line text without indentation or newline
         * @return the line task
         */
        @NotNull
        private static <N> DumpTask<N> line(final int depth, @NotNull final String text) {
            return new DumpTask<>(null, text, depth, false);
        }

        /**
         * Creates a task that completes an entered node after all descendant tasks.
         *
         * @param <N> the common node type
         * @param node the completed node
         * @return the completion task
         */
        @NotNull
        private static <N> DumpTask<N> leave(@NotNull final N node) {
            return new DumpTask<>(node, "", 0, true);
        }
    }

    /**
     * Holds one active postorder unsharing occurrence.
     *
     * @param <N> the common node type
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class UnshareFrame<N> {

        /**
         * Original node at this occurrence.
         */
        @NotNull
        private final N node;

        /**
         * Stable original child occurrences.
         */
        @NotNull
        private final List<? extends N> children;

        /**
         * Completed child results parallel to the original child list.
         */
        @NotNull
        private final Object[] newChildren;

        /**
         * Forces a shallow copy when no child replacement already creates one.
         */
        private final boolean forceCopy;

        /**
         * Index of the next child occurrence to enter.
         */
        private int cursor;

        /**
         * Reports whether any completed child differs by identity.
         */
        private boolean changed;

        /**
         * Creates an unentered occurrence frame.
         *
         * @param node the occurrence node
         * @param children its stable child list
         * @param forceCopy whether the node identity is already in the seen set
         */
        private UnshareFrame(@NotNull final N node,
                @NotNull final List<? extends N> children,
                final boolean forceCopy) {
            this.node = node;
            this.children = children;
            this.newChildren = new Object[children.size()];
            this.forceCopy = forceCopy;
        }
    }
    /**
     * Computes adapter-local layouts through a named class so its override remains fully documented.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private final class LayoutCache extends ClassValue<RecordLayout> {

        /**
         * Creates an empty cache whose values are derived on first access.
         */
        private LayoutCache() {
        }

        /**
         * Derives one immutable layout using the enclosing adapter's configuration.
         *
         * @param type the newly encountered runtime class
         * @return the computed layout
         */
        @NotNull
        @Override
        protected RecordLayout computeValue(@NotNull final Class<?> type) {
            return RecordLayout.of(type, RecordTrees.this.nodeType, RecordTrees.this.leafTypes,
                    RecordTrees.this.lookups);
        }
    }

}
