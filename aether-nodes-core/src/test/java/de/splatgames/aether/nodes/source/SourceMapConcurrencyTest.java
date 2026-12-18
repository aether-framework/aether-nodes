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

package de.splatgames.aether.nodes.source;

import de.splatgames.aether.nodes.source.text.SourceText;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies serialized source-map writers and volatile lock-free publication to readers.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class SourceMapConcurrencyTest {

    @Test
    @DisplayName("eight concurrent writers allocate each distinct id exactly once")
    void allocatesDistinctRootsConcurrently() throws Exception {
        final int threads = 8;
        final int perThread = 5_000;
        final SourceMap map = SourceMap.create();
        final SourceUnit[] returned = new SourceUnit[threads * perThread];
        final CountDownLatch start = new CountDownLatch(1);

        try (ExecutorService executor = Executors.newFixedThreadPool(threads)) {
            final List<Future<?>> futures = new ArrayList<>();
            for (int thread = 0; thread < threads; thread++) {
                final int writer = thread;
                futures.add(executor.submit(() -> {
                    start.await();
                    for (int item = 0; item < perThread; item++) {
                        final int slot = writer * perThread + item;
                        returned[slot] = map.addRoot(
                                SourceText.of("r" + slot, "x"), ResourceId.virtual("r" + slot));
                    }
                    return null;
                }));
            }
            start.countDown();
            for (final Future<?> future : futures) {
                future.get();
            }
        }

        final boolean[] seen = new boolean[threads * perThread];
        for (final SourceUnit unit : returned) {
            seen[unit.index()] = true;
            assertThat(map.unit(unit.id())).isSameAs(unit);
        }
        assertAll(
                () -> assertThat(map.size()).isEqualTo(threads * perThread),
                () -> assertThat(seen).doesNotContain(false));
    }

    @Test
    @DisplayName("sixteen concurrent equal additions return one interned instance")
    void internsEqualRootsConcurrently() throws Exception {
        final int threads = 16;
        final SourceMap map = SourceMap.create();
        final SourceUnit[] returned = new SourceUnit[threads];
        final CountDownLatch start = new CountDownLatch(1);

        try (ExecutorService executor = Executors.newFixedThreadPool(threads)) {
            final List<Future<?>> futures = new ArrayList<>();
            for (int thread = 0; thread < threads; thread++) {
                final int slot = thread;
                futures.add(executor.submit(() -> {
                    start.await();
                    returned[slot] = map.addRoot(
                            SourceText.of("same", "text"), ResourceId.virtual("same"));
                    return null;
                }));
            }
            start.countDown();
            for (final Future<?> future : futures) {
                future.get();
            }
        }

        for (final SourceUnit unit : returned) {
            assertThat(unit).isSameAs(returned[0]);
        }
        assertThat(map.size()).isOne();
    }

    @Test
    @DisplayName("readers never miss an id below the allocated count during publication")
    void publishesSlotsBeforeAllocatedCount() throws Exception {
        final int additions = 100_000;
        final SourceMap map = SourceMap.create();
        final AtomicBoolean writing = new AtomicBoolean(true);
        final CountDownLatch start = new CountDownLatch(1);

        try (ExecutorService executor = Executors.newFixedThreadPool(5)) {
            final List<Future<?>> readers = new ArrayList<>();
            for (int reader = 0; reader < 4; reader++) {
                readers.add(executor.submit(() -> {
                    start.await();
                    int next = 0;
                    while (writing.get() || next < map.size()) {
                        final int allocated = map.size();
                        while (next < allocated) {
                            if (map.findUnit(SourceId.of(next)) == null) {
                                throw new AssertionError("published count exposed an empty slot");
                            }
                            next++;
                        }
                    }
                    return null;
                }));
            }
            final Future<?> writer = executor.submit(() -> {
                start.await();
                try {
                    for (int index = 0; index < additions; index++) {
                        map.addRoot(SourceText.of("r" + index, "x"), ResourceId.virtual("r" + index));
                    }
                } finally {
                    writing.set(false);
                }
                return null;
            });
            start.countDown();
            writer.get();
            for (final Future<?> reader : readers) {
                reader.get();
            }
        }

        assertThat(map.size()).isEqualTo(additions);
    }

    @Test
    @DisplayName("lock-free readers retain kept units while a sweep releases a superseded chunk")
    void readsKeptUnitsDuringChunkReleasingSweep() throws Exception {
        final int roots = 1_024;
        final SourceMap map = SourceMap.create();
        final SourceUnit[] kept = new SourceUnit[roots];
        for (int index = 0; index < roots; index++) {
            final ResourceId resource = ResourceId.virtual("r" + index);
            map.addRoot(SourceText.of("r" + index, "old"), resource);
        }
        for (int index = 0; index < roots; index++) {
            final ResourceId resource = ResourceId.virtual("r" + index);
            kept[index] = map.addRoot(SourceText.of("r" + index, "current"), resource);
        }

        final AtomicBoolean firstPredicate = new AtomicBoolean(true);
        final AtomicBoolean reading = new AtomicBoolean(true);
        final CountDownLatch predicateEntered = new CountDownLatch(1);
        final CountDownLatch continueSweep = new CountDownLatch(1);
        final CountDownLatch readersReady = new CountDownLatch(4);

        try (ExecutorService executor = Executors.newFixedThreadPool(5)) {
            final Future<Integer> sweep = executor.submit(() -> map.sweep((final SourceUnit root) -> {
                if (firstPredicate.compareAndSet(true, false)) {
                    predicateEntered.countDown();
                    try {
                        continueSweep.await();
                    } catch (final InterruptedException exception) {
                        Thread.currentThread().interrupt();
                        throw new AssertionError("interrupted while coordinating the sweep", exception);
                    }
                }
                return true;
            }));
            predicateEntered.await();

            final List<Future<?>> readers = new ArrayList<>();
            for (int reader = 0; reader < 4; reader++) {
                final int initial = reader * (roots / 4);
                readers.add(executor.submit(() -> {
                    int next = initial;
                    try {
                        while (reading.get()) {
                            final SourceUnit expected = kept[next];
                            if (map.findUnit(expected.id()) != expected) {
                                throw new AssertionError("sweep hid a kept source unit");
                            }
                            if (!map.units().contains(expected)) {
                                throw new AssertionError("units snapshot omitted a kept source unit");
                            }
                            readersReady.countDown();
                            next = (next + 1) % roots;
                        }
                    } finally {
                        readersReady.countDown();
                    }
                    return null;
                }));
            }
            readersReady.await();
            continueSweep.countDown();
            final int removed;
            try {
                removed = sweep.get();
            } finally {
                reading.set(false);
            }
            for (final Future<?> reader : readers) {
                reader.get();
            }

            assertAll(
                    () -> assertThat(removed).isEqualTo(roots),
                    () -> assertThat(map.retainedChunkCount()).isOne(),
                    () -> assertThat(map.units()).containsExactly(kept));
        }
    }

    @Test
    @DisplayName("sweeps between concurrent current-root additions remove no returned unit")
    void serializesSweepsWithCurrentRootWriters() throws Exception {
        final int writers = 4;
        final int perWriter = 2_000;
        final SourceMap map = SourceMap.create();
        final SourceUnit[] returned = new SourceUnit[writers * perWriter];
        final CountDownLatch start = new CountDownLatch(1);

        try (ExecutorService executor = Executors.newFixedThreadPool(writers + 1)) {
            final List<Future<?>> futures = new ArrayList<>();
            for (int writer = 0; writer < writers; writer++) {
                final int writerIndex = writer;
                futures.add(executor.submit(() -> {
                    start.await();
                    for (int item = 0; item < perWriter; item++) {
                        final int slot = writerIndex * perWriter + item;
                        returned[slot] = map.addRoot(
                                SourceText.of("r" + slot, "x"), ResourceId.virtual("r" + slot));
                    }
                    return null;
                }));
            }
            futures.add(executor.submit(() -> {
                start.await();
                for (int sweep = 0; sweep < 1_000; sweep++) {
                    if (map.sweep((final SourceUnit root) -> true) != 0) {
                        throw new AssertionError("sweep removed a current root");
                    }
                }
                return null;
            }));
            start.countDown();
            for (final Future<?> future : futures) {
                future.get();
            }
        }

        for (final SourceUnit unit : returned) {
            assertThat(map.findUnit(unit.id())).isSameAs(unit);
        }
        assertThat(map.units()).hasSize(writers * perWriter);
    }
    @Test
    @DisplayName("concurrent virtual-text callers observe one published SourceText identity")
    void publishesOneMaterializedTextIdentity() throws Exception {
        final int threads = 16;
        final SourceMap map = SourceMap.create();
        final SourceUnit root = map.addRoot(SourceText.of("root", "materialize"));
        final SourceUnit virtual = map.beginExpansion(root.span(), "COPY", ExpansionKind.OTHER)
                .layout(ExpansionLayout.VIRTUAL)
                .appendCopied(root.span(), SegmentRole.ARGUMENT)
                .finish();
        final SourceText[] returned = new SourceText[threads];
        final CountDownLatch start = new CountDownLatch(1);

        try (ExecutorService executor = Executors.newFixedThreadPool(threads)) {
            final List<Future<?>> futures = new ArrayList<>();
            for (int thread = 0; thread < threads; thread++) {
                final int slot = thread;
                futures.add(executor.submit(() -> {
                    start.await();
                    returned[slot] = virtual.text();
                    return null;
                }));
            }
            start.countDown();
            for (final Future<?> future : futures) {
                future.get();
            }
        }

        for (final SourceText text : returned) {
            assertThat(text).isSameAs(returned[0]);
        }
        assertThat(returned[0].asString()).isEqualTo("materialize");
    }

    @Test
    @DisplayName("concurrent map-down callers publish equal deterministic lists")
    void publishesEqualMapDownResults() throws Exception {
        final int threads = 12;
        final SourceMap map = SourceMap.create();
        final SourceUnit root = map.addRoot(SourceText.of("root", "x"));
        for (int index = 0; index < 100; index++) {
            map.beginExpansion(root.span(), "E" + index, ExpansionKind.OTHER)
                    .appendCopied(root.span(), SegmentRole.ARGUMENT)
                    .finish();
        }
        @SuppressWarnings("unchecked")
        final List<Span>[] returned = (List<Span>[]) new List<?>[threads];
        final CountDownLatch start = new CountDownLatch(1);

        try (ExecutorService executor = Executors.newFixedThreadPool(threads)) {
            final List<Future<?>> futures = new ArrayList<>();
            for (int thread = 0; thread < threads; thread++) {
                final int slot = thread;
                futures.add(executor.submit(() -> {
                    start.await();
                    returned[slot] = map.mapDown(root.span());
                    return null;
                }));
            }
            start.countDown();
            for (final Future<?> future : futures) {
                future.get();
            }
        }

        for (final List<Span> spans : returned) {
            assertThat(spans).isEqualTo(returned[0]);
        }
        assertThat(returned[0]).hasSize(100);
    }

    @Test
    @DisplayName("materialization and an unrelated root addition make progress without lock inversion")
    void materializesWhileAddingRootWithoutDeadlock() throws Exception {
        final SourceMap map = SourceMap.create();
        final SourceUnit root = map.addRoot(SourceText.of("root", "x".repeat(10_000)));
        final SourceUnit virtual = map.beginExpansion(root.span(), "COPY", ExpansionKind.OTHER)
                .layout(ExpansionLayout.VIRTUAL)
                .appendCopied(root.span(), SegmentRole.ARGUMENT)
                .finish();
        final CountDownLatch start = new CountDownLatch(1);

        try (ExecutorService executor = Executors.newFixedThreadPool(2)) {
            final Future<SourceText> materialized = executor.submit(() -> {
                start.await();
                return virtual.text();
            });
            final Future<SourceUnit> added = executor.submit(() -> {
                start.await();
                return map.addRoot(SourceText.of("other", "y"));
            });
            start.countDown();

            assertAll(
                    () -> assertThat(materialized.get(60, TimeUnit.SECONDS).length()).isEqualTo(10_000),
                    () -> assertThat(added.get(60, TimeUnit.SECONDS).text().asString()).isEqualTo("y"));
        }
    }

}
