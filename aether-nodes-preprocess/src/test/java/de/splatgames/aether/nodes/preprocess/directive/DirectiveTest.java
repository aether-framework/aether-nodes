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

package de.splatgames.aether.nodes.preprocess.directive;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.preprocess.PreprocessLimits;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies directive callback typing and invocation with an engine-specific context subtype.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class DirectiveTest {

    @Test
    @DisplayName("a general directive handles an engine-specific context through a contravariant target")
    void generalDirectiveHandlesSpecificContext() {
        final SourceUnit unit = SourceUnit.standalone(SourceText.of("test", "#echo hello"));
        final DirectiveLine line = DirectiveLine.of(unit, unit.span(0, 11), unit.span(1, 5));
        final TestContext context = new TestContext(unit, Diagnostics.create());
        final Directive<DirectiveContext> directive = (current, currentLine) ->
                new DirectiveOutcome.EmitCopy(currentLine.argument());
        final Directive<? super TestContext> target = directive;

        final DirectiveOutcome result = target.handle(context, line);
        context.diagnostics().finish();

        assertThat(result).isEqualTo(new DirectiveOutcome.EmitCopy(unit.span(6, 11)));
    }

    /**
     * Supplies the real source and diagnostics collaborators needed by directive callback tests.
     *
     * <p>Operations irrelevant to the callback under test fail immediately instead of hiding accidental use. The
     * examples module has its own equivalent fake because test sources are not shared across module boundaries.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    static final class TestContext implements DirectiveContext {

        /**
         * Stores the callback's exact source unit.
         */
        @NotNull
        private final SourceUnit unit;

        /**
         * Stores the callback's open diagnostics collector.
         */
        @NotNull
        private final Diagnostics diagnostics;

        /**
         * Creates a callback context around real source and diagnostics values.
         *
         * @param unit the current source unit
         * @param diagnostics the open diagnostics collector
         */
        TestContext(@NotNull final SourceUnit unit, @NotNull final Diagnostics diagnostics) {
            this.unit = unit;
            this.diagnostics = diagnostics;
        }

        /**
         * Returns the current unit's map.
         *
         * @return the live source map
         */
        @NotNull
        @Override
        public SourceMap sources() {
            return this.unit.map();
        }

        /**
         * Returns the supplied diagnostics collector.
         *
         * @return the open collector
         */
        @NotNull
        @Override
        public Diagnostics diagnostics() {
            return this.diagnostics;
        }

        /**
         * Returns the supplied current unit.
         *
         * @return the exact callback unit
         */
        @NotNull
        @Override
        public SourceUnit currentUnit() {
            return this.unit;
        }

        /**
         * Returns finite default limits.
         *
         * @return the shared defaults
         */
        @NotNull
        @Override
        public PreprocessLimits limits() {
            return PreprocessLimits.defaults();
        }

        /**
         * Returns the non-cancelling signal.
         *
         * @return {@link Cancellation#NONE}
         */
        @NotNull
        @Override
        public Cancellation cancellation() {
            return Cancellation.NONE;
        }

        /**
         * Recognizes one fixed definition for evaluator tests.
         *
         * @param name the queried name
         * @return {@code true} only for {@code defined}
         */
        @Override
        public boolean isDefined(@NotNull final String name) {
            return "defined".equals(name);
        }

        /**
         * Rejects unused access to conditional state.
         *
         * @return never returns normally
         * @throws UnsupportedOperationException always
         */
        @NotNull
        @Override
        public ConditionalState conditionals() {
            throw new UnsupportedOperationException("conditionals");
        }

        /**
         * Rejects unused access to include services.
         *
         * @return never returns normally
         * @throws UnsupportedOperationException always
         */
        @NotNull
        @Override
        public IncludeService includes() {
            throw new UnsupportedOperationException("includes");
        }

        /**
         * Rejects unused line-remapping requests.
         *
         * @param line the unused directive line
         * @param nextLine the unused next line
         * @param presentedName the unused presented name
         * @throws UnsupportedOperationException always
         */
        @Override
        public void remapLines(@NotNull final DirectiveLine line,
                final int nextLine,
                @Nullable final String presentedName) {
            throw new UnsupportedOperationException("remapLines");
        }

        /**
         * Rejects unused presumed-line queries.
         *
         * @param line the unused directive line
         * @return never returns normally
         * @throws UnsupportedOperationException always
         */
        @Override
        public int presumedLine(@NotNull final DirectiveLine line) {
            throw new UnsupportedOperationException("presumedLine");
        }
    }
}
