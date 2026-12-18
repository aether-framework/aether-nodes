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

package de.splatgames.aether.nodes.runtime.debug;

import de.splatgames.aether.nodes.runtime.ExecutionContext;
import de.splatgames.aether.nodes.runtime.ExecutionLimits;
import de.splatgames.aether.nodes.runtime.GuestCallSite;
import de.splatgames.aether.nodes.runtime.StepLimitExceeded;
import de.splatgames.aether.nodes.source.Span;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Verifies the inert defaults of the execution-hook extension interface.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ExecutionHooksTest {

    @Test
    @DisplayName("all execution hook defaults are inert")
    void defaultsDoNothing() {
        final ExecutionHooks hooks = new ExecutionHooks() {
        };
        final Span span = Span.of(0, 1, 2);
        final GuestCallSite site = new GuestCallSite("f", span);
        final ExecutionContext context = ExecutionContext.create();
        final ExecutionContext aborted = ExecutionContext.builder()
                .limits(ExecutionLimits.DEFAULTS.withMaxSteps(0L))
                .build();
        final StepLimitExceeded failure = assertThrows(StepLimitExceeded.class, aborted::step);

        assertAll(
                () -> assertFalse(hooks.wantsStatements()),
                () -> assertDoesNotThrow(() -> hooks.onStatement(context, span)),
                () -> assertDoesNotThrow(() -> hooks.onCallEnter(context, site)),
                () -> assertDoesNotThrow(() -> hooks.onCallExit(context, site)),
                () -> assertDoesNotThrow(() -> hooks.onAbort(aborted, failure)));
    }
}
