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

package de.splatgames.aether.nodes.lex;

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.TreeSet;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies concurrent mode interning under overlapping insertion races.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ModeTableConcurrencyTest {

    @Test
    @DisplayName("eight racing threads assign one dense id to each structurally distinct stack")
    void internsOverlappingStacksConcurrently() throws Exception {
        final ModeStack base = ModeStack.of(new Mode(0));
        final List<ModeStack> stacks = new ArrayList<>();
        for (int index = 1; index <= 64; index++) {
            stacks.add(base.push(new Mode(index)));
        }
        final ModeTable table = ModeTable.create(base, 128);
        final CountDownLatch start = new CountDownLatch(1);
        final List<Future<?>> futures = new ArrayList<>();
        try (ExecutorService executor = Executors.newFixedThreadPool(8)) {
            for (int thread = 0; thread < 8; thread++) {
                final int rotation = thread * 7;
                futures.add(executor.submit(() -> {
                    start.await();
                    for (int index = 0; index < stacks.size(); index++) {
                        table.intern(stacks.get((index + rotation) % stacks.size()));
                    }
                    return null;
                }));
            }
            start.countDown();
            for (final Future<?> future : futures) {
                future.get();
            }
        }

        final TreeSet<Integer> ids = new TreeSet<>();
        for (final ModeStack stack : stacks) {
            final int id = table.intern(stack);
            ids.add(id);
            assertThat(table.stack(id)).isEqualTo(stack);
        }
        assertAll(
                () -> assertThat(table.size()).isEqualTo(65),
                () -> assertThat(ids).containsExactlyElementsOf(expectedIds()));
    }

    /**
     * Produces the literal expected non-base dense id set.
     *
     * @return ids one through sixty-four
     */
    @NotNull
    private static List<Integer> expectedIds() {
        final List<Integer> result = new ArrayList<>();
        for (int id = 1; id <= 64; id++) {
            result.add(id);
        }
        return List.copyOf(result);
    }

    /**
     * Supplies a structural mode value.
     *
     * @param value the distinct payload
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Mode(int value) implements LexMode {
    }
}
