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

package de.splatgames.aether.nodes.kind;

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.List;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CountDownLatch;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies registry publication and lazy vocabulary derivation under concurrent access.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class KindRegistryConcurrencyTest {

    /**
     * Defines the number of concurrent writer threads used by the registration test.
     */
    private static final int WRITER_COUNT = 8;

    /**
     * Defines the number of direct registrations performed by each writer.
     */
    private static final int KINDS_PER_WRITER = 2_000;

    @Test
    @Timeout(60)
    @DisplayName("concurrent writers publish 16000 dense unique ids to lock-free readers")
    void publishesConcurrentDirectRegistrationsSafely() throws InterruptedException {
        final KindRegistry registry = KindRegistry.create();
        final CountDownLatch start = new CountDownLatch(1);
        final CountDownLatch writersDone = new CountDownLatch(WRITER_COUNT);
        final ConcurrentLinkedQueue<Throwable> failures = new ConcurrentLinkedQueue<>();
        final Thread[] writers = new Thread[WRITER_COUNT];
        for (int writerIndex = 0; writerIndex < writers.length; writerIndex++) {
            final int writer = writerIndex;
            writers[writerIndex] = Thread.ofPlatform().name("kind-writer-" + writer).start(() -> {
                try {
                    start.await();
                    for (int index = 0; index < KINDS_PER_WRITER; index++) {
                        registry.register("concurrent", "K" + writer + "_" + index, KindSpec.token());
                    }
                } catch (final Throwable exception) {
                    failures.add(exception);
                } finally {
                    writersDone.countDown();
                }
            });
        }
        final Thread reader = Thread.ofPlatform().name("kind-reader").start(() -> {
            try {
                start.await();
                while (writersDone.getCount() != 0) {
                    final int currentSize = registry.size();
                    if (currentSize != 0) {
                        final SyntaxKind last = registry.kind(currentSize - 1);
                        if (last == null || last.id() != currentSize - 1) {
                            throw new AssertionError("published size did not identify an initialized final slot");
                        }
                    }
                    Thread.onSpinWait();
                }
            } catch (final Throwable exception) {
                failures.add(exception);
            }
        });

        start.countDown();
        for (final Thread writer : writers) {
            writer.join();
        }
        reader.join();

        final List<SyntaxKind> kinds = registry.kinds();
        assertAll(
                () -> assertThat(failures).isEmpty(),
                () -> assertThat(registry.size()).isEqualTo(16_000),
                () -> assertThat(kinds).hasSize(16_000));
        for (int id = 0; id < kinds.size(); id++) {
            assertThat(kinds.get(id).id()).isEqualTo(id);
        }
        for (int writer = 0; writer < WRITER_COUNT; writer++) {
            for (int index = 0; index < KINDS_PER_WRITER; index++) {
                assertThat(registry.find("concurrent", "K" + writer + "_" + index)).isNotNull();
            }
        }
    }

    @Test
    @Timeout(60)
    @DisplayName("concurrent registration of one enum publishes one binding")
    void publishesOneBindingForConcurrentEnumRegistration() throws InterruptedException {
        final KindRegistry registry = KindRegistry.create();
        final CountDownLatch start = new CountDownLatch(1);
        @SuppressWarnings({"unchecked", "rawtypes"})
        final EnumKinds<ConcurrentKind>[] results = new EnumKinds[8];
        final Throwable[] failures = new Throwable[8];
        final Thread[] threads = new Thread[8];
        for (int index = 0; index < threads.length; index++) {
            final int slot = index;
            threads[index] = Thread.ofPlatform().name("enum-register-" + index).start(() -> {
                try {
                    start.await();
                    results[slot] = registry.register("concurrent", ConcurrentKind.class);
                } catch (final Throwable exception) {
                    failures[slot] = exception;
                }
            });
        }

        start.countDown();
        for (final Thread thread : threads) {
            thread.join();
        }

        assertAll(
                () -> assertThat(failures).containsOnlyNulls(),
                () -> assertThat(results).doesNotContainNull(),
                () -> assertThat(registry.size()).isEqualTo(3));
        for (final EnumKinds<ConcurrentKind> result : results) {
            assertThat(result).isSameAs(results[0]);
        }
    }

    @Test
    @Timeout(60)
    @DisplayName("an enum registration appears to concurrent readers as one whole group")
    void publishesWholeEnumRegistrationsToConcurrentReaders() throws InterruptedException {
        final KindRegistry registry = KindRegistry.create();
        final int enumSize = ConcurrentKind.values().length;
        final CountDownLatch initialRead = new CountDownLatch(1);
        final CountDownLatch registrationDone = new CountDownLatch(1);
        final ConcurrentLinkedQueue<Throwable> failures = new ConcurrentLinkedQueue<>();
        final Thread reader = Thread.ofPlatform().name("enum-reader").start(() -> {
            try {
                assertWholeEnumPublication(registry, enumSize);
            } catch (final Throwable exception) {
                failures.add(exception);
            } finally {
                initialRead.countDown();
            }
            try {
                while (registrationDone.getCount() != 0) {
                    assertWholeEnumPublication(registry, enumSize);
                    Thread.onSpinWait();
                }
                assertWholeEnumPublication(registry, enumSize);
            } catch (final Throwable exception) {
                failures.add(exception);
            }
        });
        initialRead.await();
        final Thread writer = Thread.ofPlatform().name("enum-writer").start(() -> {
            try {
                registry.register("concurrent", ConcurrentKind.class);
            } catch (final Throwable exception) {
                failures.add(exception);
            } finally {
                registrationDone.countDown();
            }
        });

        writer.join();
        reader.join();

        assertAll(
                () -> assertThat(failures).isEmpty(),
                () -> assertThat(registry.size()).isEqualTo(enumSize),
                () -> assertThat(registry.kinds()).hasSize(enumSize));
    }

    @Test
    @Timeout(60)
    @DisplayName("concurrent first vocabulary calls publish one immutable instance")
    void publishesOneLazilyDerivedVocabulary() throws InterruptedException {
        final EnumKinds<VocabularyKind> binding = KindRegistry.create()
                .register("vocabulary", VocabularyKind.class);
        final CountDownLatch start = new CountDownLatch(1);
        final Vocabulary[] results = new Vocabulary[8];
        final Throwable[] failures = new Throwable[8];
        final Thread[] threads = new Thread[8];
        for (int index = 0; index < threads.length; index++) {
            final int slot = index;
            threads[index] = Thread.ofPlatform().name("vocabulary-build-" + index).start(() -> {
                try {
                    start.await();
                    results[slot] = binding.vocabulary();
                } catch (final Throwable exception) {
                    failures[slot] = exception;
                }
            });
        }

        start.countDown();
        for (final Thread thread : threads) {
            thread.join();
        }

        assertAll(
                () -> assertThat(failures).containsOnlyNulls(),
                () -> assertThat(results).doesNotContainNull());
        for (final Vocabulary result : results) {
            assertThat(result).isSameAs(results[0]);
        }
    }

    /**
     * Verifies that one concurrent observation contains either no enum kinds or every enum kind.
     *
     * @param registry the registry observed without taking its writer lock
     * @param enumSize the number of constants registered together
     */
    private static void assertWholeEnumPublication(@NotNull final KindRegistry registry, final int enumSize) {
        final int currentSize = registry.size();
        if (currentSize != 0 && currentSize != enumSize) {
            throw new AssertionError("reader observed a partial enum size: " + currentSize);
        }
        final int listedSize = registry.kinds().size();
        if (listedSize != 0 && listedSize != enumSize) {
            throw new AssertionError("reader observed a partial enum kind list: " + listedSize);
        }
        if (currentSize == enumSize) {
            final SyntaxKind last = registry.kind(enumSize - 1);
            if (last == null || last.id() != enumSize - 1) {
                throw new AssertionError("published enum size did not identify an initialized final slot");
            }
        }
    }

    /**
     * Declares a small enum used by concurrent registration.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private enum ConcurrentKind implements KindDeclaration {
        /**
         * First token.
         */
        A,
        /**
         * Second token.
         */
        B,
        /**
         * Third token.
         */
        C;

        /**
         * Returns an ordinary token specification.
         *
         * @return a token specification
         */
        @NotNull
        @Override
        public KindSpec spec() {
            return KindSpec.token();
        }
    }

    /**
     * Declares the three required roles for concurrent vocabulary derivation.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @SuppressWarnings("ImmutableEnumChecker")
    private enum VocabularyKind implements KindDeclaration {
        /**
         * End-of-input role.
         */
        EOF(KindSpec.eof()),
        /**
         * Error-token role.
         */
        UNKNOWN(KindSpec.errorToken()),
        /**
         * Error-node role.
         */
        ERROR(KindSpec.errorNode());

        /**
         * Retains the role specification.
         */
        @NotNull
        private final KindSpec spec;

        /**
         * Creates one role declaration.
         *
         * @param spec the role specification
         */
        VocabularyKind(@NotNull final KindSpec spec) {
            this.spec = spec;
        }

        /**
         * Returns the retained role specification.
         *
         * @return the role specification
         */
        @NotNull
        @Override
        public KindSpec spec() {
            return this.spec;
        }
    }
}
