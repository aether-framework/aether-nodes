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

package de.splatgames.aether.nodes.json.rpc.endpoint.internal;

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.concurrent.ThreadFactory;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies endpoint thread naming, global sequencing, and daemon configuration.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class EndpointThreadsTest {

    @Test
    @DisplayName("platform and virtual names use increasing JVM-wide sequence numbers")
    void namesThreadsWithIncreasingNumbers() {
        final Thread reader = EndpointThreads.platform("x", "reader", true, () -> { });
        final Thread work = EndpointThreads.virtual("x", "work").unstarted(() -> { });
        final long readerNumber = sequence(reader.getName());
        final long workNumber = sequence(work.getName());

        assertAll(
                () -> assertThat(reader.getName()).startsWith("aether-rpc-x-reader-"),
                () -> assertThat(work.getName()).startsWith("aether-rpc-x-work-"),
                () -> assertThat(workNumber).isGreaterThan(readerNumber),
                () -> assertThat(reader.isDaemon()).isTrue(),
                () -> assertThat(work.isDaemon()).isTrue());
    }

    @Test
    @DisplayName("platform factories apply the configured daemon flag and unique names")
    void createsConfiguredFactoryThreads() {
        final ThreadFactory factory = EndpointThreads.factory("server", "timer", false);
        final Thread first = factory.newThread(() -> { });
        final Thread second = factory.newThread(() -> { });

        assertAll(
                () -> assertThat(first.getName()).startsWith("aether-rpc-server-timer-"),
                () -> assertThat(second.getName()).startsWith("aether-rpc-server-timer-"),
                () -> assertThat(sequence(second.getName())).isGreaterThan(sequence(first.getName())),
                () -> assertThat(first.isDaemon()).isFalse(),
                () -> assertThat(second.isDaemon()).isFalse());
    }

    /**
     * Parses the numeric suffix of one endpoint thread name.
     *
     * @param name the complete generated name
     * @return its positive sequence number
     */
    private static long sequence(@NotNull final String name) {
        return Long.parseLong(name.substring(name.lastIndexOf('-') + 1));
    }
}
