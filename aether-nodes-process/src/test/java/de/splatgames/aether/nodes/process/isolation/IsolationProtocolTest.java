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

package de.splatgames.aether.nodes.process.isolation;

import org.junit.jupiter.api.Test;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Pins the public protocol vocabulary and resource bounds.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class IsolationProtocolTest {

    @Test
    void exposesVersionOneConstants() {
        assertAll(
                () -> assertThat(IsolationProtocol.READY).isEqualTo("aether/ready"),
                () -> assertThat(IsolationProtocol.INITIALIZE).isEqualTo("aether/initialize"),
                () -> assertThat(IsolationProtocol.RUN).isEqualTo("aether/run"),
                () -> assertThat(IsolationProtocol.LOG).isEqualTo("aether/log"),
                () -> assertThat(IsolationProtocol.SHUTDOWN).isEqualTo("aether/shutdown"),
                () -> assertThat(IsolationProtocol.TASK_LOAD_FAILED).isEqualTo(-33_003),
                () -> assertThat(IsolationProtocol.TASK_BUG).isEqualTo(-33_004),
                () -> assertThat(IsolationProtocol.PROTOCOL_VERSION).isEqualTo(1),
                () -> assertThat(IsolationProtocol.MAX_LOG_CHARS).isEqualTo(65_536),
                () -> assertThat(IsolationProtocol.MAX_DIAGNOSTICS).isEqualTo(1_000),
                () -> assertThat(IsolationProtocol.MAX_MESSAGE_CHARS).isEqualTo(4_096),
                () -> assertThat(IsolationProtocol.DEFAULT_EVALUATION_STACK_BYTES).isEqualTo(67_108_864L),
                () -> assertThat(IsolationProtocol.DEADLINE_MARGIN).isEqualTo(Duration.ofMillis(100)),
                () -> assertThat(IsolationProtocol.HOST_JSON_LIMITS.maxDepth()).isEqualTo(128),
                () -> assertThat(IsolationProtocol.HEARTBEAT.interval()).isEqualTo(Duration.ofSeconds(1)),
                () -> assertThat(IsolationProtocol.HEARTBEAT.timeout()).isEqualTo(Duration.ofSeconds(5)));
    }
}
