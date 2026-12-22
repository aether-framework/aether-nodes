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

package de.splatgames.aether.nodes.driver.build.internal;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.control.CancelledException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies iterative strongly connected component discovery on cyclic, invalid, and deep graphs.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(60)
class StronglyConnectedTest {

    @Test
    @DisplayName("finds cyclic and acyclic components in Tarjan completion order")
    void findsComponents() {
        final List<int[]> components = StronglyConnected.find(List.of(
                new int[]{1},
                new int[]{2},
                new int[]{0},
                new int[]{4},
                new int[]{}), Cancellation.NONE);

        assertAll(
                () -> assertThat(components).hasSize(3),
                () -> assertThat(components.get(0)).containsExactlyInAnyOrder(0, 1, 2),
                () -> assertThat(components.get(1)).containsExactly(4),
                () -> assertThat(components.get(2)).containsExactly(3));
    }

    @Test
    @DisplayName("walks a deep graph on a 256 KiB stack without recursion")
    void walksDeepGraphIteratively() throws InterruptedException {
        final int count = 100_000;
        final List<int[]> edges = new ArrayList<>(count);
        for (int index = 0; index < count; index++) {
            edges.add(index + 1 < count ? new int[]{index + 1} : new int[]{});
        }
        final AtomicReference<Throwable> failure = new AtomicReference<>();
        final Thread thread = new Thread(null, () -> {
            try {
                assertThat(StronglyConnected.find(edges, Cancellation.NONE)).hasSize(count);
            } catch (final Throwable thrown) {
                failure.set(thrown);
            }
        }, "strongly-connected-small-stack", 256L * 1_024L, false);
        thread.setDaemon(true);
        thread.start();
        thread.join(60_000L);

        assertAll(
                () -> assertThat(thread.isAlive()).isFalse(),
                () -> assertThat(failure.get()).isNull());
    }

    @Test
    @DisplayName("finds one component in a one-hundred-thousand-node cycle")
    void findsLargeCycle() {
        final int count = 100_000;
        final List<int[]> edges = new ArrayList<>(count);
        for (int index = 0; index < count; index++) {
            edges.add(new int[]{index + 1 < count ? index + 1 : 0});
        }

        assertThat(StronglyConnected.find(edges, Cancellation.NONE)).singleElement()
                .satisfies(component -> assertThat(component).hasSize(count));
    }

    @Test
    @DisplayName("polls cancellation after the first 1024 visited nodes")
    void pollsCancellationAtBound() {
        final int count = 2_048;
        final List<int[]> edges = new ArrayList<>(count);
        for (int index = 0; index < count; index++) {
            edges.add(index + 1 < count ? new int[]{index + 1} : new int[]{});
        }
        final AtomicInteger polls = new AtomicInteger();
        final Cancellation cancellation = () -> polls.incrementAndGet() >= 2;

        assertAll(
                () -> assertThatThrownBy(() -> StronglyConnected.find(edges, cancellation))
                        .isSameAs(CancelledException.shared()),
                () -> assertThat(polls).hasValue(2));
    }

    @Test
    @DisplayName("rejects edge targets outside the dense node range")
    void rejectsInvalidEdges() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> StronglyConnected.find(List.of(new int[]{1}), Cancellation.NONE))
                .withMessage("edge target outside graph: 1");
    }
}
