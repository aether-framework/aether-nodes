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

package de.splatgames.aether.nodes.kit.jvmsig.oracle;

import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies bounded, concurrent oracle memoization.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class CachingOracleTest {

    @Test
    @DisplayName("each distinct name below the limit calls the delegate once")
    void cachesEachDistinctNameBelowLimit() {
        final AtomicInteger calls = new AtomicInteger();
        final ClassOracle delegate = internalName -> {
            calls.incrementAndGet();
            return ClassInfo.absent(internalName);
        };
        final ClassOracle oracle = ClassOracle.caching(delegate, 3);

        final ClassInfo first = oracle.lookup("sample/One");
        final ClassInfo repeated = oracle.lookup("sample/One");
        final ClassInfo second = oracle.lookup("sample/Two");
        final ClassInfo repeatedSecond = oracle.lookup("sample/Two");

        assertAll(
                () -> assertThat(calls).hasValue(2),
                () -> assertThat(repeated).isSameAs(first),
                () -> assertThat(repeatedSecond).isSameAs(second));
    }

    @Test
    @DisplayName("names beyond the cache limit are delegated on every lookup without eviction")
    void stopsCachingAtLimit() {
        final AtomicInteger calls = new AtomicInteger();
        final ClassOracle delegate = internalName -> {
            calls.incrementAndGet();
            return ClassInfo.absent(internalName);
        };
        final ClassOracle oracle = ClassOracle.caching(delegate, 2);

        oracle.lookup("sample/One");
        oracle.lookup("sample/One");
        oracle.lookup("sample/Two");
        oracle.lookup("sample/Two");
        oracle.lookup("sample/Three");
        oracle.lookup("sample/Three");

        assertThat(calls).hasValue(4);
    }

    @Test
    @DisplayName("cache bounds are accepted at both limits and rejected one step outside")
    void validatesCacheBounds() {
        assertAll(
                () -> assertThat(ClassOracle.caching(ClassOracle.none(), 1)).isNotNull(),
                () -> assertThat(ClassOracle.caching(ClassOracle.none(), 1_000_000)).isNotNull(),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> ClassOracle.caching(ClassOracle.none(), 0))
                        .withMessage("cache size must be between 1 and 1000000: 0"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> ClassOracle.caching(ClassOracle.none(), 1_000_001))
                        .withMessage("cache size must be between 1 and 1000000: 1000001"));
    }

    @Test
    @DisplayName("broken delegate answers are rejected with exact failure text")
    void rejectsBrokenDelegateAnswers() {
        final ClassOracle noAnswer = ClassOracle.caching(new FixedAnswerOracle("broken-null", null), 2);
        final ClassOracle wrongName = ClassOracle.caching(
                new FixedAnswerOracle("broken-name", ClassInfo.absent("sample/Other")), 2);

        assertAll(
                () -> assertThatIllegalStateException()
                        .isThrownBy(() -> noAnswer.lookup("sample/Wanted"))
                        .withMessage("oracle broken-null returned no answer for sample/Wanted"),
                () -> assertThatIllegalStateException()
                        .isThrownBy(() -> wrongName.lookup("sample/Wanted"))
                        .withMessage("oracle broken-name answered for sample/Other when asked for sample/Wanted"));
    }

    @Test
    @DisplayName("broken delegate failure text bounds the delegate rendering")
    void boundsBrokenDelegateRenderingInFailureText() {
        final String label = "x".repeat(300);
        final ClassOracle oracle = ClassOracle.caching(new FixedAnswerOracle(label, null), 2);

        assertThatIllegalStateException()
                .isThrownBy(() -> oracle.lookup("sample/Wanted"))
                .withMessage("oracle " + "x".repeat(256) + "... returned no answer for sample/Wanted");
    }

    @Test
    @DisplayName("a delegate may re-enter the same cache for another name")
    void permitsReentrantDelegateLookup() {
        final ClassOracle[] holder = new ClassOracle[1];
        final AtomicInteger calls = new AtomicInteger();
        final ClassOracle delegate = internalName -> {
            calls.incrementAndGet();
            if (internalName.equals("sample/Outer")) {
                assertThat(holder[0].lookup("sample/Inner").status()).isEqualTo(LookupStatus.ABSENT);
            }
            return ClassInfo.absent(internalName);
        };
        holder[0] = ClassOracle.caching(delegate, 4);

        assertAll(
                () -> assertThat(holder[0].lookup("sample/Outer").status()).isEqualTo(LookupStatus.ABSENT),
                () -> assertThat(calls).hasValue(2));
    }

    @Test
    @DisplayName("delegate exceptions propagate and are never cached")
    void doesNotCacheDelegateExceptions() {
        final AtomicInteger calls = new AtomicInteger();
        final IllegalStateException failure = new IllegalStateException("delegate failed");
        final ClassOracle oracle = ClassOracle.caching(internalName -> {
            calls.incrementAndGet();
            throw failure;
        }, 2);

        assertAll(
                () -> assertThatThrownBy(() -> oracle.lookup("sample/Failure")).isSameAs(failure),
                () -> assertThatThrownBy(() -> oracle.lookup("sample/Failure")).isSameAs(failure),
                () -> assertThat(calls).hasValue(2));
    }

    @Test
    @DisplayName("eight racing readers agree with single-threaded platform answers")
    void concurrentLookupsAgree() throws Exception {
        final List<String> names = List.of(
                "java/lang/String",
                "java/util/Map$Entry",
                "java/lang/Comparable",
                "java/lang/DefinitelyMissing");
        final List<ClassInfo> expected = names.stream().map(ClassOracle.platform()::lookup).toList();
        final ClassOracle oracle = ClassOracle.caching(ClassOracle.platform(), 64);
        final CountDownLatch start = new CountDownLatch(1);
        final List<Future<List<ClassInfo>>> futures = new ArrayList<>();

        try (final ExecutorService executor = Executors.newFixedThreadPool(8)) {
            for (int index = 0; index < 8; index++) {
                futures.add(executor.submit(() -> {
                    start.await();
                    final List<ClassInfo> answers = new ArrayList<>();
                    for (final String name : names) {
                        answers.add(oracle.lookup(name));
                    }
                    return List.copyOf(answers);
                }));
            }
            start.countDown();
            for (final Future<List<ClassInfo>> future : futures) {
                assertThat(future.get()).containsExactlyElementsOf(expected);
            }
        }
    }

    @Test
    @DisplayName("factory null handling and rendering expose the configured delegate and bound")
    void validatesFactoryAndRendersConfiguration() {
        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> ClassOracle.caching(null, 2))
                        .withMessage("oracle"),
                () -> assertThat(ClassOracle.caching(ClassOracle.none(), 4_096))
                        .hasToString("ClassOracle.caching(ClassOracle.none(), maxEntries=4096)"));
    }

    /**
     * Supplies one intentionally invalid answer with stable text.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class FixedAnswerOracle implements ClassOracle {

        /**
         * The stable display label.
         */
        @NotNull
        private final String label;

        /**
         * The answer returned for every request.
         */
        @Nullable
        private final ClassInfo answer;

        /**
         * Creates a fixed test oracle.
         *
         * @param label the stable display label
         * @param answer the intentionally nullable answer
         */
        private FixedAnswerOracle(@NotNull final String label, @Nullable final ClassInfo answer) {
            this.label = label;
            this.answer = answer;
        }

        /**
         * Returns the configured answer.
         *
         * @param internalName the ignored requested name
         * @return the configured answer
         */
        @Override
        @Nullable
        public ClassInfo lookup(@NotNull final String internalName) {
            return this.answer;
        }

        /**
         * Returns stable text for exact failure assertions.
         *
         * @return the configured label
         */
        @Override
        @Contract(pure = true)
        @NotNull
        public String toString() {
            return this.label;
        }
    }
}
