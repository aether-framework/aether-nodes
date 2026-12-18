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

package de.splatgames.aether.nodes.ir.dataflow;

import de.splatgames.aether.nodes.ir.cfg.BlockCall;
import de.splatgames.aether.nodes.ir.cfg.Cfg;
import de.splatgames.aether.nodes.ir.cfg.Edge;
import de.splatgames.aether.nodes.ir.cfg.InstId;
import de.splatgames.aether.nodes.ir.cfg.ValueId;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Implements a tiny forward flat-lattice constant propagation for solver tests.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ConstantPropagation implements DataflowAnalysis<DfInst, ConstantPropagation.State> {

    /**
     * Shared bottom state with no known value facts.
     */
    @NotNull
    private static final State BOTTOM = new State(Map.of(), Set.of());

    /**
     * Returns the stable fixture name.
     *
     * @return the fixture name
     */
    @NotNull
    @Override
    public String name() {
        return "constant-propagation";
    }

    /**
     * Selects forward propagation.
     *
     * @return {@link Direction#FORWARD}
     */
    @NotNull
    @Override
    public Direction direction() {
        return Direction.FORWARD;
    }

    /**
     * Returns the shared all-unknown state.
     *
     * @return the bottom state
     */
    @NotNull
    @Override
    public State bottom() {
        return BOTTOM;
    }

    /**
     * Returns the all-unknown entry boundary.
     *
     * @return the bottom state
     */
    @NotNull
    @Override
    public State boundary() {
        return BOTTOM;
    }

    /**
     * Computes the pointwise least upper bound of two flat-lattice maps.
     *
     * @param a the first state
     * @param b the second state
     * @return their immutable pointwise join
     */
    @NotNull
    @Override
    public State join(@NotNull final State a, @NotNull final State b) {
        if (a.equals(b)) {
            return a;
        }
        final HashSet<Integer> keys = new HashSet<>(a.constants.keySet());
        keys.addAll(b.constants.keySet());
        keys.addAll(a.overdefined);
        keys.addAll(b.overdefined);
        final HashMap<Integer, Integer> constants = new HashMap<>();
        final HashSet<Integer> overdefined = new HashSet<>();
        for (final int key : keys) {
            if (a.overdefined.contains(key) || b.overdefined.contains(key)) {
                overdefined.add(key);
                continue;
            }
            final Integer left = a.constants.get(key);
            final Integer right = b.constants.get(key);
            if (left == null) {
                if (right != null) {
                    constants.put(key, right);
                }
            } else if (right == null || left.equals(right)) {
                constants.put(key, left);
            } else {
                overdefined.add(key);
            }
        }
        return new State(constants, overdefined);
    }

    /**
     * Evaluates constant-producing instructions in the current abstract state.
     *
     * @param cfg the analysed CFG
     * @param instruction the instruction being crossed
     * @param state the abstract input state
     * @return the abstract output state
     */
    @NotNull
    @Override
    public State transfer(@NotNull final Cfg<DfInst> cfg,
            @NotNull final InstId instruction,
            @NotNull final State state) {
        final DfInst value = cfg.instruction(instruction);
        if (value instanceof DfInst.Const constant) {
            return state.withConstant(cfg.result(instruction), constant.value());
        }
        if (value instanceof DfInst.Add add) {
            final ValueId result = cfg.result(instruction);
            if (state.isOverdefined(add.left()) || state.isOverdefined(add.right())) {
                return state.withOverdefined(result);
            }
            final Integer left = state.constant(add.left());
            final Integer right = state.constant(add.right());
            return left != null && right != null
                    ? state.withConstant(result, left + right)
                    : state.without(result);
        }
        return state;
    }

    /**
     * Copies source argument facts onto target block parameters.
     *
     * <p>Malformed calls are handled to their common argument prefix.
     *
     * @param cfg the analysed CFG
     * @param edge the exact successor occurrence
     * @param state the source block state
     * @return the target-specific contribution
     */
    @NotNull
    @Override
    public State edge(@NotNull final Cfg<DfInst> cfg,
            @NotNull final Edge edge,
            @NotNull final State state) {
        if (!cfg.isLive(edge.to())) {
            return state;
        }
        final BlockCall call = cfg.successors(edge.from()).get(edge.successorIndex());
        final List<ValueId> parameters = cfg.parameters(edge.to());
        final List<ValueId> arguments = call.arguments();
        State result = state;
        for (final ValueId parameter : parameters) {
            result = result.without(parameter);
        }
        final int common = Math.min(parameters.size(), arguments.size());
        for (int index = 0; index < common; index++) {
            final ValueId parameter = parameters.get(index);
            final ValueId argument = arguments.get(index);
            if (state.isOverdefined(argument)) {
                result = result.withOverdefined(parameter);
            } else {
                final Integer constant = state.constant(argument);
                if (constant != null) {
                    result = result.withConstant(parameter, constant);
                }
            }
        }
        return result;
    }

    /**
     * Stores immutable flat-lattice facts keyed by globally dense value ids.
     *
     * <p>An absent key is unknown, one map entry is a constant and one set entry is overdefined. Instances are
     * immutable and thread-safe.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    static final class State {

        /**
         * Constant facts by value index.
         */
        @NotNull
        private final Map<Integer, Integer> constants;

        /**
         * Value indices known to be non-constant.
         */
        @NotNull
        private final Set<Integer> overdefined;

        /**
         * Copies disjoint constant and overdefined fact collections.
         *
         * @param constants constant facts by value index
         * @param overdefined non-constant value indices
         */
        private State(@NotNull final Map<Integer, Integer> constants,
                @NotNull final Set<Integer> overdefined) {
            this.constants = Map.copyOf(constants);
            this.overdefined = Set.copyOf(overdefined);
        }

        /**
         * Returns a known constant or the unknown sentinel.
         *
         * @param value the queried value
         * @return the constant, or {@code null} when unknown or overdefined
         */
        @Nullable
        Integer constant(@NotNull final ValueId value) {
            return this.constants.get(value.index());
        }

        /**
         * Reports whether a value is known not to be constant.
         *
         * @param value the queried value
         * @return whether the value is overdefined
         */
        boolean isOverdefined(@NotNull final ValueId value) {
            return this.overdefined.contains(value.index());
        }

        /**
         * Returns a state assigning one constant fact.
         *
         * @param value the value to assign
         * @param constant the known integer value
         * @return a new immutable state
         */
        @NotNull
        State withConstant(@NotNull final ValueId value, final int constant) {
            final HashMap<Integer, Integer> nextConstants = new HashMap<>(this.constants);
            final HashSet<Integer> nextOverdefined = new HashSet<>(this.overdefined);
            nextConstants.put(value.index(), constant);
            nextOverdefined.remove(value.index());
            return new State(nextConstants, nextOverdefined);
        }

        /**
         * Returns a state assigning one overdefined fact.
         *
         * @param value the value to assign
         * @return a new immutable state
         */
        @NotNull
        State withOverdefined(@NotNull final ValueId value) {
            final HashMap<Integer, Integer> nextConstants = new HashMap<>(this.constants);
            final HashSet<Integer> nextOverdefined = new HashSet<>(this.overdefined);
            nextConstants.remove(value.index());
            nextOverdefined.add(value.index());
            return new State(nextConstants, nextOverdefined);
        }

        /**
         * Returns a state with one value reset to unknown.
         *
         * @param value the value to forget
         * @return the receiver when already unknown, otherwise a new state
         */
        @NotNull
        State without(@NotNull final ValueId value) {
            if (!this.constants.containsKey(value.index()) && !this.overdefined.contains(value.index())) {
                return this;
            }
            final HashMap<Integer, Integer> nextConstants = new HashMap<>(this.constants);
            final HashSet<Integer> nextOverdefined = new HashSet<>(this.overdefined);
            nextConstants.remove(value.index());
            nextOverdefined.remove(value.index());
            return new State(nextConstants, nextOverdefined);
        }

        /**
         * Compares all abstract facts structurally.
         *
         * @param object the candidate state
         * @return whether both states assign the same facts
         */
        @Override
        public boolean equals(@Nullable final Object object) {
            return this == object
                    || (object instanceof State other
                    && this.constants.equals(other.constants)
                    && this.overdefined.equals(other.overdefined));
        }

        /**
         * Returns the structural fact hash.
         *
         * @return the hash corresponding to {@link #equals(Object)}
         */
        @Override
        public int hashCode() {
            return 31 * this.constants.hashCode() + this.overdefined.hashCode();
        }

        /**
         * Returns a bounded fixture summary.
         *
         * @return constant and overdefined fact counts
         */
        @NotNull
        @Override
        public String toString() {
            return "State[constants=" + this.constants.size() + ", overdefined=" + this.overdefined.size() + "]";
        }
    }
}
