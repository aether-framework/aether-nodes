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

package de.splatgames.aether.nodes.kit.config.internal;

import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.diagnostic.report.ErrorReported;
import de.splatgames.aether.nodes.kit.config.ConfigLimits;
import de.splatgames.aether.nodes.kit.config.ConfigPath;
import de.splatgames.aether.nodes.kit.config.Definition;
import de.splatgames.aether.nodes.kit.config.KitConfigCodes;
import de.splatgames.aether.nodes.kit.config.merge.MergeContext;
import de.splatgames.aether.nodes.kit.config.value.ConfigValue;
import de.splatgames.aether.nodes.kit.config.value.IntegerValue;
import de.splatgames.aether.nodes.kit.config.value.ListValue;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies element-wise accumulation and list-size enforcement.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ListBuilderTest {

    @Test
    @DisplayName("scalars become one element and lists contribute element by element")
    void appendsScalarsAndLists() {
        final Definition first = definition(IntegerValue.of(1));
        final Definition second = definition(ListValue.of(IntegerValue.of(2), IntegerValue.of(3)));
        final FakeContext context = new FakeContext(List.of(first, second), ConfigLimits.defaults());
        final ListBuilder builder = new ListBuilder(context);

        builder.append(first, first.value());
        builder.append(second, second.value());

        assertAll(
                () -> assertThat(builder.size()).isEqualTo(3),
                () -> assertThat(builder.build().elements()).extracting(ListValue.Element::value)
                        .containsExactly(IntegerValue.of(1), IntegerValue.of(2), IntegerValue.of(3)));
        context.diagnostics().finish();
    }

    @Test
    @DisplayName("the first element above the limit reports once and all extras are dropped")
    void enforcesElementLimit() {
        final Definition first = definition(ListValue.of(IntegerValue.of(1), IntegerValue.of(2)));
        final Definition second = definition(IntegerValue.of(3));
        final FakeContext context = new FakeContext(
                List.of(first, second), ConfigLimits.defaults().withMaxListElements(2));
        final ListBuilder builder = new ListBuilder(context);

        builder.append(first, first.value());
        builder.append(second, second.value());
        builder.append(second, second.value());

        assertAll(
                () -> assertThat(builder.build().elements()).hasSize(2),
                () -> assertThat(context.diagnostics().snapshot().all())
                        .extracting(diagnostic -> diagnostic.code().id()).containsExactly("AN1027"));
        context.diagnostics().finish();
    }

    /**
     * Builds one definition at the fixed test path.
     *
     * @param value the definition value
     * @return a new unsequenced definition
     */
    @NotNull
    private static Definition definition(@NotNull final ConfigValue value) {
        return Definition.builder(ConfigPath.of("x"), value).build();
    }

    /**
     * Provides the subset of a merge context required by the list accumulator.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class FakeContext implements MergeContext {

        /**
         * Candidates exposed by the context.
         */
        @NotNull
        private final List<Definition> candidates;

        /**
         * Limits exposed by the context.
         */
        @NotNull
        private final ConfigLimits limits;

        /**
         * Collector receiving limit diagnostics.
         */
        @NotNull
        private final Diagnostics diagnostics = Diagnostics.create();

        /**
         * Creates a context with fixed candidates and limits.
         *
         * @param candidates the candidate list
         * @param limits the active limits
         */
        private FakeContext(@NotNull final List<Definition> candidates,
                @NotNull final ConfigLimits limits
        ) {
            this.candidates = candidates;
            this.limits = limits;
        }

        /**
         * Returns the fixed leaf path.
         *
         * @return {@code x}
         */
        @Override
        @NotNull
        public ConfigPath path() {
            return ConfigPath.of("x");
        }

        /**
         * Returns the test candidates.
         *
         * @return the candidate list
         */
        @Override
        @NotNull
        public List<Definition> candidates() {
            return this.candidates;
        }

        /**
         * Returns the test collector.
         *
         * @return the open collector
         */
        @Override
        @NotNull
        public Diagnostics diagnostics() {
            return this.diagnostics;
        }

        /**
         * Returns a candidate's direct value.
         *
         * @param candidate the candidate
         * @return the candidate value
         */
        @Override
        @NotNull
        public ConfigValue valueOf(@NotNull final Definition candidate) {
            return candidate.value();
        }

        /**
         * Returns the configured test limits.
         *
         * @return the limits
         */
        @Override
        @NotNull
        public ConfigLimits limits() {
            return this.limits;
        }

        /**
         * Emits a basic conflict proof for interface completeness.
         *
         * @param conflicting the conflicting candidates
         * @return the emitted proof
         */
        @Override
        @NotNull
        public ErrorReported reportConflict(@NotNull final List<Definition> conflicting) {
            return this.diagnostics.error(
                    KitConfigCodes.CONFLICTING_VALUES, null, Arg.code("path", "x"));
        }

        /**
         * Emits a basic unsupported-operation proof for interface completeness.
         *
         * @param candidate the unsupported candidate
         * @param strategyName the stable strategy name
         * @return the emitted proof
         */
        @Override
        @NotNull
        public ErrorReported reportUnsupported(@NotNull final Definition candidate,
                @NotNull final String strategyName
        ) {
            return this.diagnostics.error(
                    KitConfigCodes.UNSUPPORTED_OPERATION,
                    null,
                    Arg.code("strategy", strategyName),
                    Arg.keyword("operation", candidate.operation().name()),
                    Arg.code("path", "x"));
        }
    }
}
