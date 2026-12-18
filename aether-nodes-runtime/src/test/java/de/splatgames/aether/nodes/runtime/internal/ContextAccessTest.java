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

package de.splatgames.aether.nodes.runtime.internal;

import de.splatgames.aether.nodes.runtime.EvaluationAbort;
import de.splatgames.aether.nodes.runtime.ExecutionContext;
import de.splatgames.aether.nodes.runtime.ExecutionLimits;
import de.splatgames.aether.nodes.runtime.GuestFrame;
import de.splatgames.aether.nodes.runtime.StepLimitExceeded;
import de.splatgames.aether.nodes.runtime.ThunkCycleDetected;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies the install-once execution-context bridge used by lazy evaluation.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ContextAccessTest {

    @Test
    @DisplayName("a healthy context records a cycle with its current location")
    void cyclePoisonsHealthyContext() {
        final Span span = span();
        final ExecutionContext context = ExecutionContext.builder().build();
        context.statement(span);
        final List<GuestFrame> chain = List.of(new GuestFrame("a", span), new GuestFrame("a", span));

        final ThunkCycleDetected cycle = ContextAccess.cycle(context, chain);

        assertAll(
                () -> assertThat(context.abort()).isSameAs(cycle),
                () -> assertThat(cycle.chain()).containsExactlyElementsOf(chain),
                () -> assertThat(cycle.guestStackTrace().frames().getFirst().location()).isEqualTo(span));
    }

    @Test
    @DisplayName("cycle creation on a poisoned context rethrows the original abort")
    void cycleRethrowsStickyAbort() {
        final ExecutionLimits limits = ExecutionLimits.DEFAULTS.withMaxSteps(0L).withCheckWindow(1);
        final ExecutionContext context = ExecutionContext.builder().limits(limits).build();
        final StepLimitExceeded sticky = catchThrowableOfType(StepLimitExceeded.class, context::step);
        final List<GuestFrame> chain = List.of(new GuestFrame("a", null), new GuestFrame("a", null));

        final EvaluationAbort repeated = catchThrowableOfType(
                EvaluationAbort.class, () -> ContextAccess.cycle(context, chain));

        assertThat(repeated).isSameAs(sticky);
    }

    @Test
    @DisplayName("later accessor installation cannot replace the execution-context accessor")
    void installationIsFirstWins() {
        final ExecutionContext context = ExecutionContext.builder().build();
        final Object marker = new Object();
        ContextAccess.setForcing(context, marker);

        ContextAccess.install(new RejectingAccessor());

        assertThat(ContextAccess.forcing(context)).isSameAs(marker);
        ContextAccess.setForcing(context, null);
    }

    /**
     * Creates one stable source span for trace assertions.
     *
     * @return a one-unit span
     */
    @NotNull
    private static Span span() {
        final SourceMap sources = SourceMap.create();
        return sources.addRoot(SourceText.of("context-access", "x")).span(0, 1);
    }

    /**
     * Accessor candidate whose invocation proves that first-wins installation was violated.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class RejectingAccessor implements ContextAccess.Accessor {

        /**
         * Rejects unexpected replacement.
         *
         * @param context the ignored context
         * @return never returns normally
         */
        @Nullable
        @Override
        public Object forcing(@NotNull final ExecutionContext context) {
            throw new AssertionError("later accessor replaced the first");
        }

        /**
         * Rejects unexpected replacement.
         *
         * @param context the ignored context
         * @param thunk the ignored forcing object
         */
        @Override
        public void setForcing(@NotNull final ExecutionContext context, @Nullable final Object thunk) {
            throw new AssertionError("later accessor replaced the first");
        }

        /**
         * Rejects unexpected replacement.
         *
         * @param context the ignored context
         * @param chain the ignored cycle chain
         * @return never returns normally
         */
        @NotNull
        @Override
        public ThunkCycleDetected cycle(@NotNull final ExecutionContext context,
                                        @NotNull final List<GuestFrame> chain) {
            throw new AssertionError("later accessor replaced the first");
        }
    }
}
