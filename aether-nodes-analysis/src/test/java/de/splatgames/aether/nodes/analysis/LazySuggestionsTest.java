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

package de.splatgames.aether.nodes.analysis;

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.Iterator;
import java.util.List;
import java.util.RandomAccess;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies deferred, retrying and thread-safe suggestion materialisation.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class LazySuggestionsTest {

    /**
     * Symbol returned by successful suppliers.
     */
    @NotNull
    private static final TestSymbol SYMBOL =
            new TestSymbol(Name.of("candidate"), TestNamespace.VALUE, 0);

    @Test
    @DisplayName("the internal lazy list rejects a null supplier")
    @SuppressWarnings("NullArgumentForNonNullParameter")
    void rejectsNullSupplier() {
        assertThatNullPointerException()
                .isThrownBy(() -> new LazySuggestions<TestSymbol>(null))
                .withMessage("supplier");
    }

    @Test
    @DisplayName("construction and missing-name access do not invoke the supplier")
    void defersUntilSuggestionsAreObserved() {
        final AtomicInteger calls = new AtomicInteger();
        final Resolution.NotFound<TestSymbol> missing = Resolution.NotFound.lazy(Name.of("missing"), () -> {
            calls.incrementAndGet();
            return List.of(SYMBOL);
        });

        assertAll(
                () -> assertThat(calls).hasValue(0),
                () -> assertThat(missing.name()).isEqualTo(Name.of("missing")),
                () -> assertThat(calls).hasValue(0));
    }

    @Test
    @DisplayName("all list observations share one successful materialisation")
    void materializesOnceForEveryListOperation() {
        final AtomicInteger calls = new AtomicInteger();
        final List<TestSymbol> suggestions = Resolution.NotFound.lazy(Name.of("missing"), () -> {
            calls.incrementAndGet();
            return List.of(SYMBOL);
        }).suggestions();

        final int size = suggestions.size();
        final TestSymbol element = suggestions.get(0);
        final Iterator<TestSymbol> iterator = suggestions.iterator();
        final List<TestSymbol> subList = suggestions.subList(0, 1);
        final boolean equal = suggestions.equals(List.of(SYMBOL));
        final int hash = suggestions.hashCode();
        final String text = suggestions.toString();

        assertAll(
                () -> assertThat(size).isEqualTo(1),
                () -> assertThat(element).isSameAs(SYMBOL),
                () -> assertThat(iterator).toIterable().containsExactly(SYMBOL),
                () -> assertThat(subList).containsExactly(SYMBOL),
                () -> assertThat(equal).isTrue(),
                () -> assertThat(hash).isEqualTo(List.of(SYMBOL).hashCode()),
                () -> assertThat(text).isEqualTo("[TestSymbol[name=candidate, namespace=VALUE, syntaxContext=0]]"),
                () -> assertThat(calls).hasValue(1));
    }

    @Test
    @DisplayName("iterator and sub-list observations each trigger materialisation")
    void materializesThroughIteratorAndSubList() {
        final AtomicInteger iteratorCalls = new AtomicInteger();
        final List<TestSymbol> iteratorList = Resolution.NotFound.lazy(Name.of("missing"), () -> {
            iteratorCalls.incrementAndGet();
            return List.of(SYMBOL);
        }).suggestions();
        final AtomicInteger subListCalls = new AtomicInteger();
        final List<TestSymbol> subListSource = Resolution.NotFound.lazy(Name.of("missing"), () -> {
            subListCalls.incrementAndGet();
            return List.of(SYMBOL);
        }).suggestions();

        final boolean hasNext = iteratorList.iterator().hasNext();
        final List<TestSymbol> subList = subListSource.subList(0, 0);

        assertAll(
                () -> assertThat(hasNext).isTrue(),
                () -> assertThat(iteratorCalls).hasValue(1),
                () -> assertThat(subList).isEmpty(),
                () -> assertThat(subListCalls).hasValue(1));
    }

    @Test
    @DisplayName("lazy suggestions retain random access and reject mutation")
    void isAnUnmodifiableRandomAccessList() {
        final List<TestSymbol> suggestions =
                Resolution.NotFound.lazy(Name.of("missing"), () -> List.of(SYMBOL)).suggestions();

        assertAll(
                () -> assertThat(suggestions).isInstanceOf(RandomAccess.class),
                () -> assertThatThrownBy(() -> suggestions.add(SYMBOL))
                        .isInstanceOf(UnsupportedOperationException.class));
    }

    @Test
    @DisplayName("every mutation fails without materialising lazy suggestions")
    void rejectsEveryMutationWithoutMaterializing() {
        final AtomicInteger calls = new AtomicInteger();
        final List<TestSymbol> suggestions = Resolution.NotFound.lazy(Name.of("missing"), () -> {
            calls.incrementAndGet();
            return List.of(SYMBOL);
        }).suggestions();

        assertAll(
                () -> assertThatThrownBy(() -> suggestions.add(SYMBOL))
                        .isInstanceOf(UnsupportedOperationException.class),
                () -> assertThatThrownBy(() -> suggestions.add(0, SYMBOL))
                        .isInstanceOf(UnsupportedOperationException.class),
                () -> assertThatThrownBy(() -> suggestions.addAll(List.of(SYMBOL)))
                        .isInstanceOf(UnsupportedOperationException.class),
                () -> assertThatThrownBy(() -> suggestions.addAll(0, List.of(SYMBOL)))
                        .isInstanceOf(UnsupportedOperationException.class),
                () -> assertThatThrownBy(() -> suggestions.set(0, SYMBOL))
                        .isInstanceOf(UnsupportedOperationException.class),
                () -> assertThatThrownBy(() -> suggestions.remove(0))
                        .isInstanceOf(UnsupportedOperationException.class),
                () -> assertThatThrownBy(() -> suggestions.remove(SYMBOL))
                        .isInstanceOf(UnsupportedOperationException.class),
                () -> assertThatThrownBy(() -> suggestions.removeAll(List.of(SYMBOL)))
                        .isInstanceOf(UnsupportedOperationException.class),
                () -> assertThatThrownBy(() -> suggestions.retainAll(List.of(SYMBOL)))
                        .isInstanceOf(UnsupportedOperationException.class),
                () -> assertThatThrownBy(() -> suggestions.removeIf(symbol -> false))
                        .isInstanceOf(UnsupportedOperationException.class),
                () -> assertThatThrownBy(() -> suggestions.replaceAll(symbol -> symbol))
                        .isInstanceOf(UnsupportedOperationException.class),
                () -> assertThatThrownBy(() -> suggestions.sort(null))
                        .isInstanceOf(UnsupportedOperationException.class),
                () -> assertThatThrownBy(suggestions::clear)
                        .isInstanceOf(UnsupportedOperationException.class),
                () -> assertThat(calls).hasValue(0));
    }

    @Test
    @DisplayName("sub-list mutations are rejected after materialisation")
    void rejectsSubListMutation() {
        final List<TestSymbol> suggestions =
                Resolution.NotFound.lazy(Name.of("missing"), () -> List.of(SYMBOL)).suggestions();
        final int materializedSize = suggestions.size();

        assertAll(
                () -> assertThat(materializedSize).isEqualTo(1),
                () -> assertThatThrownBy(() -> suggestions.subList(0, 1).clear())
                        .isInstanceOf(UnsupportedOperationException.class));
    }

    @Test
    @DisplayName("a null supplier result fails with a stable contract error")
    void rejectsNullSupplierResult() {
        final List<TestSymbol> suggestions =
                Resolution.NotFound.<TestSymbol>lazy(Name.of("missing"), () -> null).suggestions();

        assertThatThrownBy(suggestions::size)
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("suggestion supplier returned null");
    }

    @Test
    @DisplayName("a supplied null element fails during the defensive copy")
    void rejectsNullSupplierElement() {
        final List<TestSymbol> supplied = new java.util.ArrayList<>();
        supplied.add(null);
        final List<TestSymbol> suggestions =
                Resolution.NotFound.lazy(Name.of("missing"), () -> supplied).suggestions();

        assertThatNullPointerException().isThrownBy(suggestions::size);
    }

    @Test
    @DisplayName("a failed supplier is retried by the next access")
    void retriesAfterSupplierFailure() {
        final AtomicInteger calls = new AtomicInteger();
        final RuntimeException failure = new RuntimeException("boom");
        final List<TestSymbol> suggestions = Resolution.NotFound.lazy(Name.of("missing"), () -> {
            if (calls.incrementAndGet() == 1) {
                throw failure;
            }
            return List.of(SYMBOL);
        }).suggestions();

        assertThatThrownBy(suggestions::size).isSameAs(failure);
        assertAll(
                () -> assertThat(suggestions).containsExactly(SYMBOL),
                () -> assertThat(calls).hasValue(2));
    }

    @Test
    @DisplayName("reentrant supplier access fails instead of recursing")
    void rejectsReentrantSupplierAccess() {
        final AtomicReference<Resolution.NotFound<TestSymbol>> reference = new AtomicReference<>();
        final Resolution.NotFound<TestSymbol> missing = Resolution.NotFound.lazy(Name.of("missing"), () -> {
            final int size = reference.get().suggestions().size();
            return size == 0 ? List.of() : List.of(SYMBOL);
        });
        reference.set(missing);

        assertThatThrownBy(() -> missing.suggestions().size())
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("suggestions were accessed while being computed");
    }

    @Test
    @Timeout(value = 60, unit = TimeUnit.SECONDS)
    @DisplayName("concurrent first access invokes the supplier exactly once")
    void materializesOnceAcrossThreads() throws Exception {
        final AtomicInteger calls = new AtomicInteger();
        final CountDownLatch start = new CountDownLatch(1);
        final CountDownLatch accessing = new CountDownLatch(8);
        final CountDownLatch supplierEntered = new CountDownLatch(1);
        final CountDownLatch releaseSupplier = new CountDownLatch(1);
        final Resolution.NotFound<TestSymbol> missing = Resolution.NotFound.lazy(Name.of("missing"), () -> {
            calls.incrementAndGet();
            supplierEntered.countDown();
            awaitSupplierRelease(releaseSupplier);
            return List.of(SYMBOL);
        });
        final ExecutorService executor = Executors.newFixedThreadPool(8);
        try {
            final List<Future<List<TestSymbol>>> futures = new java.util.ArrayList<>();
            for (int index = 0; index < 8; index++) {
                futures.add(executor.submit(() -> {
                    assertThat(start.await(60, TimeUnit.SECONDS)).isTrue();
                    accessing.countDown();
                    final List<TestSymbol> suggestions = missing.suggestions();
                    assertThat(suggestions.get(0)).isSameAs(SYMBOL);
                    return suggestions;
                }));
            }
            start.countDown();
            assertThat(supplierEntered.await(60, TimeUnit.SECONDS)).isTrue();
            assertThat(accessing.await(60, TimeUnit.SECONDS)).isTrue();
            releaseSupplier.countDown();
            executor.shutdown();
            assertThat(executor.awaitTermination(60, TimeUnit.SECONDS)).isTrue();
            final List<TestSymbol> suggestions = missing.suggestions();
            for (final Future<List<TestSymbol>> future : futures) {
                assertThat(future.get(60, TimeUnit.SECONDS)).isSameAs(suggestions);
            }
            assertThat(calls).hasValue(1);
        } finally {
            releaseSupplier.countDown();
            executor.shutdownNow();
        }
    }

    /**
     * Waits for the supplier release while converting interruption into a test failure.
     *
     * @param releaseSupplier signals that the supplier may complete
     * @throws AssertionError if the wait is interrupted or exceeds its bound
     */
    private static void awaitSupplierRelease(@NotNull final CountDownLatch releaseSupplier) {
        try {
            assertThat(releaseSupplier.await(60, TimeUnit.SECONDS)).isTrue();
        } catch (final InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new AssertionError("interrupted while waiting to release the supplier", exception);
        }
    }
}
