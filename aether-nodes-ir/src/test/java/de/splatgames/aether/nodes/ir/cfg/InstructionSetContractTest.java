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

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.UnaryOperator;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies framework enforcement of instruction-adapter structural obligations.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class InstructionSetContractTest {

    @Test
    @DisplayName("append rejects a result count above the stored range")
    void rejectsTooManyResults() {
        final Cfg<Shape> cfg = Cfg.create(new ShapeSet(Mode.NORMAL, null));

        assertThatIllegalArgumentException()
                .isThrownBy(() -> cfg.append(cfg.entry(), new Shape(256, false, List.of(), List.of())))
                .withMessage("instruction result count must be in [0, 255]: 256");
    }

    @Test
    @DisplayName("append rejects a negative result count")
    void rejectsNegativeResultCount() {
        final Cfg<Shape> cfg = Cfg.create(new ShapeSet(Mode.NORMAL, null));

        assertThatIllegalArgumentException()
                .isThrownBy(() -> cfg.append(cfg.entry(), new Shape(-1, false, List.of(), List.of())))
                .withMessage("instruction result count must be in [0, 255]: -1");
    }

    @Test
    @DisplayName("append accepts the maximum result count")
    void acceptsMaximumResultCount() {
        final Cfg<Shape> cfg = Cfg.create(new ShapeSet(Mode.NORMAL, null));

        final InstId instruction = cfg.append(
                cfg.entry(),
                new Shape(255, false, List.of(), List.of()));

        assertAll(
                () -> assertThat(cfg.results(instruction)).hasSize(255),
                () -> assertThat(cfg.valueCapacity()).isEqualTo(255));
    }

    @Test
    @DisplayName("result rejects an instruction with multiple results")
    void rejectsMultipleResultsAsSingleResult() {
        final Cfg<Shape> cfg = Cfg.create(new ShapeSet(Mode.NORMAL, null));
        final InstId instruction = cfg.append(
                cfg.entry(),
                new Shape(2, false, List.of(), List.of()));

        assertThatIllegalStateException()
                .isThrownBy(() -> cfg.result(instruction))
                .withMessage("inst0 has 2 results instead of 1");
    }

    @Test
    @DisplayName("append rejects successors reported by a non-terminator")
    void rejectsNonTerminatorSuccessors() {
        final Cfg<Shape> cfg = Cfg.create(new ShapeSet(Mode.NORMAL, null));
        final BlockId target = cfg.addBlock();
        final Shape broken = new Shape(0, false, List.of(new BlockCall(target, List.of())), List.of());

        assertThatIllegalArgumentException()
                .isThrownBy(() -> cfg.append(cfg.entry(), broken))
                .withMessage("a non-terminator must not have successors");
    }

    @Test
    @DisplayName("replace rejects a changed terminator classification")
    void rejectsTerminatorStatusChange() {
        final Cfg<Shape> cfg = Cfg.create(new ShapeSet(Mode.NORMAL, null));
        final BlockId target = cfg.addBlock();
        final InstId instruction = cfg.append(
                cfg.entry(),
                new Shape(0, false, List.of(), List.of()));

        assertThatIllegalArgumentException()
                .isThrownBy(() -> cfg.replace(
                        instruction,
                        new Shape(0, true, List.of(new BlockCall(target, List.of())), List.of())))
                .withMessage("replacement changes terminator status");
    }

    @Test
    @DisplayName("compactAliases rejects a mapValues result-count change")
    void rejectsMappedResultCountChange() {
        final Cfg<Shape> cfg = Cfg.create(new ShapeSet(Mode.CHANGE_RESULT_COUNT, null));
        final ValueId from = cfg.addParameter(cfg.entry());
        final ValueId to = cfg.addParameter(cfg.entry());
        cfg.append(cfg.entry(), new Shape(1, false, List.of(), List.of(from)));
        cfg.alias(from, to);

        assertThatIllegalArgumentException()
                .isThrownBy(cfg::compactAliases)
                .withMessageContaining("results but current instruction has");
    }

    @Test
    @DisplayName("compactAliases rejects a mapValues successor-target change")
    void rejectsMappedTargetChange() {
        final Cfg<Shape> cfg = Cfg.create(new ShapeSet(Mode.CHANGE_TARGET, new BlockId(2)));
        final BlockId first = cfg.addBlock();
        cfg.addBlock();
        final ValueId from = cfg.addParameter(cfg.entry());
        final ValueId to = cfg.addParameter(cfg.entry());
        cfg.append(cfg.entry(), new Shape(
                0,
                true,
                List.of(new BlockCall(first, List.of(from))),
                List.of()));
        cfg.alias(from, to);

        assertThatIllegalArgumentException()
                .isThrownBy(cfg::compactAliases)
                .withMessageContaining("changes successor target");
    }

    @Test
    @DisplayName("removeParameter batches calls from one terminator into one successor rebuild")
    void batchesSameSourceCalls() {
        final ShapeSet instructionSet = new ShapeSet(Mode.NORMAL, null);
        final Cfg<Shape> cfg = Cfg.create(instructionSet);
        final BlockId target = cfg.addBlock();
        final ValueId removedParameter = cfg.addParameter(target);
        final ValueId retainedParameter = cfg.addParameter(target);
        final ValueId firstArgument = cfg.addParameter(cfg.entry());
        final ValueId secondArgument = cfg.addParameter(cfg.entry());
        final ValueId thirdArgument = cfg.addParameter(cfg.entry());
        final ValueId fourthArgument = cfg.addParameter(cfg.entry());
        final ValueId fifthArgument = cfg.addParameter(cfg.entry());
        cfg.append(cfg.entry(), new Shape(0, true, List.of(
                new BlockCall(target, List.of(firstArgument, firstArgument)),
                new BlockCall(target, List.of(secondArgument, secondArgument)),
                new BlockCall(target, List.of(thirdArgument, thirdArgument)),
                new BlockCall(target, List.of(fourthArgument, fourthArgument)),
                new BlockCall(target, List.of(fifthArgument, fifthArgument))), List.of()));

        cfg.removeParameter(target, 0);

        assertAll(
                () -> assertThat(cfg.isDefined(removedParameter)).isFalse(),
                () -> assertThat(cfg.parameters(target)).containsExactly(retainedParameter),
                () -> assertThat(cfg.successors(cfg.entry())).containsExactly(
                        new BlockCall(target, List.of(firstArgument)),
                        new BlockCall(target, List.of(secondArgument)),
                        new BlockCall(target, List.of(thirdArgument)),
                        new BlockCall(target, List.of(fourthArgument)),
                        new BlockCall(target, List.of(fifthArgument))),
                () -> assertThat(instructionSet.successorRebuildCount()).isOne());
    }

    @Test
    @DisplayName("removeParameter leaves the graph unchanged when a later rebuild fails")
    void leavesGraphUnchangedWhenLaterSuccessorRebuildFails() {
        final Cfg<Shape> cfg = Cfg.create(new ShapeSet(Mode.KEEP_ORIGINAL_SUCCESSORS_FOR_OPERAND, null));
        final BlockId target = cfg.addBlock();
        final BlockId firstSource = cfg.addBlock();
        final BlockId secondSource = cfg.addBlock();
        final ValueId removedParameter = cfg.addParameter(target);
        final ValueId retainedParameter = cfg.addParameter(target);
        final ValueId firstArgument = cfg.addParameter(firstSource);
        final ValueId secondArgument = cfg.addParameter(secondSource);
        final BlockCall firstCall = new BlockCall(target, List.of(firstArgument, firstArgument));
        final BlockCall secondCall = new BlockCall(target, List.of(secondArgument, secondArgument));
        cfg.append(firstSource, new Shape(0, true, List.of(firstCall), List.of()));
        cfg.append(secondSource, new Shape(0, true, List.of(secondCall), List.of(secondArgument)));
        final long version = cfg.version();

        assertThatIllegalArgumentException()
                .isThrownBy(() -> cfg.removeParameter(target, 0))
                .withMessage("withSuccessors did not install the requested calls");

        assertAll(
                () -> assertThat(cfg.parameters(target)).containsExactly(removedParameter, retainedParameter),
                () -> assertThat(cfg.isDefined(removedParameter)).isTrue(),
                () -> assertThat(cfg.definition(retainedParameter))
                        .isEqualTo(new ValueDef.Parameter(target, 1)),
                () -> assertThat(cfg.successors(firstSource)).containsExactly(firstCall),
                () -> assertThat(cfg.successors(secondSource)).containsExactly(secondCall),
                () -> assertThat(cfg.version()).isEqualTo(version));
    }

    @Test
    @DisplayName("removeParameter rejects an incompatible withSuccessors result")
    void rejectsWrongSizedSuccessorRebuild() {
        final Cfg<Shape> cfg = Cfg.create(new ShapeSet(Mode.DROP_SUCCESSOR, null));
        final BlockId target = cfg.addBlock();
        final ValueId parameter = cfg.addParameter(target);
        final ValueId argument = cfg.addParameter(cfg.entry());
        cfg.append(cfg.entry(), new Shape(
                0,
                true,
                List.of(new BlockCall(target, List.of(argument))),
                List.of()));

        assertThatIllegalArgumentException()
                .isThrownBy(() -> cfg.removeParameter(target, parameter.index()))
                .withMessageContaining("successors but current instruction has");
    }

    @Test
    @DisplayName("removeParameter rejects a null successor rebuild")
    void rejectsNullSuccessorRebuild() {
        final Cfg<Shape> cfg = Cfg.create(new ShapeSet(Mode.NULL_SUCCESSOR_REBUILD, null));
        final BlockId target = cfg.addBlock();
        final ValueId parameter = cfg.addParameter(target);
        final ValueId argument = cfg.addParameter(cfg.entry());
        cfg.append(cfg.entry(), new Shape(
                0,
                true,
                List.of(new BlockCall(target, List.of(argument))),
                List.of()));

        assertThatNullPointerException()
                .isThrownBy(() -> cfg.removeParameter(target, parameter.index()))
                .withMessage("withSuccessors result");
    }

    /**
     * Stores all observable instruction shape in one immutable test value.
     *
     * @param results the reported result count
     * @param terminator whether the shape terminates its block
     * @param successors the ordered successor calls
     * @param operands the ordinary value operands
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Shape(int results,
            boolean terminator,
            @NotNull @Unmodifiable List<BlockCall> successors,
            @NotNull @Unmodifiable List<ValueId> operands) {

        /**
         * Copies both list components.
         *
         * @throws NullPointerException if a list or element is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        private Shape {
            successors = List.copyOf(successors);
            operands = List.copyOf(operands);
        }
    }

    /**
     * Selects one deliberate adapter-contract violation.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private enum Mode {

        /**
         * Preserves every structural property.
         */
        NORMAL,

        /**
         * Changes result count from {@code mapValues}.
         */
        CHANGE_RESULT_COUNT,

        /**
         * Changes a successor target from {@code mapValues}.
         */
        CHANGE_TARGET,

        /**
         * Drops all successors from {@code withSuccessors}.
         */
        DROP_SUCCESSOR,

        /**
         * Retains original successors when the rebuilt instruction has an ordinary operand.
         */
        KEEP_ORIGINAL_SUCCESSORS_FOR_OPERAND,

        /**
         * Returns {@code null} from {@code withSuccessors}.
         */
        NULL_SUCCESSOR_REBUILD
    }

    /**
     * Implements the shape instruction model with one selectable contract violation.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class ShapeSet implements InstructionSet<Shape> {

        /**
         * Selects the behavior of rebuilding methods.
         */
        @NotNull
        private final Mode mode;

        /**
         * Supplies the replacement target in target-change mode.
         */
        @Nullable
        private final BlockId replacementTarget;

        /**
         * Counts successor-rebuild observations for batching regression coverage.
         */
        private int successorRebuildCount;


        /**
         * Creates one test adapter.
         *
         * @param mode the selected behavior
         * @param replacementTarget the optional replacement target
         */
        private ShapeSet(@NotNull final Mode mode,
                @Nullable final BlockId replacementTarget) {
            this.mode = Objects.requireNonNull(mode, "mode");
            this.replacementTarget = replacementTarget;
        }

        /**
         * Returns the observed count of successor rebuilds.
         *
         * @return the number of {@link #withSuccessors(Shape, List)} calls
         */
        private int successorRebuildCount() {
            return this.successorRebuildCount;
        }

        /**
         * Returns the shape's declared result count unchanged.
         *
         * @param instruction the shape to inspect
         * @return its declared count
         */
        @Override
        public int resultCount(@NotNull final Shape instruction) {
            return instruction.results();
        }

        /**
         * Returns the shape's ordinary operands.
         *
         * @param instruction the shape to inspect
         * @return its immutable operands
         */
        @NotNull
        @Unmodifiable
        @Override
        public List<ValueId> operands(@NotNull final Shape instruction) {
            return instruction.operands();
        }

        /**
         * Returns the shape's terminator flag.
         *
         * @param instruction the shape to inspect
         * @return its declared flag
         */
        @Override
        public boolean isTerminator(@NotNull final Shape instruction) {
            return instruction.terminator();
        }

        /**
         * Returns the shape's successor calls.
         *
         * @param instruction the shape to inspect
         * @return its immutable calls
         */
        @NotNull
        @Unmodifiable
        @Override
        public List<BlockCall> successors(@NotNull final Shape instruction) {
            return instruction.successors();
        }

        /**
         * Maps all values and applies the selected deliberate violation.
         *
         * @param instruction the shape to map
         * @param mapping the value mapping
         * @return the mapped shape
         */
        @NotNull
        @Override
        public Shape mapValues(@NotNull final Shape instruction,
                @NotNull final UnaryOperator<ValueId> mapping) {
            final ArrayList<ValueId> operands = new ArrayList<>();
            for (final ValueId operand : instruction.operands()) {
                operands.add(mapping.apply(operand));
            }
            final ArrayList<BlockCall> calls = new ArrayList<>();
            for (final BlockCall call : instruction.successors()) {
                final ArrayList<ValueId> arguments = new ArrayList<>();
                for (final ValueId argument : call.arguments()) {
                    arguments.add(mapping.apply(argument));
                }
                final BlockId target = this.mode == Mode.CHANGE_TARGET
                        ? Objects.requireNonNull(this.replacementTarget, "replacementTarget")
                        : call.target();
                calls.add(new BlockCall(target, arguments));
            }
            final int results = this.mode == Mode.CHANGE_RESULT_COUNT
                    ? instruction.results() + 1
                    : instruction.results();
            return new Shape(results, instruction.terminator(), calls, operands);
        }

        /**
         * Rebuilds a shape with supplied calls or applies the selected contract violation.
         *
         * @param instruction the shape to rebuild
         * @param successors the replacement calls
         * @return the rebuilt shape
         */
        @NotNull
        @Override
        public Shape withSuccessors(@NotNull final Shape instruction,
                @NotNull @Unmodifiable final List<BlockCall> successors) {
            this.successorRebuildCount++;
            if (this.mode == Mode.NULL_SUCCESSOR_REBUILD) {
                return null;
            }
            final List<BlockCall> calls;
            if (this.mode == Mode.DROP_SUCCESSOR) {
                calls = List.of();
            } else if (this.mode == Mode.KEEP_ORIGINAL_SUCCESSORS_FOR_OPERAND
                    && !instruction.operands().isEmpty()) {
                calls = instruction.successors();
            } else {
                calls = successors;
            }
            return new Shape(instruction.results(), instruction.terminator(), calls, instruction.operands());
        }
    }
}
