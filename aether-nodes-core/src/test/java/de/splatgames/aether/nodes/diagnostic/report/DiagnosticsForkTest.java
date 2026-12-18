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

package de.splatgames.aether.nodes.diagnostic.report;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.message.Message;
import de.splatgames.aether.nodes.source.Span;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies deterministic fork replay, cross-thread saturation and joined-child lifecycle.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class DiagnosticsForkTest {

    @Test
    @DisplayName("real worker threads replay in join order rather than creation or completion order")
    void joinsWorkersInCallOrder() throws InterruptedException {
        final Diagnostics parent = Diagnostics.create(DiagnosticPolicy.TESTING);
        final Diagnostics first = parent.fork();
        final Diagnostics second = parent.fork();
        final CountDownLatch start = new CountDownLatch(1);
        final CountDownLatch done = new CountDownLatch(2);
        final AtomicReference<Throwable> failure = new AtomicReference<>();
        final Thread firstThread = worker(first, "first", start, done, failure);
        final Thread secondThread = worker(second, "second", start, done, failure);
        firstThread.start();
        secondThread.start();
        start.countDown();
        done.await();
        firstThread.join();
        secondThread.join();
        if (failure.get() != null) {
            throw new AssertionError("worker failed", failure.get());
        }

        parent.join(second);
        parent.join(first);

        assertThat(parent.finish().all()).extracting(value -> value.message().toPlainString())
                .containsExactly("second", "first");
    }

    @Test
    @DisplayName("unjoined forks produce one bug and join validation rejects misuse")
    void validatesJoinRelationships() {
        final Diagnostics firstRoot = Diagnostics.create();
        final Diagnostics child = firstRoot.fork();
        final Diagnostics secondRoot = Diagnostics.create();
        final Diagnostics foreign = secondRoot.fork();

        assertAll(
                () -> assertThatIllegalArgumentException().isThrownBy(() -> firstRoot.join(firstRoot))
                        .withMessageContaining("direct child"),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> firstRoot.join(foreign))
                        .withMessageContaining("direct child"),
                () -> assertThatIllegalStateException().isThrownBy(child::finish)
                        .withMessageContaining("joined"));

        final de.splatgames.aether.nodes.diagnostic.DiagnosticList result = firstRoot.finish();
        assertThat(result.codeIds()).containsExactly("AN1114");
    }

    @Test
    @DisplayName("joining twice is rejected and joined children expose only safe inspection")
    void closesChildAfterJoin() {
        final Diagnostics parent = Diagnostics.create();
        final Diagnostics child = parent.fork();
        child.error("child error");
        parent.join(child);

        assertAll(
                () -> assertThatIllegalStateException().isThrownBy(() -> parent.join(child))
                        .withMessageContaining("already joined"),
                () -> assertThat(child.policy()).isSameAs(parent.policy()),
                () -> assertThat(child.isFinished()).isFalse(),
                () -> assertThat(child.toString()).contains("joined"),
                () -> assertThatIllegalStateException().isThrownBy(child::snapshot),
                () -> assertThatIllegalStateException().isThrownBy(child::hasErrors),
                () -> assertThatIllegalStateException().isThrownBy(() -> child.error("late")),
                () -> assertThatIllegalStateException().isThrownBy(child::fork),
                () -> assertThatIllegalStateException().isThrownBy(child::speculate),
                () -> assertThatIllegalStateException().isThrownBy(child::asSink));
    }

    @Test
    @DisplayName("joined-child builders reject terminal operations and remain reported at the root")
    void rejectsJoinedChildBuilderTerminalOperations() {
        final Diagnostics root = Diagnostics.create();
        final Diagnostics child = root.fork();
        final DiagnosticBuilder cancelled = child.build(Severity.INFO, null, Message.text("cancelled"));
        final DiagnosticBuilder converted = child.build(Severity.INFO, null, Message.text("converted"));
        root.join(child);

        assertAll(
                () -> assertThatIllegalStateException().isThrownBy(cancelled::cancel)
                        .withMessageContaining("joined"),
                () -> assertThatIllegalStateException().isThrownBy(converted::toDiagnostic)
                        .withMessageContaining("joined"),
                () -> assertThat(root.finish().all()).extracting(value -> value.message().toPlainString())
                        .containsExactly("2 diagnostic builders were created but never emitted or cancelled"));
    }

    @Test
    @DisplayName("a failed join resumes without replaying retained child diagnostics")
    void resumesJoinAfterSinkFailure() {
        final AtomicInteger sinkCalls = new AtomicInteger();
        final IllegalStateException failure = new IllegalStateException("sink failed");
        final Diagnostics parent = Diagnostics.builder()
                .policy(DiagnosticPolicy.TESTING)
                .sink(diagnostic -> {
                    if (sinkCalls.incrementAndGet() == 2) {
                        throw failure;
                    }
                })
                .build();
        final Diagnostics child = parent.fork();
        child.error("first");
        child.error("second");
        child.error("third");

        assertThatThrownBy(() -> parent.join(child)).isSameAs(failure);

        assertAll(
                () -> assertThat(parent.snapshot().all())
                        .extracting(diagnostic -> diagnostic.message().toPlainString())
                        .containsExactly("first", "second"),
                () -> assertThat(parent.errorCount()).isEqualTo(2));

        parent.join(child);

        assertAll(
                () -> assertThat(parent.snapshot().all())
                        .extracting(diagnostic -> diagnostic.message().toPlainString())
                        .containsExactly("first", "second", "third"),
                () -> assertThat(parent.errorCount()).isEqualTo(3),
                () -> assertThat(sinkCalls).hasValue(3));
    }

    @Test
    @DisplayName("workers observe the root error saturation flag across threads")
    void publishesSaturationToWorker() throws InterruptedException {
        final Diagnostics parent = Diagnostics.create(DiagnosticPolicy.builder().errorLimit(1).build());
        final Diagnostics child = parent.fork();
        final CountDownLatch ready = new CountDownLatch(1);
        final CountDownLatch inspect = new CountDownLatch(1);
        final AtomicBoolean saturated = new AtomicBoolean();
        final AtomicReference<Throwable> failure = new AtomicReference<>();
        final Thread worker = Thread.ofPlatform().unstarted(() -> {
            try {
                ready.countDown();
                inspect.await();
                saturated.set(child.isSaturated());
            } catch (final Throwable throwable) {
                failure.set(throwable);
            }
        });
        worker.start();
        ready.await();

        parent.error("visible");
        parent.error("hidden");
        inspect.countDown();
        worker.join();
        if (failure.get() != null) {
            throw new AssertionError("worker failed", failure.get());
        }

        assertThat(saturated).isTrue();
        parent.join(child);
    }

    @Test
    @DisplayName("fork diagnostics deduplicate only against root state during join")
    void deduplicatesAtJoin() {
        final Diagnostic error = Diagnostic.builder(Severity.ERROR, Message.text("same")).build();
        final Diagnostics exact = Diagnostics.create();
        final Diagnostics exactFirst = exact.fork();
        final Diagnostics exactSecond = exact.fork();
        exactFirst.emit(error);
        exactSecond.emit(error);
        exact.join(exactFirst);
        exact.join(exactSecond);

        final Diagnostics none = Diagnostics.create(DiagnosticPolicy.TESTING);
        final Diagnostics noneFirst = none.fork();
        final Diagnostics noneSecond = none.fork();
        noneFirst.emit(error);
        noneSecond.emit(error);
        none.join(noneFirst);
        none.join(noneSecond);

        assertAll(
                () -> assertThat(exact.finish()).hasSize(1),
                () -> assertThat(exact.errorCount()).isOne(),
                () -> assertThat(none.finish()).hasSize(2),
                () -> assertThat(none.errorCount()).isEqualTo(2));
    }

    @Test
    @DisplayName("open child speculation is discarded and reported by the root at finish")
    void transfersAbandonedSpeculation() {
        final Diagnostics parent = Diagnostics.create();
        final Diagnostics child = parent.fork();
        final Speculation speculation = child.speculate();
        child.error("buffered child error");

        parent.join(child);
        final de.splatgames.aether.nodes.diagnostic.DiagnosticList result = parent.finish();

        assertAll(
                () -> assertThat(speculation.size()).isOne(),
                () -> assertThat(result.codeIds()).containsExactly("AN1111"),
                () -> assertThat(result.get(0).message().toPlainString()).contains("1 buffered diagnostics"));
    }

    @Test
    @DisplayName("nested forks join only through their direct parent")
    void joinsNestedForksThroughParent() {
        final Diagnostics root = Diagnostics.create(DiagnosticPolicy.TESTING);
        final Diagnostics child = root.fork();
        final Diagnostics grandchild = child.fork();
        grandchild.error("grandchild");

        assertThatIllegalArgumentException().isThrownBy(() -> root.join(grandchild));
        child.join(grandchild);
        root.join(child);

        assertThat(root.finish().all()).extracting(value -> value.message().toPlainString())
                .containsExactly("grandchild");
    }

    @Test
    @DisplayName("child stash delayed bugs suppressions and leaked builders transfer to the parent")
    void transfersDeferredAndCounterState() {
        final Diagnostics root = Diagnostics.create(DiagnosticPolicy.builder()
                .minimumSeverity(Severity.WARNING)
                .build());
        final Diagnostics child = root.fork();
        child.info(Span.of(0, 0, 1), "suppressed");
        final Diagnostic stashed = Diagnostic.builder(Severity.WARNING, Message.text("stashed")).build();
        child.stash(new StashKey("child"), stashed);
        child.delayedBug(null, "delayed child bug");
        final DiagnosticBuilder leaked = child.build(Severity.INFO, null, Message.text("leaked"));

        root.join(child);
        final de.splatgames.aether.nodes.diagnostic.DiagnosticList result = root.finish();

        assertAll(
                () -> assertThat(leaked.toString()).contains("open"),
                () -> assertThat(root.suppressedCount()).isOne(),
                () -> assertThat(result.all()).extracting(value -> value.message().toPlainString())
                        .containsExactly(
                                "stashed",
                                "delayed bug: delayed child bug",
                                "1 diagnostic builders were created but never emitted or cancelled"),
                () -> assertThat(result.codeIds()).containsExactly("AN1112", "AN1110"));
    }

    @Test
    @DisplayName("exactly one thousand twenty-four nested forks are allowed")
    void capsForkDepth() {
        final Diagnostics root = Diagnostics.create();
        final List<Diagnostics> lineage = new ArrayList<>();
        lineage.add(root);
        for (int index = 0; index < 1_024; index++) {
            final Diagnostics parent = lineage.getLast();
            lineage.add(parent.fork());
        }
        final Diagnostics deepest = lineage.getLast();

        assertAll(
                () -> assertThat(lineage).hasSize(1_025),
                () -> assertThatIllegalStateException().isThrownBy(deepest::fork)
                        .withMessageContaining("1024"));
    }

    /**
     * Creates one latch-synchronized worker that emits a single error.
     *
     * @param diagnostics the child confined to the worker
     * @param message the exact worker message
     * @param start shared start gate
     * @param done shared completion gate
     * @param failure first worker failure
     * @return an unstarted platform thread
     */
    @NotNull
    private static Thread worker(@NotNull final Diagnostics diagnostics, @NotNull final String message,
                                 @NotNull final CountDownLatch start, @NotNull final CountDownLatch done,
                                 @NotNull final AtomicReference<Throwable> failure) {
        return Thread.ofPlatform().unstarted(() -> {
            try {
                start.await();
                diagnostics.error(message);
            } catch (final Throwable throwable) {
                failure.compareAndSet(null, throwable);
            } finally {
                done.countDown();
            }
        });
    }
}
