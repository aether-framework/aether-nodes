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

package de.splatgames.aether.nodes.process.isolation.internal.host;

import de.splatgames.aether.nodes.process.isolation.IsolationProtocol;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

/**
 * Verifies bounded, surrogate-safe, failure-isolating host log forwarding.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class HostLogTest {

    @Test
    @DisplayName("a seventy-thousand-character log forwards exactly the protocol cap")
    void appliesProtocolCap() {
        final StringBuilder received = new StringBuilder();
        final HostLog log = new HostLog(received::append, IsolationProtocol.MAX_LOG_CHARS);
        log.accept("x".repeat(70_000));
        assertThat(received).hasSize(65_536);
        assertThat(log.dropped()).isEqualTo(4_464L);
    }

    @Test
    @DisplayName("a surrogate pair straddling the cap is dropped whole")
    void keepsSurrogatePairsWhole() {
        final StringBuilder received = new StringBuilder();
        final HostLog log = new HostLog(received::append, 2);
        log.accept("a😀b");
        assertThat(received).hasToString("a");
        assertThat(log.dropped()).isEqualTo(3L);
    }

    @Test
    @DisplayName("a rejected surrogate pair closes the log to every later chunk")
    void dropsEverythingFollowingSurrogatePairRejectedAtCap() {
        final StringBuilder received = new StringBuilder();
        final HostLog log = new HostLog(received::append, 3);
        log.accept("ab");
        log.accept("😀");
        log.accept("x");
        assertThat(received).hasToString("ab");
        assertThat(log.dropped()).isEqualTo(3L);
    }

    @Test
    @DisplayName("sink exceptions are swallowed after consuming admitted capacity")
    void isolatesSinkFailures() {
        final AtomicInteger calls = new AtomicInteger();
        final HostLog log = new HostLog(text -> {
            calls.incrementAndGet();
            throw new IllegalStateException("sink boom");
        }, 4);
        log.accept("abc");
        log.accept("de");
        assertThat(calls).hasValue(2);
        assertThat(log.dropped()).isOne();
    }

    @Test
    @DisplayName("close counts all later text as dropped and never forwards it")
    void dropsAfterClose() {
        final StringBuilder received = new StringBuilder();
        final HostLog log = new HostLog(received::append, 10);
        log.accept("ab");
        log.close();
        log.accept("cde");
        log.close();
        assertThat(received).hasToString("ab");
        assertThat(log.dropped()).isEqualTo(3L);
    }

    @Test
    @DisplayName("constructor rejects a negative cap")
    void rejectsNegativeCap() {
        assertThatIllegalArgumentException().isThrownBy(() -> new HostLog(text -> { }, -1));
    }
}
