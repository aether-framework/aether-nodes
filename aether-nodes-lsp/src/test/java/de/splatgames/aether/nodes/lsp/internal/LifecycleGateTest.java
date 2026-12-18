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

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Tests lifecycle request errors, notification filtering and exit status.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class LifecycleGateTest {

    @Test
    @DisplayName("uninitialized traffic accepts initialize and exit only")
    void gatesUninitializedTraffic() {
        final LifecycleGate gate = new LifecycleGate();

        assertThat(gate.state()).isEqualTo(LifecycleGate.State.UNINITIALIZED);
        assertThat(gate.beforeRequest("initialize")).isNull();
        assertThat(gate.beforeRequest("test/x").code()).isEqualTo(-32002);
        assertThat(gate.beforeRequest("test/x").message()).isEqualTo("server not initialized");
        assertThat(gate.beforeNotification("textDocument/didOpen")).isFalse();
        assertThat(gate.beforeNotification("exit")).isTrue();
    }

    @Test
    @DisplayName("initialized state accepts ordinary traffic and rejects repeated initialize")
    void gatesInitializedTraffic() {
        final LifecycleGate gate = new LifecycleGate();
        gate.markInitialized();

        assertThat(gate.state()).isEqualTo(LifecycleGate.State.INITIALIZED);
        assertThat(gate.beforeRequest("test/x")).isNull();
        assertThat(gate.beforeRequest("initialize").code()).isEqualTo(-32600);
        assertThat(gate.beforeRequest("initialize").message())
                .isEqualTo("initialize may only be sent once");
        assertThat(gate.beforeNotification("textDocument/didOpen")).isTrue();
        assertThat(gate.beforeNotification("exit")).isTrue();
    }

    @Test
    @DisplayName("shutdown rejects every request and drops notifications except exit")
    void gatesShutdownTraffic() {
        final LifecycleGate gate = new LifecycleGate();
        gate.markInitialized();
        assertThat(gate.markInitializedNotified()).isTrue();
        assertThat(gate.markInitializedNotified()).isFalse();
        gate.markShutdown();

        assertThat(gate.beforeRequest("shutdown").code()).isEqualTo(-32600);
        assertThat(gate.beforeRequest("initialize").message()).isEqualTo("server is shutting down");
        assertThat(gate.beforeNotification("$/setTrace")).isFalse();
        assertThat(gate.beforeNotification("exit")).isTrue();
        gate.markExited();
        assertThat(gate.state()).isEqualTo(LifecycleGate.State.EXITED);
        assertThat(gate.exitCode()).isZero();
        assertThat(gate.beforeRequest("test/x").code()).isEqualTo(-32600);
        assertThat(gate.beforeNotification("test/x")).isFalse();
    }

    @Test
    @DisplayName("direct method gates reject null names")
    void rejectsNullMethods() {
        final LifecycleGate gate = new LifecycleGate();

        assertAll(
                () -> assertThatNullPointerException().isThrownBy(() -> gate.beforeRequest((String) null))
                        .withMessage("method"),
                () -> assertThatNullPointerException().isThrownBy(() -> gate.beforeNotification((String) null))
                        .withMessage("method"));
    }

    @Test
    @DisplayName("exit without shutdown selects status one")
    void marksUnorderlyExit() {
        final LifecycleGate gate = new LifecycleGate();
        gate.markInitialized();

        gate.markExited();

        assertThat(gate.exitCode()).isOne();
    }
}
