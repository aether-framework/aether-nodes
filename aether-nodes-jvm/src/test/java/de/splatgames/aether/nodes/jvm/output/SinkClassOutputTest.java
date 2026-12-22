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

package de.splatgames.aether.nodes.jvm.output;

import de.splatgames.aether.nodes.jvm.EmittedClass;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatNoException;
import static org.junit.jupiter.api.Assertions.assertSame;

/**
 * Verifies sink delivery, portable path conflicts, retry behavior, copying, and serialized concurrency.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class SinkClassOutputTest {

    @Test
    @DisplayName("passes the portable class path and complete bytes to the sink")
    void passesPathAndBytes() throws IOException {
        final EmittedClass emitted = TestClasses.named("a/b/C");
        final Map<String, byte[]> received = new ConcurrentHashMap<>();
        try (ClassOutput output = ClassOutput.of(received::put)) {
            output.write(emitted);
        }

        assertThat(received).containsOnlyKeys("a/b/C.class");
        assertThat(received.get("a/b/C.class")).containsExactly(emitted.bytes());
    }

    @Test
    @DisplayName("rejects backslash, NUL, and unpaired-surrogate class paths before calling the sink")
    void rejectsUnsafePathsBeforeSink() throws IOException {
        final AtomicInteger calls = new AtomicInteger();
        try (ClassOutput output = ClassOutput.of((path, bytes) -> calls.incrementAndGet())) {
            assertThatIllegalArgumentException()
                    .isThrownBy(() -> output.write(TestClasses.named("a\\B")))
                    .withMessage("class file path \"a\\B.class\" is invalid: backslash");
            assertThatIllegalArgumentException()
                    .isThrownBy(() -> output.write(TestClasses.named("a\0B")))
                    .withMessage("class file path \"a\0B.class\" is invalid: NUL character");
            assertThatIllegalArgumentException()
                    .isThrownBy(() -> output.write(TestClasses.named("a\ud800B")))
                    .withMessage("class file path \"a\ud800B.class\" is invalid: unpaired surrogate");
        }
        assertThat(calls).hasValue(0);
    }

    @Test
    @DisplayName("rejects duplicate, file-case, and directory-case conflicts on every platform")
    void rejectsPortableConflicts() throws IOException {
        try (ClassOutput duplicate = ClassOutput.of((path, bytes) -> { })) {
            duplicate.write(TestClasses.named("a/B"));
            assertThatIllegalArgumentException()
                    .isThrownBy(() -> duplicate.write(TestClasses.named("a/B")))
                    .withMessage("path \"a/B.class\" was already written");
        }
        try (ClassOutput fileCase = ClassOutput.of((path, bytes) -> { })) {
            fileCase.write(TestClasses.named("a/B"));
            assertThatIllegalArgumentException()
                    .isThrownBy(() -> fileCase.write(TestClasses.named("a/b")))
                    .withMessage("path \"a/b.class\" conflicts by letter case with \"a/B.class\"");
        }
        try (ClassOutput directoryCase = ClassOutput.of((path, bytes) -> { })) {
            directoryCase.write(TestClasses.named("Foo/X"));
            assertThatIllegalArgumentException()
                    .isThrownBy(() -> directoryCase.write(TestClasses.named("foo/Y")))
                    .withMessage("path \"foo/Y.class\" conflicts by letter case with \"Foo/X.class\""
                            + " in directory \"Foo\"");
        }
    }

    @Test
    @DisplayName("a sink cannot recursively write another class into the same output")
    void rejectsReentrantWritesFromSink() throws IOException {
        final List<String> received = new ArrayList<>();
        final AtomicReference<ClassOutput> reference = new AtomicReference<>();
        final ClassOutput output = ClassOutput.of((path, bytes) -> {
            received.add(path);
            assertThatIllegalStateException()
                    .isThrownBy(() -> reference.get().write(TestClasses.named("a/b")))
                    .withMessage("class output cannot write from its sink");
        });
        reference.set(output);

        try (output) {
            output.write(TestClasses.named("a/B"));
            assertThatIllegalArgumentException()
                    .isThrownBy(() -> output.write(TestClasses.named("a/b")))
                    .withMessage("path \"a/b.class\" conflicts by letter case with \"a/B.class\"");
        }

        assertThat(received).containsExactly("a/B.class");
    }

    @Test
    @DisplayName("close is idempotent and writes after close fail")
    void enforcesLifecycle() throws IOException {
        final ClassOutput output = ClassOutput.of((path, bytes) -> { });
        output.close();
        assertThatNoException().isThrownBy(output::close);
        assertThatIllegalStateException()
                .isThrownBy(() -> output.write(TestClasses.named("A")))
                .withMessage("class output is closed");
    }

    @Test
    @DisplayName("a sink failure propagates by identity and leaves the path retryable")
    void sinkFailureLeavesPathRetryable() throws IOException {
        final IllegalStateException failure = new IllegalStateException("full");
        final AtomicBoolean fail = new AtomicBoolean(true);
        final AtomicInteger calls = new AtomicInteger();
        final ClassOutput output = ClassOutput.of((path, bytes) -> {
            calls.incrementAndGet();
            if (fail.getAndSet(false)) {
                throw failure;
            }
        });
        final EmittedClass emitted = TestClasses.named("a/B");
        try (output) {
            try {
                output.write(emitted);
                throw new AssertionError("sink failure was not propagated");
            } catch (final IllegalStateException actual) {
                assertSame(failure, actual);
            }
            output.write(emitted);
        }
        assertThat(calls).hasValue(2);
    }

    @Test
    @DisplayName("each output receives a fresh byte array that another sink cannot mutate")
    void suppliesFreshByteArrays() throws IOException {
        final EmittedClass emitted = TestClasses.named("a/B");
        final AtomicReference<byte[]> observed = new AtomicReference<>();
        try (ClassOutput mutating = ClassOutput.of((path, bytes) -> bytes[0] = 0);
                ClassOutput recording = ClassOutput.of((path, bytes) -> observed.set(bytes))) {
            mutating.write(emitted);
            recording.write(emitted);
        }

        assertThat(observed.get()).containsExactly(emitted.bytes());
    }

    @Test
    @Timeout(value = 60, unit = TimeUnit.SECONDS)
    @DisplayName("accepts a 20000-segment emitted class path iteratively")
    void acceptsVeryDeepClassPath() throws IOException {
        final EmittedClass emitted = TestClasses.named("x/".repeat(19_999) + "C");
        try (ClassOutput output = ClassOutput.of((path, bytes) -> { })) {
            output.write(emitted);
        }
    }

    @Test
    @DisplayName("serializes sink calls from eight concurrent writers")
    void serializesConcurrentSinkCalls() throws InterruptedException {
        final int threadCount = 8;
        final int classesPerThread = 50;
        final List<EmittedClass> classes = new ArrayList<>(threadCount * classesPerThread);
        for (int index = 0; index < threadCount * classesPerThread; index++) {
            classes.add(TestClasses.named("parallel/C" + index));
        }
        final AtomicInteger active = new AtomicInteger();
        final AtomicInteger maximum = new AtomicInteger();
        final AtomicInteger calls = new AtomicInteger();
        final ClassOutput output = ClassOutput.of((path, bytes) -> {
            final int current = active.incrementAndGet();
            maximum.accumulateAndGet(current, Math::max);
            try {
                for (int iteration = 0; iteration < 100; iteration++) {
                    Thread.onSpinWait();
                }
                calls.incrementAndGet();
            } finally {
                active.decrementAndGet();
            }
        });
        final CountDownLatch start = new CountDownLatch(1);
        final AtomicReference<Throwable> failure = new AtomicReference<>();
        final List<Thread> threads = new ArrayList<>();
        for (int threadIndex = 0; threadIndex < threadCount; threadIndex++) {
            final int startIndex = threadIndex * classesPerThread;
            final Thread thread = new Thread(() -> {
                try {
                    if (!start.await(60, TimeUnit.SECONDS)) {
                        throw new AssertionError("concurrent sink start latch timed out");
                    }
                    for (int classIndex = startIndex; classIndex < startIndex + classesPerThread; classIndex++) {
                        output.write(classes.get(classIndex));
                    }
                } catch (final Throwable thrown) {
                    failure.compareAndSet(null, thrown);
                }
            });
            threads.add(thread);
            thread.start();
        }

        start.countDown();
        for (final Thread thread : threads) {
            thread.join(60_000L);
            assertThat(thread.isAlive()).as("writer thread ended within two seconds").isFalse();
        }
        try {
            output.close();
        } catch (final IOException exception) {
            throw new AssertionError("sink close failed", exception);
        }

        assertThat(failure.get()).isNull();
        assertThat(calls).hasValue(400);
        assertThat(maximum).hasValue(1);
    }
}
