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

package de.splatgames.aether.nodes.runtime.lazy;

import de.splatgames.aether.nodes.runtime.ExecutionContext;
import de.splatgames.aether.nodes.runtime.ExecutionLimits;
import de.splatgames.aether.nodes.runtime.GuestFrame;
import de.splatgames.aether.nodes.runtime.ThunkCycleDetected;
import de.splatgames.aether.nodes.runtime.internal.ContextAccess;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies cycle reporting when a forcing thunk is re-entered through another execution context.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ThunkCrossContextTest {

    @Test
    @DisplayName("cross-context re-entry poisons only the second context and includes its forcing chain")
    void crossContextReentryUsesSecondContextChain() {
        final AtomicReference<ExecutionContext> secondContext = new AtomicReference<>();
        final AtomicReference<Thunk<String>> target = new AtomicReference<>();
        final AtomicReference<Thunk<String>> intermediate = new AtomicReference<>();
        final Thunk<String> thunk = Thunk.of("t", null, first -> {
            final ExecutionContext second = ExecutionContext.builder()
                    .limits(ExecutionLimits.DEFAULTS.withMaxCallDepth(1))
                    .build();
            secondContext.set(second);
            final Thunk<String> p = Thunk.of("p", null, ignored -> target.get().force(second));
            intermediate.set(p);
            return p.force(second);
        });
        target.set(thunk);
        final ExecutionContext first = ExecutionContext.builder().build();

        final ThunkCycleDetected cycle = catchThrowableOfType(ThunkCycleDetected.class, () -> thunk.force(first));
        final ExecutionContext second = secondContext.get();
        final Thunk<String> p = intermediate.get();

        assertAll(
                () -> assertThat(cycle.chain()).containsExactly(
                        new GuestFrame("t", null), new GuestFrame("p", null), new GuestFrame("t", null)),
                () -> assertThat(first.abort()).isNull(),
                () -> assertThat(second.abort()).isSameAs(cycle),
                () -> assertThat(thunk.isForcing()).isFalse(),
                () -> assertThat(thunk.hasFailed()).isFalse(),
                () -> assertThat(p.isForcing()).isFalse(),
                () -> assertThat(first.depth()).isZero(),
                () -> assertThat(second.depth()).isZero(),
                () -> assertThat(ContextAccess.forcing(first)).isNull(),
                () -> assertThat(ContextAccess.forcing(second)).isNull());
    }
}
