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

package de.splatgames.aether.nodes.json;

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies structural equality, deterministic hash quality, and iterative deep-model walks.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ValueEqualityTest {

    @Test
    @DisplayName("object equality ignores order while array equality retains order")
    void appliesContainerEqualitySemantics() {
        final JsonObject first = JsonObject.builder().put("a", 1).put("b", 2).build();
        final JsonObject second = JsonObject.builder().put("b", 2).put("a", 1).build();
        assertAll(
                () -> assertThat(first).isEqualTo(second),
                () -> assertThat(first.hashCode()).isEqualTo(second.hashCode()),
                () -> assertThat(JsonArray.ofInts(new int[] {1, 2}))
                        .isNotEqualTo(JsonArray.ofInts(new int[] {2, 1})));
    }

    @Test
    @DisplayName("nested empty-shape chains retain distinct hashes at every depth")
    void hashesNestedChainsApart() {
        final Set<Integer> objectHashes = new HashSet<>();
        final Set<Integer> arrayHashes = new HashSet<>();
        final JsonValue[] object = {JsonObject.empty()};
        final JsonValue[] array = {JsonArray.empty()};
        objectHashes.add(object[0].hashCode());
        arrayHashes.add(array[0].hashCode());
        for (int depth = 1; depth <= 1_000; depth++) {
            object[0] = JsonObject.builder().put("a", object[0]).build();
            array[0] = JsonArray.of(List.of(array[0]));
            objectHashes.add(object[0].hashCode());
            arrayHashes.add(array[0].hashCode());
        }
        assertAll(
                () -> assertThat(objectHashes).hasSize(1_001),
                () -> assertThat(arrayHashes).hasSize(1_001));
    }

    @Test
    @DisplayName("cheap cross-kind shapes and decimal powers hash apart")
    void separatesCheapHashShapes() {
        final List<Integer> kinds = List.of(
                new JsonString("").hashCode(),
                JsonArray.empty().hashCode(),
                JsonObject.empty().hashCode(),
                JsonNumber.of(0).hashCode(),
                ValueEquality.hash(JsonNull.INSTANCE));
        final List<Integer> powers = List.of(
                JsonNumber.parse("1").hashCode(),
                JsonNumber.parse("10").hashCode(),
                JsonNumber.parse("100").hashCode(),
                JsonNumber.parse("1000").hashCode(),
                JsonNumber.parse("1e18").hashCode());
        assertAll(
                () -> assertThat(kinds).doesNotHaveDuplicates(),
                () -> assertThat(powers).doesNotHaveDuplicates());
    }

    @Test
    @DisplayName("concurrent first hashes of one shared container complete consistently")
    void hashesSharedContainerConcurrently() throws InterruptedException {
        final int workerCount = 8;
        final JsonArray array = JsonArray.ofInts(new int[100_000]);
        final CountDownLatch ready = new CountDownLatch(workerCount);
        final CountDownLatch start = new CountDownLatch(1);
        final CountDownLatch finished = new CountDownLatch(workerCount);
        final AtomicReference<Integer> expectedHash = new AtomicReference<>();
        final AtomicReference<Throwable> failure = new AtomicReference<>();
        for (int index = 0; index < workerCount; index++) {
            final int worker = index;
            final Thread thread = new Thread(() -> {
                ready.countDown();
                try {
                    start.await();
                    final int actualHash = array.hashCode();
                    final Integer previousHash = expectedHash.get();
                    if (previousHash == null) {
                        expectedHash.compareAndSet(null, actualHash);
                    } else if (previousHash.intValue() != actualHash) {
                        failure.compareAndSet(null, new AssertionError("concurrent hashes differ"));
                    }
                } catch (final InterruptedException exception) {
                    Thread.currentThread().interrupt();
                    failure.compareAndSet(null, exception);
                } catch (final Throwable throwable) {
                    failure.compareAndSet(null, throwable);
                } finally {
                    finished.countDown();
                }
            }, "json-concurrent-hash-" + worker);
            thread.start();
        }
        ready.await();
        start.countDown();
        finished.await();
        assertAll(
                () -> assertThat(failure.get()).isNull(),
                () -> assertThat(expectedHash.get()).isNotNull());
    }

    @Test
    @Tag("deep-nesting")
    @DisplayName("million-deep programmatic arrays compare, hash, print, and write on a 256-KiB stack")
    void walksMillionDeepArraysIteratively() throws InterruptedException {
        final AtomicReference<Throwable> failure = new AtomicReference<>();
        final Thread thread = new Thread(null, () -> {
            try {
                final JsonValue first = nestedArray(1_000_000);
                final JsonValue second = nestedArray(1_000_000);
                assertAll(
                        () -> assertThat(first).isEqualTo(second),
                        () -> assertThat(first.hashCode()).isEqualTo(second.hashCode()),
                        () -> assertThat(first.toString()).hasSizeLessThanOrEqualTo(259).endsWith("..."),
                        () -> assertThat(Json.write(first)).hasSize(2_000_002),
                        () -> assertThat(Json.writePretty(JsonArray.of(List.of(JsonArray.empty()))))
                                .isEqualTo("[\n  []\n]"));
            } catch (final Throwable throwable) {
                failure.set(throwable);
            }
        }, "json-deep", 262_144);
        thread.start();
        thread.join();
        assertThat(failure.get()).isNull();
    }

    @Test
    @Tag("deep-nesting")
    @DisplayName("two-thousand-deep arrays pretty-print iteratively on a 256-KiB stack")
    void prettyPrintsDeepArraysIteratively() throws InterruptedException {
        final AtomicReference<Throwable> failure = new AtomicReference<>();
        final Thread thread = new Thread(null, () -> {
            try {
                final String pretty = Json.writePretty(nestedArray(2_000));
                assertAll(
                        () -> assertThat(pretty).hasSize(8_008_002),
                        () -> assertThat(pretty.lines().count()).isEqualTo(4_001));
            } catch (final Throwable throwable) {
                failure.set(throwable);
            }
        }, "json-deep-pretty", 262_144);
        thread.start();
        thread.join();
        assertThat(failure.get()).isNull();
    }

    @Test
    @Tag("deep-nesting")
    @DisplayName("million-deep programmatic objects compare, hash, print, and write on a 256-KiB stack")
    void walksMillionDeepObjectsIteratively() throws InterruptedException {
        final AtomicReference<Throwable> failure = new AtomicReference<>();
        final Thread thread = new Thread(null, () -> {
            try {
                final JsonValue first = nestedObject(1_000_000);
                final JsonValue second = nestedObject(1_000_000);
                assertAll(
                        () -> assertThat(first).isEqualTo(second),
                        () -> assertThat(first.hashCode()).isEqualTo(second.hashCode()),
                        () -> assertThat(first.toString()).hasSizeLessThanOrEqualTo(259).endsWith("..."),
                        () -> assertThat(Json.write(first)).hasSize(6_000_002));
            } catch (final Throwable throwable) {
                failure.set(throwable);
            }
        }, "json-deep-object", 262_144);
        thread.start();
        thread.join();
        assertThat(failure.get()).isNull();
    }

    @Test
    @Tag("deep-nesting")
    @DisplayName("one hundred thousand input levels read and write on a 256-KiB stack")
    void readsMaximumConfiguredDepthIteratively() throws InterruptedException {
        final AtomicReference<Throwable> failure = new AtomicReference<>();
        final Thread thread = new Thread(null, () -> {
            try {
                final String text = "[".repeat(100_000) + "0" + "]".repeat(100_000);
                final JsonLimits limits = JsonLimits.defaults()
                        .withMaxDepth(100_000)
                        .withMaxLength(text.length());
                final JsonParseResult result = Json.read(text, limits);
                assertAll(
                        () -> assertThat(result.error()).isNull(),
                        () -> assertThat(Json.write(result.valueOrThrow())).isEqualTo(text));
            } catch (final Throwable throwable) {
                failure.set(throwable);
            }
        }, "json-deep-read", 262_144);
        thread.start();
        thread.join();
        assertThat(failure.get()).isNull();
    }

    /**
     * Constructs a one-child array chain without recursion.
     *
     * @param depth number of containing arrays
     * @return the nested immutable value
     */
    @NotNull
    private static JsonValue nestedArray(final int depth) {
        final JsonValue[] value = {JsonArray.empty()};
        for (int index = 0; index < depth; index++) {
            value[0] = JsonArray.of(List.of(value[0]));
        }
        return value[0];
    }

    /**
     * Constructs a one-member object chain without recursion.
     *
     * @param depth number of containing objects
     * @return the nested immutable value
     */
    @NotNull
    private static JsonValue nestedObject(final int depth) {
        final JsonValue[] value = {JsonObject.empty()};
        for (int index = 0; index < depth; index++) {
            value[0] = JsonObject.builder().put("a", value[0]).build();
        }
        return value[0];
    }
}
