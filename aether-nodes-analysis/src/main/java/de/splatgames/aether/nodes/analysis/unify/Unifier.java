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

package de.splatgames.aether.nodes.analysis.unify;

import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Objects;

/**
 * Performs bounded structural unification over a language-defined type representation.
 *
 * <p>Each {@link #unify(Object, Object)} call opens a table snapshot. Success commits every binding, union and level
 * adjustment; mismatch, an infinite type or exhaustion rolls all changes back. Structural terms are visited in
 * deterministic pre-order from left to right, so the first conflict follows source child order. Error terms supplied by
 * {@link TypeStructure#isError(Object)} are poison leaves: they unify with anything and bind nothing.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=analysisUnifier :
 * record Ty(@Nullable InferenceVar variable, @NotNull String name, @NotNull List<Ty> args) {
 * }
 * final TypeStructure<Ty> structure = new TypeStructure<>() {
 *     @Nullable
 *     @Override
 *     public InferenceVar asVariable(@NotNull final Ty type) {
 *         return type.variable();
 *     }
 *
 *     @NotNull
 *     @Override
 *     public Ty fromVariable(@NotNull final InferenceVar variable) {
 *         return new Ty(variable, "", List.of());
 *     }
 *
 *     @Override
 *     public boolean sameShape(@NotNull final Ty a, @NotNull final Ty b) {
 *         return a.name().equals(b.name()) && a.args().size() == b.args().size();
 *     }
 *
 *     @Override
 *     public int arity(@NotNull final Ty type) {
 *         return type.args().size();
 *     }
 *
 *     @NotNull
 *     @Override
 *     public Ty child(@NotNull final Ty type, final int index) {
 *         return type.args().get(index);
 *     }
 *
 *     @NotNull
 *     @Override
 *     public Ty withChildren(@NotNull final Ty type,
 *                            @NotNull @Unmodifiable final List<Ty> children) {
 *         return new Ty(null, type.name(), children);
 *     }
 * };
 * final UnificationTable<Ty> table = UnificationTable.create();
 * final InferenceVar variable = table.newVar(0);
 * final Ty intType = new Ty(null, "Int", List.of());
 * final Ty boolType = new Ty(null, "Bool", List.of());
 * final Ty variableType = structure.fromVariable(variable);
 * final Ty expected = switch (scenario) {
 *     case "unified" -> intType;
 *     case "mismatch" -> new Ty(null, "Pair", List.of(intType, intType));
 *     case "infinite" -> variableType;
 *     default -> new Ty(null, "Pair", List.of(intType, intType));
 * };
 * final Ty found = switch (scenario) {
 *     case "unified" -> intType;
 *     case "mismatch" -> new Ty(null, "Pair", List.of(boolType, intType));
 *     case "infinite" -> new Ty(null, "List", List.of(variableType));
 *     default -> new Ty(null, "Pair", List.of(
 *             new Ty(null, "Int", List.of()), new Ty(null, "Int", List.of())));
 * };
 * final int limit = scenario.equals("tooLarge") ? 1 : Unifier.DEFAULT_MAX_NODES;
 * final UnifyResult<Ty> result = Unifier.of(table, structure, limit).unify(expected, found);
 * final String answer = switch (result) {
 *     case UnifyResult.Unified<Ty> ignored -> "unified";
 *     case UnifyResult.Mismatch<Ty>(final Ty innerExpected, final Ty innerFound, _, _) ->
 *             innerExpected.name() + " != " + innerFound.name();
 *     case UnifyResult.InfiniteType<Ty>(final Ty recursive, _) ->
 *             "infinite ?" + recursive.variable().index();
 *     case UnifyResult.TooLarge<Ty>(final int maximum) -> "limit " + maximum;
 * };
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Resolution</h2>
 * <p>{@link #resolve(Object)} substitutes bound variables and canonicalises unbound ones. A bound root and each
 * structural term identity are resolved once per call, so repeated references share one resolved object and the result
 * may be a DAG. The resulting DAG is valid input to {@link #resolve(Object)}, {@link #occurs(InferenceVar, Object)},
 * {@link #generalizable(Object, int)} and {@link #unify(Object, Object)}; those operations also visit shared structure
 * once per call. Structural terms whose children are unchanged by identity are returned unchanged. Printing, equality
 * and hashing of the resulting user value retain the language model's own cost and stack behaviour.
 *
 * <h2>Limits</h2>
 * <p>Unification charges at most {@link #maxNodes()} work units for popped pairs, occurs-check nodes and bound-variable
 * hops. Dereferencing a bound variable costs one hop; its stored value is charged only when an occurs check visits it.
 * Exhaustion is a {@link UnifyResult.TooLarge} value. Resolve, occurs and generalisation walks visit at most the same
 * number of distinct term nodes and throw {@link IllegalStateException} when their query cannot fit. These walks are
 * iterative and bounded, so they need no cancellation parameter while operating on an in-memory model already held by
 * the caller.
 *
 * <h2>Thread safety</h2>
 * <p>Instances retain no mutable per-call state, but they operate on a mutable table. A unifier and its table are
 * confined to one thread at a time.
 *
 * @param <T> the language's type representation
 * @author Erik Pförtner
 * @since 0.1.0
 * @see TypeStructure
 * @see UnifyResult
 */
public final class Unifier<T> {

    /**
     * Default maximum work units for each operation.
     */
    public static final int DEFAULT_MAX_NODES = 1_000_000;

    /**
     * Shared success value because every empty success record is equal.
     */
    @NotNull
    private static final UnifyResult.Unified<?> UNIFIED = new UnifyResult.Unified<>();

    /**
     * Mutable inference-variable storage.
     */
    @NotNull
    private final UnificationTable<T> table;

    /**
     * Pure language callbacks that expose term structure.
     */
    @NotNull
    private final TypeStructure<T> structure;

    /**
     * Positive work limit applied independently to each public operation.
     */
    private final int maxNodes;

    /**
     * Creates a configured unifier after factory validation.
     *
     * @param table the mutable table to update
     * @param structure the language's pure type callbacks
     * @param maxNodes the positive operation limit
     */
    private Unifier(@NotNull final UnificationTable<T> table, @NotNull final TypeStructure<T> structure,
                    final int maxNodes) {
        this.table = table;
        this.structure = structure;
        this.maxNodes = maxNodes;
    }

    /**
     * Creates a unifier with the default node limit.
     *
     * @param <T> the language's type representation
     * @param table the table that receives successful changes
     * @param structure the pure structural callbacks for {@code T}
     * @return a new unifier configured with {@value #DEFAULT_MAX_NODES} work units
     * @throws NullPointerException if either argument is {@code null}
     */
    @NotNull
    @Contract(value = "_, _ -> new", pure = true)
    public static <T> Unifier<T> of(@NotNull final UnificationTable<T> table,
                                    @NotNull final TypeStructure<T> structure) {
        return of(table, structure, DEFAULT_MAX_NODES);
    }

    /**
     * Creates a unifier with an explicit node limit.
     *
     * @param <T> the language's type representation
     * @param table the table that receives successful changes
     * @param structure the pure structural callbacks for {@code T}
     * @param maxNodes the maximum work units accepted by one operation
     * @return a new unifier over {@code table}
     * @throws NullPointerException if {@code table} or {@code structure} is {@code null}
     * @throws IllegalArgumentException if {@code maxNodes} is less than one
     */
    @NotNull
    @Contract(value = "_, _, _ -> new", pure = true)
    public static <T> Unifier<T> of(@NotNull final UnificationTable<T> table,
                                    @NotNull final TypeStructure<T> structure,
                                    @Range(from = 1, to = Integer.MAX_VALUE) final int maxNodes) {
        Objects.requireNonNull(table, "table");
        Objects.requireNonNull(structure, "structure");
        if (maxNodes < 1) {
            throw new IllegalArgumentException("maxNodes must be positive: " + maxNodes);
        }
        return new Unifier<>(table, structure, maxNodes);
    }

    /**
     * Returns the table updated by successful attempts.
     *
     * @return the table supplied to {@link #of(UnificationTable, TypeStructure)}
     */
    @NotNull
    public UnificationTable<T> table() {
        return this.table;
    }

    /**
     * Returns the structural callback implementation.
     *
     * @return the structure supplied at construction
     */
    @NotNull
    public TypeStructure<T> structure() {
        return this.structure;
    }

    /**
     * Returns the work bound applied to every operation.
     *
     * @return the positive maximum number of visited pairs, nodes and binding hops
     */
    @Range(from = 1, to = Integer.MAX_VALUE)
    public int maxNodes() {
        return this.maxNodes;
    }

    /**
     * Atomically unifies an expected type with a found type.
     *
     * <p>Success commits table changes. Every failure value leaves roots, ranks, levels and bindings as they were at
     * entry, including path-compression writes. A callback exception propagates unchanged after rollback. If a callback
     * violates the prohibition on table access by leaving snapshots open, those scopes and the unification scope are
     * abandoned before an {@link IllegalStateException} is thrown.
     *
     * @param expected the expected outer type
     * @param found the found outer type
     * @return success, the first structural conflict, an occurs-check failure or node-limit exhaustion
     * @throws NullPointerException if either operand is {@code null}
     * @throws IllegalArgumentException if a represented variable is not in this table
     * @throws IllegalStateException if the structure contract is violated or resolving a failure operand encounters a
     *                               direct cyclic binding
     */
    @NotNull
    public UnifyResult<T> unify(@NotNull final T expected, @NotNull final T found) {
        Objects.requireNonNull(expected, "expected");
        Objects.requireNonNull(found, "found");
        final TableSnapshot snapshot = this.table.snapshot();
        final UnifyResult<T> result;
        try {
            result = this.unifyWithinSnapshot(expected, found);
        } catch (final Throwable exception) {
            this.table.abandonTo(snapshot);
            throw exception;
        }
        final int leaked = this.table.snapshotsAbove(snapshot);
        if (leaked != 0) {
            this.table.abandonTo(snapshot);
            throw new IllegalStateException("TypeStructure callback left " + leaked + " snapshots open");
        }
        if (result.isUnified()) {
            this.table.commit(snapshot);
        } else {
            this.table.rollbackTo(snapshot);
        }
        return result;
    }

    /**
     * Substitutes every bound variable and canonicalises every unbound variable.
     *
     * <p>Each bound root and structural term identity is expanded once. Repeated occurrences therefore share the same
     * resolved instance. A term whose children remain identical is returned unchanged, and
     * {@link TypeStructure#withChildren(Object, List)} is not called for it. The returned term may be passed back to
     * any unifier operation without expanding shared paths again. The operation does not bind or lower variables,
     * although root lookup may compress parent paths.
     *
     * @param type the type to resolve
     * @return the resolved term or shared DAG root
     * @throws NullPointerException if {@code type} is {@code null}
     * @throws IllegalArgumentException if a represented variable is not in this table
     * @throws IllegalStateException if the type exceeds {@link #maxNodes()}, contains a direct binding cycle or
     * violates the structure contract
     */
    @NotNull
    public T resolve(@NotNull final T type) {
        Objects.requireNonNull(type, "type");
        final T resolved = this.resolveWithinLimit(type);
        if (resolved == null) {
            throw this.tooLargeException();
        }
        return resolved;
    }

    /**
     * Tests whether a canonical variable occurs in a type after following bindings.
     *
     * <p>The query makes no binding or level changes. An unbound variable occurs in its own language representation.
     * Bound roots are visited once, so sharing does not multiply traversal work.
     *
     * @param variable the variable whose representative is sought
     * @param type the type to inspect
     * @return {@code true} when the unbound representative occurs
     * @throws NullPointerException if either argument is {@code null}
     * @throws IllegalArgumentException if a represented variable is not in this table
     * @throws IllegalStateException if the type exceeds {@link #maxNodes()}, contains a direct binding cycle or
     * violates the structure contract
     */
    public boolean occurs(@NotNull final InferenceVar variable, @NotNull final T type) {
        Objects.requireNonNull(variable, "variable");
        Objects.requireNonNull(type, "type");
        final InferenceVar target = this.table.root(variable);
        final NodeBudget budget = new NodeBudget(this.maxNodes);
        final WalkResult result = this.walkVariables(type, target, -1, null, budget);
        if (result == WalkResult.TOO_LARGE) {
            throw this.tooLargeException();
        }
        return result == WalkResult.FOUND;
    }

    /**
     * Collects unbound roots whose lexical level is strictly greater than a boundary.
     *
     * <p>Roots are deduplicated and returned in first-occurrence pre-order from left to right. Variables exactly at the
     * boundary are not generalizable. The returned list is an unmodifiable snapshot.
     *
     * @param type the type whose free inference variables are inspected
     * @param level the non-negative surrounding lexical level
     * @return canonical variables above {@code level}, in deterministic traversal order
     * @throws NullPointerException if {@code type} is {@code null}
     * @throws IllegalArgumentException if {@code level} is negative or a represented variable is not in this table
     * @throws IllegalStateException if the type exceeds {@link #maxNodes()}, contains a direct binding cycle or
     * violates the structure contract
     */
    @NotNull
    public @Unmodifiable List<InferenceVar> generalizable(@NotNull final T type,
            @Range(from = 0, to = Integer.MAX_VALUE) final int level) {
        Objects.requireNonNull(type, "type");
        if (level < 0) {
            throw new IllegalArgumentException("level must not be negative: " + level);
        }
        final ArrayList<InferenceVar> variables = new ArrayList<>();
        final NodeBudget budget = new NodeBudget(this.maxNodes);
        final WalkResult result = this.walkVariables(type, null, level, variables, budget);
        if (result == WalkResult.TOO_LARGE) {
            throw this.tooLargeException();
        }
        return List.copyOf(variables);
    }

    /**
     * Returns a bounded description of the configuration and current table size.
     *
     * @return the node limit and variable count
     */
    @NotNull
    @Override
    public String toString() {
        return "Unifier[maxNodes=" + this.maxNodes + ", variables=" + this.table.size() + "]";
    }

    /**
     * Runs the pair stack while the caller owns an open atomic snapshot.
     *
     * @param outerExpected the original expected operand
     * @param outerFound the original found operand
     * @return a result whose failure operands are resolved before rollback
     * @throws IllegalStateException if the type structure violates its contract or contains a direct binding cycle
     */
    @NotNull
    private UnifyResult<T> unifyWithinSnapshot(@NotNull final T outerExpected, @NotNull final T outerFound) {
        final NodeBudget budget = new NodeBudget(this.maxNodes);
        final IdentityHashMap<T, IdentityHashMap<T, Boolean>> visitedPairs = new IdentityHashMap<>();
        final ArrayList<TypePair<T>> pairs = new ArrayList<>();
        pairs.add(new TypePair<>(outerExpected, outerFound));
        while (!pairs.isEmpty()) {
            if (!budget.charge()) {
                return new UnifyResult.TooLarge<>(this.maxNodes);
            }
            final TypePair<T> pair = pairs.removeLast();
            if (pair.expected == pair.found) {
                continue;
            }
            final Shallow<T> expected = this.shallow(pair.expected, budget);
            if (expected.tooLarge) {
                return new UnifyResult.TooLarge<>(this.maxNodes);
            }
            final Shallow<T> found = this.shallow(pair.found, budget);
            if (found.tooLarge) {
                return new UnifyResult.TooLarge<>(this.maxNodes);
            }
            if (expected.type == found.type) {
                continue;
            }
            if (this.structure.isError(expected.type) || this.structure.isError(found.type)) {
                continue;
            }
            if (expected.variable != null && found.variable != null) {
                this.table.union(expected.variable, found.variable);
                continue;
            }
            if (expected.variable != null) {
                final UnifyResult<T> failure = this.bindVariable(expected.variable, found.type, budget);
                if (failure != null) {
                    return failure;
                }
                continue;
            }
            if (found.variable != null) {
                final UnifyResult<T> failure = this.bindVariable(found.variable, expected.type, budget);
                if (failure != null) {
                    return failure;
                }
                continue;
            }
            if (!this.markPair(visitedPairs, expected.type, found.type)) {
                continue;
            }
            if (!this.structure.sameShape(expected.type, found.type)) {
                return this.mismatch(expected.type, found.type, outerExpected, outerFound);
            }
            final int expectedArity = this.checkedArity(expected.type);
            final int foundArity = this.checkedArity(found.type);
            if (expectedArity != foundArity) {
                throw new IllegalStateException("TypeStructure.sameShape accepted types of arity " + expectedArity
                        + " and " + foundArity);
            }
            for (int index = expectedArity - 1; index >= 0; index--) {
                pairs.add(new TypePair<>(this.checkedChild(expected.type, index),
                        this.checkedChild(found.type, index)));
            }
        }
        return this.unifiedResult();
    }

    /**
     * Records a structural pair by identity for one unification attempt.
     *
     * <p>A resolved type may share a structural node along several paths. Reprocessing the same pair after its first
     * traversal adds no constraints, but would count every expanded path against the work limit.
     *
     * @param visitedPairs second-term identities indexed by first-term identity
     * @param expected the resolved expected structural term
     * @param found the resolved found structural term
     * @return {@code true} when the pair has not been processed before
     */
    private boolean markPair(@NotNull final IdentityHashMap<T, IdentityHashMap<T, Boolean>> visitedPairs,
                             @NotNull final T expected, @NotNull final T found) {
        final IdentityHashMap<T, Boolean> seenFound = visitedPairs.get(expected);
        if (seenFound != null) {
            return seenFound.put(found, Boolean.TRUE) == null;
        }
        final IdentityHashMap<T, Boolean> firstFound = new IdentityHashMap<>();
        firstFound.put(found, Boolean.TRUE);
        visitedPairs.put(expected, firstFound);
        return true;
    }

    /**
     * Follows table bindings until a structural type or unbound canonical root is reached.
     *
     * @param type the starting term
     * @param budget the shared unification budget
     * @return the shallow result, including exhaustion state
     */
    @NotNull
    private Shallow<T> shallow(@NotNull final T type, @NotNull final NodeBudget budget) {
        T current = type;
        while (true) {
            final InferenceVar variable = this.structure.asVariable(current);
            if (variable == null) {
                return new Shallow<>(current, null, false);
            }
            final InferenceVar root = this.table.root(variable);
            final T value = this.table.value(root);
            if (value == null) {
                return new Shallow<>(this.variableType(root), root, false);
            }
            if (!budget.charge()) {
                return new Shallow<>(current, null, true);
            }
            current = value;
        }
    }

    /**
     * Performs an occurs check with level lowering and binds on success.
     *
     * @param variable the unbound canonical variable
     * @param type the non-variable term to bind
     * @param budget the shared unification budget
     * @return a failure result, or {@code null} after binding
     */
    @Nullable
    private UnifyResult<T> bindVariable(@NotNull final InferenceVar variable, @NotNull final T type,
                                        @NotNull final NodeBudget budget) {
        final int level = this.table.level(variable);
        final WalkResult result = this.walkVariables(type, variable, level, null, budget);
        if (result == WalkResult.TOO_LARGE) {
            return new UnifyResult.TooLarge<>(this.maxNodes);
        }
        if (result == WalkResult.FOUND) {
            final T resolved = this.resolveWithinLimit(type);
            if (resolved == null) {
                return new UnifyResult.TooLarge<>(this.maxNodes);
            }
            return new UnifyResult.InfiniteType<>(this.variableType(variable), resolved);
        }
        this.table.bind(variable, type);
        return null;
    }

    /**
     * Resolves mismatch operands while conflict-time bindings are still visible.
     *
     * @param expected the innermost expected term
     * @param found the innermost found term
     * @param outerExpected the original expected operand
     * @param outerFound the original found operand
     * @return a mismatch, or limit exhaustion if any operand cannot be resolved
     */
    @NotNull
    private UnifyResult<T> mismatch(@NotNull final T expected, @NotNull final T found,
                                    @NotNull final T outerExpected, @NotNull final T outerFound) {
        final T resolvedExpected = this.resolveWithinLimit(expected);
        if (resolvedExpected == null) {
            return new UnifyResult.TooLarge<>(this.maxNodes);
        }
        final T resolvedFound = this.resolveWithinLimit(found);
        if (resolvedFound == null) {
            return new UnifyResult.TooLarge<>(this.maxNodes);
        }
        final T resolvedOuterExpected = this.resolveWithinLimit(outerExpected);
        if (resolvedOuterExpected == null) {
            return new UnifyResult.TooLarge<>(this.maxNodes);
        }
        final T resolvedOuterFound = this.resolveWithinLimit(outerFound);
        if (resolvedOuterFound == null) {
            return new UnifyResult.TooLarge<>(this.maxNodes);
        }
        return new UnifyResult.Mismatch<>(resolvedExpected, resolvedFound, resolvedOuterExpected, resolvedOuterFound);
    }

    /**
     * Resolves one type and uses {@code null} solely as an internal node-limit signal.
     *
     * @param type the non-null root term
     * @return the resolved term, or {@code null} when the node budget is exhausted
     * @throws IllegalStateException if the type structure violates its contract or contains a direct binding cycle
     */
    @Nullable
    private T resolveWithinLimit(@NotNull final T type) {
        final ResolveState<T> state = new ResolveState<>();
        final NodeBudget budget = new NodeBudget(this.maxNodes);
        final ArrayList<ResolveFrame<T>> stack = new ArrayList<>();
        stack.add(new ResolveFrame<>(type));
        while (!stack.isEmpty()) {
            final ResolveFrame<T> frame = stack.getLast();
            if (frame.phase == ResolveFrame.ENTER) {
                final T resolvedTerm = state.memoizedTerm(frame.type);
                if (resolvedTerm != null) {
                    this.completeResolveFrame(stack, state, resolvedTerm);
                    continue;
                }
                if (!budget.charge()) {
                    return null;
                }
                final InferenceVar variable = this.structure.asVariable(frame.type);
                if (variable != null) {
                    final InferenceVar root = this.table.root(variable);
                    final T value = this.table.value(root);
                    if (value == null) {
                        final T canonical = variable.equals(root) ? frame.type : this.variableType(root);
                        this.completeResolveFrame(stack, state, canonical);
                        continue;
                    }
                    final T memoized = state.memoized(root.index());
                    if (memoized != null) {
                        this.completeResolveFrame(stack, state, memoized);
                        continue;
                    }
                    if (!state.active.add(root.index())) {
                        throw new IllegalStateException("cyclic binding through " + root);
                    }
                    frame.beginBinding(root);
                    stack.add(new ResolveFrame<>(value));
                    continue;
                }
                if (this.structure.isError(frame.type)) {
                    this.completeResolveFrame(stack, state, frame.type);
                    continue;
                }
                final int arity = this.checkedArity(frame.type);
                if (arity == 0) {
                    this.completeResolveFrame(stack, state, frame.type);
                    continue;
                }
                frame.beginChildren(arity);
                final T firstChild = this.checkedChild(frame.type, 0);
                frame.beginChild(firstChild);
                stack.add(new ResolveFrame<>(firstChild));
                continue;
            }
            if (frame.phase == ResolveFrame.CHILDREN) {
                if (frame.nextChild < frame.arity) {
                    final T nextChild = this.checkedChild(frame.type, frame.nextChild);
                    frame.beginChild(nextChild);
                    stack.add(new ResolveFrame<>(nextChild));
                    continue;
                }
                final T completed;
                if (frame.changed) {
                    final List<T> children = List.copyOf(frame.resolvedChildren);
                    completed = this.structure.withChildren(frame.type, children);
                    if (completed == null) {
                        throw new IllegalStateException("TypeStructure.withChildren returned null");
                    }
                } else {
                    completed = frame.type;
                }
                this.completeResolveFrame(stack, state, completed);
                continue;
            }
            if (!state.hasCompleted) {
                throw new IllegalStateException("missing resolved binding value");
            }
            final T completed = state.takeCompleted();
            final InferenceVar root = Objects.requireNonNull(frame.boundRoot, "boundRoot");
            state.active.remove(root.index());
            state.memoize(root.index(), completed);
            this.completeResolveFrame(stack, state, completed);
        }
        if (!state.hasCompleted) {
            throw new IllegalStateException("resolution produced no value");
        }
        return state.takeCompleted();
    }

    /**
     * Removes a completed resolve frame and passes its value to its parent or the final state slot.
     *
     * @param stack the active post-order frames
     * @param state the per-call completion state
     * @param value the completed non-null term
     * @throws IllegalStateException if the parent frame is not prepared to receive a completed value
     */
    private void completeResolveFrame(@NotNull final ArrayList<ResolveFrame<T>> stack,
                                      @NotNull final ResolveState<T> state, @NotNull final T value) {
        final ResolveFrame<T> completedFrame = stack.removeLast();
        state.memoizeTerm(completedFrame.type, value);
        if (stack.isEmpty()) {
            state.complete(value);
            return;
        }
        final ResolveFrame<T> parent = stack.getLast();
        if (parent.phase == ResolveFrame.CHILDREN) {
            parent.acceptChild(value);
        } else if (parent.phase == ResolveFrame.BINDING) {
            state.complete(value);
        } else {
            throw new IllegalStateException("resolve frame completed into an unprepared parent");
        }
    }

    /**
     * Walks variables iteratively for occurs checking, level lowering or generalisation.
     *
     * @param type the root term
     * @param target the unbound root sought by an occurs check, or {@code null}
     * @param level a non-negative lowering or generalisation level, or {@code -1} for a pure occurs query
     * @param collected the ordered generalisation output, or {@code null}
     * @param budget the operation's node budget
     * @return found, complete or exhausted
     * @throws IllegalStateException if a direct table binding cycle is encountered
     */
    @NotNull
    private WalkResult walkVariables(@NotNull final T type, @Nullable final InferenceVar target, final int level,
                                     @Nullable final ArrayList<InferenceVar> collected,
                                     @NotNull final NodeBudget budget) {
        final ArrayList<WalkFrame<T>> stack = new ArrayList<>();
        final IdentityHashMap<T, Boolean> visitedTerms = new IdentityHashMap<>();
        final HashSet<Integer> active = new HashSet<>();
        final HashSet<Integer> emitted = collected == null ? null : new HashSet<>();
        final int completedEpoch = this.table.nextMarkEpoch();
        stack.add(WalkFrame.term(type));
        while (!stack.isEmpty()) {
            final WalkFrame<T> frame = stack.removeLast();
            if (frame.exitRoot >= 0) {
                active.remove(frame.exitRoot);
                this.table.mark(frame.exitRoot, completedEpoch);
                continue;
            }
            final T current = Objects.requireNonNull(frame.type, "type");
            if (visitedTerms.put(current, Boolean.TRUE) != null) {
                final InferenceVar repeatedVariable = this.structure.asVariable(current);
                if (repeatedVariable != null) {
                    final InferenceVar repeatedRoot = this.table.root(repeatedVariable);
                    if (this.table.value(repeatedRoot) != null && active.contains(repeatedRoot.index())) {
                        throw new IllegalStateException("cyclic binding through " + repeatedRoot);
                    }
                }
                continue;
            }
            if (!budget.charge()) {
                return WalkResult.TOO_LARGE;
            }
            final InferenceVar variable = this.structure.asVariable(current);
            if (variable != null) {
                final InferenceVar root = this.table.root(variable);
                final T value = this.table.value(root);
                if (value == null) {
                    if (target != null && root.equals(target)) {
                        return WalkResult.FOUND;
                    }
                    if (collected != null) {
                        if (this.table.level(root) > level && Objects.requireNonNull(emitted, "emitted")
                                .add(root.index())) {
                            collected.add(root);
                        }
                    } else if (level >= 0) {
                        this.table.lowerLevel(root, level);
                    }
                    continue;
                }
                if (this.table.isMarked(root.index(), completedEpoch)) {
                    continue;
                }
                if (!active.add(root.index())) {
                    throw new IllegalStateException("cyclic binding through " + root);
                }
                stack.add(WalkFrame.exit(root.index()));
                stack.add(WalkFrame.term(value));
                continue;
            }
            if (this.structure.isError(current)) {
                continue;
            }
            final int arity = this.checkedArity(current);
            for (int index = arity - 1; index >= 0; index--) {
                stack.add(WalkFrame.term(this.checkedChild(current, index)));
            }
        }
        return WalkResult.COMPLETE;
    }

    /**
     * Converts a canonical variable to a term and validates the SPI round trip.
     *
     * @param variable the canonical variable
     * @return its non-null language representation
     * @throws IllegalStateException if the type structure does not round-trip the variable
     */
    @NotNull
    private T variableType(@NotNull final InferenceVar variable) {
        final T type = this.structure.fromVariable(variable);
        if (type == null) {
            throw new IllegalStateException("TypeStructure.fromVariable returned null");
        }
        final InferenceVar roundTrip = this.structure.asVariable(type);
        if (!variable.equals(roundTrip)) {
            throw new IllegalStateException("TypeStructure.fromVariable did not round-trip " + variable);
        }
        return type;
    }

    /**
     * Reads and validates a non-negative structural arity.
     *
     * @param type the structural term
     * @return its non-negative child count
     * @throws IllegalStateException if the type structure reports a negative arity
     */
    private int checkedArity(@NotNull final T type) {
        final int arity = this.structure.arity(type);
        if (arity < 0) {
            throw new IllegalStateException("TypeStructure.arity returned a negative value: " + arity);
        }
        return arity;
    }

    /**
     * Reads one child and rejects a null SPI result.
     *
     * @param type the structural parent
     * @param index the valid child index
     * @return the non-null child
     * @throws IllegalStateException if the type structure returns {@code null}
     */
    @NotNull
    private T checkedChild(@NotNull final T type, final int index) {
        final T child = this.structure.child(type, index);
        if (child == null) {
            throw new IllegalStateException("TypeStructure.child returned null at index " + index);
        }
        return child;
    }

    /**
     * Returns the shared generic success value.
     *
     * @return the immutable success singleton cast to this unifier's type
     */
    @NotNull
    @SuppressWarnings("unchecked")
    private UnifyResult<T> unifiedResult() {
        return (UnifyResult<T>) UNIFIED;
    }

    /**
     * Creates the public query failure for node-limit exhaustion.
     *
     * @return an exception carrying the configured literal limit
     */
    @NotNull
    private IllegalStateException tooLargeException() {
        return new IllegalStateException("type has more than " + this.maxNodes + " nodes");
    }

    /**
     * Tracks exact work-unit consumption without performing one unit beyond the limit.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class NodeBudget {

        /**
         * Positive maximum number of successful charges.
         */
        private final int limit;

        /**
         * Number of successful charges.
         */
        private int used;

        /**
         * Creates an unused budget.
         *
         * @param limit the positive charge limit
         */
        NodeBudget(final int limit) {
            this.limit = limit;
        }

        /**
         * Attempts to consume one work unit.
         *
         * @return {@code true} when the unit fits
         */
        boolean charge() {
            if (this.used >= this.limit) {
                return false;
            }
            this.used++;
            return true;
        }
    }

    /**
     * Holds one pending unification pair.
     *
     * @param <T> the language's type representation
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class TypePair<T> {

        /**
         * Expected term.
         */
        @NotNull
        private final T expected;

        /**
         * Found term.
         */
        @NotNull
        private final T found;

        /**
         * Creates one pair-stack entry.
         *
         * @param expected the expected term
         * @param found the found term
         */
        TypePair(@NotNull final T expected, @NotNull final T found) {
            this.expected = expected;
            this.found = found;
        }
    }

    /**
     * Carries shallow resolution and its budget state.
     *
     * @param <T> the language's type representation
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Shallow<T> {

        /**
         * Structural or canonical variable term.
         */
        @NotNull
        private final T type;

        /**
         * Canonical variable when the result is unbound.
         */
        @Nullable
        private final InferenceVar variable;

        /**
         * Whether following one more binding exceeded the work bound.
         */
        private final boolean tooLarge;

        /**
         * Creates a shallow resolution value.
         *
         * @param type the current non-null term
         * @param variable its unbound root, or {@code null}
         * @param tooLarge whether traversal exhausted the budget
         */
        Shallow(@NotNull final T type, @Nullable final InferenceVar variable, final boolean tooLarge) {
            this.type = type;
            this.variable = variable;
            this.tooLarge = tooLarge;
        }
    }

    /**
     * Distinguishes the three outcomes of a bounded variable walk.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private enum WalkResult {

        /**
         * The target variable was encountered.
         */
        FOUND,

        /**
         * Every reachable node was processed.
         */
        COMPLETE,

        /**
         * The next node would exceed the configured limit.
         */
        TOO_LARGE
    }

    /**
     * Represents a term entry or a bound-root exit marker in an iterative walk.
     *
     * @param <T> the language's type representation
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class WalkFrame<T> {

        /**
         * Term to enter, absent for an exit marker.
         */
        @Nullable
        private final T type;

        /**
         * Bound root to finish, or {@code -1} for a term entry.
         */
        private final int exitRoot;

        /**
         * Creates one tagged walk frame.
         *
         * @param type the term entry, or {@code null}
         * @param exitRoot the root exit index, or {@code -1}
         */
        private WalkFrame(@Nullable final T type, final int exitRoot) {
            this.type = type;
            this.exitRoot = exitRoot;
        }

        /**
         * Creates a term-entry frame.
         *
         * @param <T> the language's type representation
         * @param type the term to enter
         * @return a new entry frame
         */
        @NotNull
        @Contract(value = "_ -> new", pure = true)
        static <T> WalkFrame<T> term(@NotNull final T type) {
            return new WalkFrame<>(type, -1);
        }

        /**
         * Creates a bound-root exit frame.
         *
         * @param <T> the language's type representation
         * @param root the root index to mark complete
         * @return a new exit frame
         */
        @NotNull
        @Contract(value = "_ -> new", pure = true)
        static <T> WalkFrame<T> exit(final int root) {
            return new WalkFrame<>(null, root);
        }
    }

    /**
     * Holds one iterative post-order resolution frame.
     *
     * @param <T> the language's type representation
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class ResolveFrame<T> {

        /**
         * Entry phase before the term kind is known.
         */
        private static final int ENTER = 0;

        /**
         * Structural-child phase.
         */
        private static final int CHILDREN = 1;

        /**
         * Bound-root value phase.
         */
        private static final int BINDING = 2;

        /**
         * Original term represented by this frame.
         */
        @NotNull
        private final T type;

        /**
         * Current phase tag.
         */
        private int phase = ENTER;

        /**
         * Number of structural children.
         */
        private int arity;

        /**
         * Next structural child index to schedule or accept.
         */
        private int nextChild;

        /**
         * Resolved children accumulated in source order.
         */
        @Nullable
        private ArrayList<T> resolvedChildren;

        /**
         * Original child instance currently on the resolve stack.
         */
        @Nullable
        private T pendingChild;

        /**
         * Whether at least one resolved child changed by identity.
         */
        private boolean changed;

        /**
         * Bound root being resolved in the binding phase.
         */
        @Nullable
        private InferenceVar boundRoot;

        /**
         * Creates an entry-phase frame.
         *
         * @param type the non-null term to resolve
         */
        ResolveFrame(@NotNull final T type) {
            this.type = type;
        }

        /**
         * Starts ordered structural-child processing.
         *
         * @param arity the positive child count
         */
        void beginChildren(final int arity) {
            this.phase = CHILDREN;
            this.arity = arity;
            this.nextChild = 0;
            this.resolvedChildren = new ArrayList<>(arity);
        }

        /**
         * Records the original child instance before its frame is pushed.
         *
         * @param child the non-null source child returned by the structure callback
         */
        void beginChild(@NotNull final T child) {
            this.pendingChild = child;
        }

        /**
         * Records one completed child and advances the source-order index.
         *
         * @param resolved the resolved child instance
         * @throws IllegalStateException if no original child is awaiting completion
         */
        void acceptChild(@NotNull final T resolved) {
            final T original = this.pendingChild;
            if (original == null) {
                throw new IllegalStateException("resolve frame has no pending child");
            }
            Objects.requireNonNull(this.resolvedChildren, "resolvedChildren").add(resolved);
            if (original != resolved) {
                this.changed = true;
            }
            this.pendingChild = null;
            this.nextChild++;
        }

        /**
         * Starts resolution of one bound root's stored value.
         *
         * @param root the canonical bound root
         */
        void beginBinding(@NotNull final InferenceVar root) {
            this.phase = BINDING;
            this.boundRoot = root;
        }
    }

    /**
     * Stores per-call resolution memoization, cycle state and one completed child value.
     *
     * @param <T> the language's type representation
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class ResolveState<T> {

        /**
         * Lazily allocated resolved value by bound root index.
         */
        @Nullable
        private HashMap<Integer, T> memo;

        /**
         * Resolved source terms by identity, preserving shared input DAGs.
         */
        @NotNull
        private final IdentityHashMap<T, T> resolvedTerms = new IdentityHashMap<>();

        /**
         * Bound roots whose stored value is currently on the frame stack.
         */
        @NotNull
        private final HashSet<Integer> active = new HashSet<>();

        /**
         * Most recently completed nested value.
         */
        @Nullable
        private T completed;

        /**
         * Whether {@link #completed} currently carries a value.
         */
        private boolean hasCompleted;

        /**
         * Creates empty state with no memo allocation.
         */
        ResolveState() {
        }

        /**
         * Looks up an already completed source term by identity.
         *
         * @param term the source term currently entering resolution
         * @return its resolved value, or {@code null} when it is not complete
         */
        @Nullable
        T memoizedTerm(@NotNull final T term) {
            return this.resolvedTerms.get(term);
        }

        /**
         * Stores the resolved form of one source term by identity.
         *
         * @param term the completed source term
         * @param value its non-null resolved form
         */
        void memoizeTerm(@NotNull final T term, @NotNull final T value) {
            this.resolvedTerms.put(term, value);
        }

        /**
         * Looks up a bound root without allocating the memo.
         *
         * @param root the root index
         * @return the prior resolved value, or {@code null}
         */
        @Nullable
        T memoized(final int root) {
            return this.memo == null ? null : this.memo.get(root);
        }

        /**
         * Stores a non-null resolved value, allocating the memo on first use.
         *
         * @param root the root index
         * @param value the resolved bound value
         */
        void memoize(final int root, @NotNull final T value) {
            if (this.memo == null) {
                this.memo = new HashMap<>();
            }
            this.memo.put(root, value);
        }

        /**
         * Publishes one completed nested value.
         *
         * @param value the completed non-null term
         */
        void complete(@NotNull final T value) {
            this.completed = value;
            this.hasCompleted = true;
        }

        /**
         * Consumes the published completed value.
         *
         * @return the non-null completed term
         * @throws IllegalStateException if no value is available
         */
        @NotNull
        T takeCompleted() {
            if (!this.hasCompleted) {
                throw new IllegalStateException("no resolved value is available");
            }
            final T value = Objects.requireNonNull(this.completed, "completed");
            this.completed = null;
            this.hasCompleted = false;
            return value;
        }
    }
}
