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

package de.splatgames.aether.nodes.lsp.internal;

import de.splatgames.aether.nodes.ide.VfsPath;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

/**
 * Verifies with a timer driven by hand when the client is asked to load inlay hints again.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
class InlayHintRefresherTest {

    /**
     * Document whose hints are shown.
     */
    @NotNull
    private static final VfsPath A = VfsPath.of("file:///ws/a.tiny");

    /**
     * Second document.
     */
    @NotNull
    private static final VfsPath B = VfsPath.of("file:///ws/b.tiny");

    /**
     * Documents that are open.
     */
    @NotNull
    private final Set<VfsPath> open = new HashSet<>(Set.of(A, B));

    /**
     * Timers in the order of their start.
     */
    @NotNull
    private final List<Timer> timers = new ArrayList<>();

    /**
     * Number of sent refreshes.
     */
    @NotNull
    private final AtomicInteger sent = new AtomicInteger();

    @Test
    @DisplayName("a burst of changes elsewhere gives one refresh after the pause")
    void refreshesOnceAfterBurst() {
        final InlayHintRefresher refresher = this.refresher(Duration.ofMillis(200));
        refresher.asked(A);
        for (int change = 0; change < 20; change++) {
            refresher.changed(B);
        }

        assertThat(this.timers).hasSize(20).extracting(Timer::delay).containsOnly(Duration.ofMillis(500));
        assertThat(this.timers.subList(0, 19)).allMatch(timer -> timer.handle().isCancelled());
        assertThat(this.timers.getLast().handle().isCancelled()).isFalse();
        this.timers.forEach(timer -> timer.task().run());
        assertThat(this.sent).as("a replaced timer that still fires does nothing").hasValue(1);
        this.timers.getLast().task().run();
        assertThat(this.sent).hasValue(1);

        refresher.changed(B);
        this.timers.getLast().task().run();
        assertThat(this.sent).as("the next change counts again").hasValue(2);
    }

    @Test
    @DisplayName("nothing is scheduled while no other document shows hints")
    void ignoresChangesOfShownDocument() {
        final InlayHintRefresher refresher = this.refresher(Duration.ZERO);
        refresher.changed(A);
        refresher.closed(A);
        refresher.asked(A);
        refresher.asked(A);
        refresher.changed(A);
        assertThat(this.timers).isEmpty();

        refresher.asked(B);
        refresher.changed(A);
        assertThat(this.timers).as("now another one does").hasSize(1);
    }

    @Test
    @DisplayName("a closed document is forgotten, and closing refreshes the others")
    void forgetsClosedDocuments() {
        final InlayHintRefresher refresher = this.refresher(Duration.ZERO);
        refresher.asked(A);
        refresher.asked(B);
        refresher.closed(B);
        assertThat(this.timers).hasSize(1);
        refresher.changed(A);
        assertThat(this.timers).as("only the changed one is left").hasSize(1);
        refresher.closed(A);
        refresher.changed(B);
        assertThat(this.timers).hasSize(1);
        this.timers.getFirst().task().run();
        assertThat(this.sent).hasValue(1);
    }

    @Test
    @DisplayName("a request that starts to work after its document was closed is not recorded")
    void ignoresRequestOfClosedDocument() {
        final InlayHintRefresher refresher = this.refresher(Duration.ZERO);
        this.open.remove(A);
        refresher.closed(A);
        refresher.asked(A);
        for (int change = 0; change < 4; change++) {
            refresher.changed(B);
        }
        assertThat(this.timers).as("nobody shows hints").isEmpty();

        this.open.add(A);
        refresher.asked(A);
        refresher.changed(B);
        assertThat(this.timers).as("opened again").hasSize(1);
    }

    @Test
    @DisplayName("a lost answer schedules a refresh, whatever was asked before")
    void refreshesAfterLostAnswer() {
        final InlayHintRefresher refresher = this.refresher(Duration.ofSeconds(2));
        refresher.lost();
        refresher.lost();
        assertThat(this.timers).extracting(Timer::delay).containsExactly(Duration.ofSeconds(2), Duration.ofSeconds(2));
        this.timers.forEach(timer -> timer.task().run());
        assertThat(this.sent).hasValue(1);
    }

    @Test
    @DisplayName("settings and files on disk refresh at once and drop the waiting refresh")
    void refreshesEverythingAtOnce() {
        final InlayHintRefresher refresher = this.refresher(Duration.ZERO);
        refresher.everything();
        assertThat(this.sent).hasValue(1);
        refresher.lost();
        refresher.everything();
        assertThat(this.timers.getFirst().handle().isCancelled()).isTrue();
        this.timers.getFirst().task().run();
        assertThat(this.sent).hasValue(2);
    }

    @Test
    @DisplayName("after the stop nothing is sent or scheduled")
    void stops() {
        final InlayHintRefresher refresher = this.refresher(Duration.ZERO);
        refresher.asked(A);
        refresher.changed(B);
        refresher.stop();
        assertThat(this.timers.getFirst().handle().isCancelled()).isTrue();
        this.timers.getFirst().task().run();
        refresher.changed(B);
        refresher.closed(B);
        refresher.lost();
        refresher.everything();
        refresher.stop();
        assertThat(this.timers).hasSize(1);
        assertThat(this.sent).hasValue(0);
    }

    @Test
    @DisplayName("a timer that is closed already is no failure")
    void survivesClosedTimer() {
        final InlayHintRefresher refresher = new InlayHintRefresher(
                this.sent::incrementAndGet, this.open::contains, (task, delay) -> null, Duration.ZERO);
        assertThatCode(() -> {
            refresher.lost();
            refresher.lost();
            refresher.stop();
        }).doesNotThrowAnyException();
        assertThat(this.sent).hasValue(0);
    }

    @Test
    @DisplayName("the refresher can be used while a refresh is sent")
    void holdsNoLockWhileSending() {
        final List<InlayHintRefresher> own = new ArrayList<>();
        final InlayHintRefresher refresher = new InlayHintRefresher(() -> {
            this.sent.incrementAndGet();
            assertThat(CompletableFuture.runAsync(() -> own.getFirst().asked(A)))
                    .as("another thread gets the lock").succeedsWithin(Duration.ofSeconds(30));
        }, this.open::contains, this::start, Duration.ZERO);
        own.add(refresher);
        refresher.everything();
        refresher.lost();
        this.timers.getFirst().task().run();
        assertThat(this.sent).hasValue(2);
    }

    /**
     * Creates a refresher on the timer of the test.
     *
     * @param quiet pause of the session
     * @return the refresher
     */
    @NotNull
    private InlayHintRefresher refresher(@NotNull final Duration quiet) {
        return new InlayHintRefresher(this.sent::incrementAndGet, this.open::contains, this::start, quiet);
    }

    /**
     * Records a timer without running it.
     *
     * @param task task of the timer
     * @param delay pause before the task
     * @return handle of the timer
     */
    @NotNull
    private CompletableFuture<Void> start(@NotNull final Runnable task, @NotNull final Duration delay) {
        final Timer timer = new Timer(task, delay, new CompletableFuture<>());
        this.timers.add(timer);
        return timer.handle();
    }

    /**
     * One started timer.
     *
     * @param task task of the timer
     * @param delay pause before the task
     * @param handle handle that records a cancellation
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private record Timer(@NotNull Runnable task, @NotNull Duration delay, @NotNull CompletableFuture<Void> handle) {
    }
}
