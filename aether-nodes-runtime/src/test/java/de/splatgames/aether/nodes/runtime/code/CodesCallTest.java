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

package de.splatgames.aether.nodes.runtime.code;

import de.splatgames.aether.nodes.runtime.CallDepthExceeded;
import de.splatgames.aether.nodes.runtime.ExecutionContext;
import de.splatgames.aether.nodes.runtime.ExecutionLimits;
import de.splatgames.aether.nodes.runtime.GuestCallSite;
import de.splatgames.aether.nodes.runtime.frame.Frame;
import de.splatgames.aether.nodes.runtime.frame.SlotScope;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies guest-call bracketing and cleanup on every exit path.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class CodesCallTest {

    /**
     * Reusable site for call-depth tests.
     */
    @NotNull
    private static final GuestCallSite SITE = new GuestCallSite("f", null);

    @Test
    @DisplayName("a rejected nested entry preserves the call-depth abort and restores outer depth")
    void rejectedEnterDoesNotExitUnenteredCall() {
        final ExecutionContext context = ExecutionContext.builder()
                .limits(ExecutionLimits.DEFAULTS.withMaxCallDepth(1))
                .build();
        final ObjectCode nested = Codes.call(SITE, Codes.call(SITE, Codes.constant("unreached")));

        assertThatThrownBy(() -> nested.execute(frame(), context)).isInstanceOf(CallDepthExceeded.class);
        assertThat(context.depth()).isZero();
    }

    @Test
    @DisplayName("a throwing body restores call depth before propagating its exception")
    void throwingBodyRestoresDepth() {
        final ExecutionContext context = ExecutionContext.builder().build();
        final IllegalArgumentException failure = new IllegalArgumentException("body failed");
        final ObjectCode call = Codes.call(SITE, (frame, ignoredContext) -> {
            throw failure;
        });

        assertThatThrownBy(() -> call.execute(frame(), context)).isSameAs(failure);
        assertThat(context.depth()).isZero();
    }

    @Test
    @DisplayName("a successful body observes active depth one and its value is returned")
    void successfulBodyIsBracketed() {
        final ExecutionContext context = ExecutionContext.builder().build();
        final int[] observedDepth = {-1};
        final ObjectCode call = Codes.call(SITE, (frame, activeContext) -> {
            observedDepth[0] = activeContext.depth();
            return "value";
        });

        final Object result = call.execute(frame(), context);

        assertAll(
                () -> assertThat(result).isEqualTo("value"),
                () -> assertThat(observedDepth[0]).isEqualTo(1),
                () -> assertThat(context.depth()).isZero());
    }

    @Test
    @DisplayName("call construction rejects null site and body")
    void rejectsNullArguments() {
        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> Codes.call(null, Codes.constant(null)))
                        .withMessage("site"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> Codes.call(SITE, null))
                        .withMessage("body"));
    }

    /**
     * Creates a sealed zero-slot frame for call tests.
     *
     * @return a fresh frame
     */
    @NotNull
    private static Frame frame() {
        final SlotScope scope = SlotScope.function("test");
        scope.close();
        return new Frame(scope.layout(), null);
    }
}
