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

import de.splatgames.aether.nodes.ir.cfg.BlockId;
import de.splatgames.aether.nodes.ir.cfg.Cfg;
import de.splatgames.aether.nodes.ir.cfg.Edge;
import de.splatgames.aether.nodes.ir.cfg.InstId;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies identity defaults supplied by the dataflow analysis SPI.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class DataflowAnalysisTest {

    @Test
    @DisplayName("default hooks preserve states and compare them by equality")
    void defaultsAreIdentityOperations() {
        final DataflowAnalysis<DfInst, DenseBits> analysis = new MinimalAnalysis();
        final Cfg<DfInst> cfg = DfPrograms.open();
        final BlockId entry = cfg.entry();
        final Edge edge = new Edge(entry, 0, entry);
        final DenseBits previous = DenseBits.of(1);
        final DenseBits next = DenseBits.of(1, 2);

        assertAll(
                () -> assertThat(analysis.atBlockStart(cfg, entry, previous)).isSameAs(previous),
                () -> assertThat(analysis.edge(cfg, edge, previous)).isSameAs(previous),
                () -> assertThat(analysis.same(previous, DenseBits.of(1))).isTrue(),
                () -> assertThat(analysis.same(previous, next)).isFalse(),
                () -> assertThat(analysis.widen(previous, next)).isSameAs(next));
    }

    @Test
    @DisplayName("default hooks reject required null arguments")
    @SuppressWarnings("NullArgumentForNonNullParameter")
    void defaultsRejectNulls() {
        final DataflowAnalysis<DfInst, DenseBits> analysis = new MinimalAnalysis();
        final Cfg<DfInst> cfg = DfPrograms.open();
        final BlockId entry = cfg.entry();
        final Edge edge = new Edge(entry, 0, entry);
        final DenseBits state = DenseBits.empty();

        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> analysis.atBlockStart(null, entry, state)),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> analysis.atBlockStart(cfg, null, state)),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> analysis.atBlockStart(cfg, entry, null)),
                () -> assertThatNullPointerException().isThrownBy(() -> analysis.edge(null, edge, state)),
                () -> assertThatNullPointerException().isThrownBy(() -> analysis.edge(cfg, null, state)),
                () -> assertThatNullPointerException().isThrownBy(() -> analysis.edge(cfg, edge, null)),
                () -> assertThatNullPointerException().isThrownBy(() -> analysis.same(null, state)),
                () -> assertThatNullPointerException().isThrownBy(() -> analysis.same(state, null)),
                () -> assertThatNullPointerException().isThrownBy(() -> analysis.widen(null, state)),
                () -> assertThatNullPointerException().isThrownBy(() -> analysis.widen(state, null)));
    }

    /**
     * Supplies only required hooks so tests exercise interface defaults directly.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class MinimalAnalysis implements DataflowAnalysis<DfInst, DenseBits> {

        /**
         * Returns the fixture name.
         *
         * @return the fixture name
         */
        @NotNull
        @Override
        public String name() {
            return "minimal";
        }

        /**
         * Selects forward flow.
         *
         * @return {@link Direction#FORWARD}
         */
        @NotNull
        @Override
        public Direction direction() {
            return Direction.FORWARD;
        }

        /**
         * Returns the empty state.
         *
         * @return the empty state
         */
        @NotNull
        @Override
        public DenseBits bottom() {
            return DenseBits.empty();
        }

        /**
         * Returns the empty boundary.
         *
         * @return the empty state
         */
        @NotNull
        @Override
        public DenseBits boundary() {
            return DenseBits.empty();
        }

        /**
         * Unions two fixture states.
         *
         * @param a the first state
         * @param b the second state
         * @return their union
         */
        @NotNull
        @Override
        public DenseBits join(@NotNull final DenseBits a, @NotNull final DenseBits b) {
            return a.union(b);
        }

        /**
         * Preserves a state across an instruction.
         *
         * @param cfg the fixture CFG
         * @param instruction the instruction id
         * @param state the unchanged state
         * @return {@code state}
         */
        @NotNull
        @Override
        public DenseBits transfer(@NotNull final Cfg<DfInst> cfg,
                @NotNull final InstId instruction,
                @NotNull final DenseBits state) {
            return state;
        }
    }
}
