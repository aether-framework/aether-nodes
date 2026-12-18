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

package de.splatgames.aether.nodes.process.internal;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies leaves-first bounded process-tree termination with recording fake handles.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ProcessTreeTest {

    @Test
    @DisplayName("descendants are snapshotted before TERM and ordered deepest-first with the root last")
    void snapshotsAndOrdersBeforeTerm() {
        final List<String> events = new ArrayList<>();
        final FakeHandle root = new FakeHandle(1, null, events, true, true, true);
        final FakeHandle child = new FakeHandle(2, root, events, true, true, true);
        final FakeHandle deepest = new FakeHandle(3, child, events, true, true, true);
        final FakeHandle sibling = new FakeHandle(4, root, events, true, true, true);
        root.setDescendants(List.of(child, sibling, deepest), List.of());
        final int leftAlive = ProcessTree.terminate(
                root, Duration.ofMillis(10), Duration.ofMillis(10), ignored -> false);
        assertAll(
                () -> assertThat(leftAlive).isZero(),
                () -> assertThat(events).containsExactly(
                        "snapshot:1", "term:3", "term:2", "term:4", "term:1"));
    }

    @Test
    @DisplayName("unsupported normal termination skips TERM and a fresh snapshot catches a late descendant")
    void forcesAndRefreshes() {
        final List<String> events = new ArrayList<>();
        final FakeHandle root = new FakeHandle(10, null, events, false, false, false);
        final FakeHandle child = new FakeHandle(11, root, events, false, false, true);
        final FakeHandle late = new FakeHandle(12, root, events, false, false, true);
        root.setDescendants(List.of(child), List.of(child, late));
        final int leftAlive = ProcessTree.terminate(
                root, Duration.ZERO, Duration.ofMillis(10), ignored -> false);
        assertAll(
                () -> assertThat(leftAlive).isEqualTo(1),
                () -> assertThat(events).doesNotContain("term:10", "term:11", "term:12"),
                () -> assertThat(events).containsSubsequence(
                        "snapshot:10", "force:11", "force:10", "snapshot:10", "force:12"));
    }

    @Test
    @Timeout(60)
    @DisplayName("unkillable handles return a bounded survivor count")
    void boundsUnkillableWait() {
        final List<String> events = new ArrayList<>();
        final FakeHandle first = new FakeHandle(Long.MAX_VALUE - 1, null, events, true, false, false);
        final FakeHandle second = new FakeHandle(Long.MAX_VALUE - 2, null, events, true, false, false);
        final int leftAlive = ProcessTree.terminateAll(
                List.of(first, second),
                Duration.ofMillis(10),
                Duration.ofMillis(10),
                ignored -> false);

        assertThat(leftAlive).isEqualTo(2);
    }

    @Test
    @DisplayName("the zombie predicate treats an otherwise live handle as dead")
    void treatsZombieAsDead() {
        final List<String> events = new ArrayList<>();
        final FakeHandle zombie = new FakeHandle(99, null, events, true, false, false);
        final int leftAlive = ProcessTree.terminateAll(
                List.of(zombie), Duration.ZERO, Duration.ZERO, pid -> pid == 99);
        assertAll(
                () -> assertThat(leftAlive).isZero(),
                () -> assertThat(events).isEmpty());
    }

    @Test
    @DisplayName("a zombie reaped while its liveness is read is neither signalled nor counted")
    void ignoresZombieReapedDuringLivenessRead() {
        final List<String> events = new ArrayList<>();
        final FakeHandle zombie = new FakeHandle(98, null, events, true, false, false);
        zombie.reapOnLivenessRead();
        final int leftAlive = ProcessTree.terminateAll(
                List.of(zombie), Duration.ZERO, Duration.ZERO, pid -> pid == 98 && !zombie.isReaped());
        assertAll(
                () -> assertThat(leftAlive).isZero(),
                () -> assertThat(events).isEmpty());
    }

    /**
     * Records signals and exposes deterministic parent and descendant metadata without using JDK reapers.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class FakeHandle implements ProcessHandle {

        /**
         * Stable fake pid.
         */
        private final long pid;

        /**
         * Optional fake parent.
         */
        @Nullable
        private final FakeHandle parent;

        /**
         * Shared chronological event list.
         */
        @NotNull
        private final List<String> events;

        /**
         * Whether normal termination is supported.
         */
        private final boolean normal;

        /**
         * Whether TERM changes liveness.
         */
        private final boolean diesOnTerm;

        /**
         * Whether KILL changes liveness.
         */
        private final boolean diesOnKill;

        /**
         * Current liveness.
         */
        private boolean alive = true;

        /**
         * Whether the next liveness read reaps the process, as a JDK reaper thread can right after the read.
         */
        private boolean reapOnRead;

        /**
         * Whether the process has been reaped and no longer exists.
         */
        private boolean reaped;

        /**
         * Descendants returned by the first snapshot.
         */
        @NotNull
        private List<ProcessHandle> firstDescendants = List.of();

        /**
         * Descendants returned by later snapshots.
         */
        @NotNull
        private List<ProcessHandle> laterDescendants = List.of();

        /**
         * Number of descendant snapshots.
         */
        private int snapshots;

        /**
         * Creates one recording handle.
         *
         * @param pid stable fake pid
         * @param parent optional fake parent
         * @param events shared event list
         * @param normal whether TERM is supported
         * @param diesOnTerm whether TERM kills the handle
         * @param diesOnKill whether KILL kills the handle
         */
        private FakeHandle(final long pid,
                @Nullable final FakeHandle parent,
                @NotNull final List<String> events,
                final boolean normal,
                final boolean diesOnTerm,
                final boolean diesOnKill) {
            this.pid = pid;
            this.parent = parent;
            this.events = events;
            this.normal = normal;
            this.diesOnTerm = diesOnTerm;
            this.diesOnKill = diesOnKill;
        }

        /**
         * Configures first and later descendant snapshots.
         *
         * @param first first snapshot
         * @param later subsequent snapshots
         */
        private void setDescendants(@NotNull final List<? extends ProcessHandle> first,
                @NotNull final List<? extends ProcessHandle> later) {
            this.firstDescendants = List.copyOf(first);
            this.laterDescendants = List.copyOf(later);
        }

        /**
         * Makes the next liveness read report the process as present and then reap it.
         *
         * <p>This models a zombie whose reaper runs between two reads of its state: the read that sees it answers
         * {@code true}, and every later read finds no process.
         */
        private void reapOnLivenessRead() {
            this.reapOnRead = true;
        }

        /**
         * Reports whether the process has been reaped.
         *
         * @return {@code true} after a reaping liveness read
         */
        private boolean isReaped() {
            return this.reaped;
        }

        /**
         * Returns the stable fake pid.
         *
         * @return fake pid
         */
        @Override
        public long pid() {
            return this.pid;
        }

        /**
         * Returns the configured parent.
         *
         * @return optional parent
         */
        @NotNull
        @Override
        public Optional<ProcessHandle> parent() {
            return Optional.ofNullable(this.parent);
        }

        /**
         * Returns no direct-child stream because the tested algorithm uses descendants.
         *
         * @return empty stream
         */
        @NotNull
        @Override
        public Stream<ProcessHandle> children() {
            return Stream.empty();
        }

        /**
         * Records and returns the configured bounded snapshot.
         *
         * @return first or later descendant stream
         */
        @NotNull
        @Override
        public Stream<ProcessHandle> descendants() {
            this.events.add("snapshot:" + this.pid);
            final List<ProcessHandle> selected = this.snapshots++ == 0
                    ? this.firstDescendants
                    : this.laterDescendants;
            return selected.stream();
        }

        /**
         * Returns harmless current-process metadata unused by termination.
         *
         * @return a JDK info value
         */
        @NotNull
        @Override
        public Info info() {
            return ProcessHandle.current().info();
        }

        /**
         * Fails if the implementation regresses to non-child reaper futures.
         *
         * @return never returns
         */
        @NotNull
        @Override
        public CompletableFuture<ProcessHandle> onExit() {
            throw new AssertionError("ProcessTree must not call onExit");
        }

        /**
         * Returns configured TERM support.
         *
         * @return configured support flag
         */
        @Override
        public boolean supportsNormalTermination() {
            return this.normal;
        }

        /**
         * Records TERM and optionally changes liveness.
         *
         * @return {@code true}
         */
        @Override
        public boolean destroy() {
            this.events.add("term:" + this.pid);
            if (this.diesOnTerm) {
                this.alive = false;
            }
            return true;
        }

        /**
         * Records KILL and optionally changes liveness.
         *
         * @return {@code true}
         */
        @Override
        public boolean destroyForcibly() {
            this.events.add("force:" + this.pid);
            if (this.diesOnKill) {
                this.alive = false;
            }
            return true;
        }

        /**
         * Returns configured current liveness and applies a pending reap afterwards.
         *
         * @return current fake state
         */
        @Override
        public boolean isAlive() {
            final boolean result = this.alive;
            if (this.reapOnRead) {
                this.reapOnRead = false;
                this.reaped = true;
                this.alive = false;
            }
            return result;
        }

        /**
         * Orders handles by pid like the JDK contract.
         *
         * @param other other handle
         * @return signed pid comparison
         * @throws NullPointerException if {@code other} is {@code null}
         */
        @Override
        public int compareTo(@NotNull final ProcessHandle other) {
            return Long.compare(this.pid, other.pid());
        }
    }
}
