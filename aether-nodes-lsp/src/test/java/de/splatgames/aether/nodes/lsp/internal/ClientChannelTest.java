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
package de.splatgames.aether.nodes.lsp.internal;

import de.splatgames.aether.nodes.json.JsonString;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Tests bounded client-channel failure and duration rendering.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ClientChannelTest {

    @Test
    @DisplayName("positive durations use whole seconds or rounded-up milliseconds")
    void formatsDurations() {
        assertThat(ClientChannel.formatDuration(Duration.ofSeconds(30))).isEqualTo("30s");
        assertThat(ClientChannel.formatDuration(Duration.ofMillis(50))).isEqualTo("50ms");
        assertThat(ClientChannel.formatDuration(Duration.ofNanos(1))).isEqualTo("1ms");
        assertThat(ClientChannel.formatDuration(Duration.ofMillis(1_500))).isEqualTo("1500ms");
        assertThat(ClientChannel.formatDuration(Duration.ofSeconds(2))).isEqualTo("2s");
    }

    @Test
    @DisplayName("exception text normalizes line endings and bounds surrogate-safe output")
    void formatsExceptionText() {
        assertThat(ClientChannel.exceptionText(new IllegalStateException("a\r\nb\rc\nd")))
                .isEqualTo("java.lang.IllegalStateException: a b c d");
        assertThat(ClientChannel.exceptionText(new IllegalStateException()))
                .isEqualTo("java.lang.IllegalStateException");
        final String value = "a".repeat(299) + "𐐀" + "b";
        final String bounded = ClientChannel.bounded(value);
        assertThat(bounded).hasSize(302).endsWith("...").doesNotContain("\uD801...");
        assertThat(ClientChannel.bounded("short")).isEqualTo("short");
    }

    @Test
    @DisplayName("client requests fail before initialization and without a running endpoint")
    void gatesClientRequests() {
        final LifecycleGate gate = new LifecycleGate();
        final ClientChannel channel = new ClientChannel(gate);

        assertThatThrownBy(() -> channel.request("test/x", null).get(60, TimeUnit.SECONDS))
                .hasRootCauseMessage("the language server cannot send requests before initialization");
        gate.markInitialized();
        assertThatThrownBy(() -> channel.request("test/x", null).get(60, TimeUnit.SECONDS))
                .hasRootCauseMessage("the language server is not running");
    }

    @Test
    @DisplayName("a non-running endpoint drops or fails before validating outgoing parameter shape")
    void defersOutgoingParameterValidationUntilTheEndpointRuns() {
        final ClientChannel channel = new ClientChannel(new LifecycleGate());
        final JsonString invalidParams = new JsonString("not-an-object-or-array");

        assertThatCode(() -> channel.notify("test/x", invalidParams)).doesNotThrowAnyException();
        assertThatThrownBy(() -> channel.request("test/x", invalidParams).get(60, TimeUnit.SECONDS))
                .hasRootCauseMessage("the language server cannot send requests before initialization");
    }

    @Test
    @DisplayName("formatting helpers reject null and non-positive inputs")
    void rejectsInvalidFormattingInputs() {
        assertAll(
                () -> assertThatNullPointerException().isThrownBy(() -> ClientChannel.bounded(null))
                        .withMessage("value"),
                () -> assertThatNullPointerException().isThrownBy(() -> ClientChannel.exceptionText(null))
                        .withMessage("failure"),
                () -> assertThatNullPointerException().isThrownBy(() -> ClientChannel.formatDuration(null))
                        .withMessage("duration"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> ClientChannel.formatDuration(Duration.ZERO))
                        .withMessage("duration must be positive: PT0S"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> ClientChannel.formatDuration(Duration.ofNanos(-1)))
                        .withMessage("duration must be positive: PT-0.000000001S"));
    }
}
