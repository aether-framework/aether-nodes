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

package de.splatgames.aether.nodes.examples.snippets.core;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Verifies exact results documented by the compiled control snippets.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ControlSnippetsTest {

    @Test
    @DisplayName("budgetLoop stops at the configured step limit")
    void budgetLoopStopsAtLimit() {
        assertEquals("1000: step limit of 1000 exceeded", ControlSnippets.budgetLoop());
    }

    @Test
    @DisplayName("nestingDepth reports the first rejected nesting level")
    void nestingDepthReportsLimit() {
        assertEquals("nesting depth limit of 3 exceeded", ControlSnippets.nestingDepth());
    }

    @Test
    @DisplayName("sharedSteps retains sticky exhaustion identity")
    void sharedStepsRetainsExhaustion() {
        assertArrayEquals(new boolean[]{true, false, true}, ControlSnippets.sharedSteps());
    }

    @Test
    @DisplayName("linkedRequest observes parent cancellation and callback order")
    void linkedRequestObservesCancellation() {
        assertEquals(List.of("request cancelled", "true"), ControlSnippets.linkedRequest());
    }

    @Test
    @DisplayName("polling completes four items before cancellation becomes visible")
    void pollingStopsAfterFourItems() {
        assertEquals(4, ControlSnippets.polling());
    }

    @Test
    @DisplayName("captureOutcome returns the successful computed value")
    void captureOutcomeReturnsValue() {
        assertEquals("compiled", ControlSnippets.captureOutcome());
    }

    @Test
    @DisplayName("outcomeValueOrThrow catches the diagnostic boundary exception")
    void outcomeValueOrThrowReturnsMessage() {
        assertEquals("error: missing result", ControlSnippets.outcomeValueOrThrow());
    }

    @Test
    @DisplayName("abortReason renders the exhausted machine limit")
    void abortReasonRendersLimit() {
        assertEquals("steps: 1024", ControlSnippets.abortReason());
    }
}
