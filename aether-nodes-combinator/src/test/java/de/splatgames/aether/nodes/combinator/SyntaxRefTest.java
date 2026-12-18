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

package de.splatgames.aether.nodes.combinator;

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static de.splatgames.aether.nodes.combinator.TestGrammar.TK;
import static de.splatgames.aether.nodes.combinator.TestGrammar.kind;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies set-once forward-reference state and concurrent assignment.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class SyntaxRefTest {

    /**
     * Maximum wait for one in-process concurrent-setter lifecycle event.
     */
    private static final long ASYNC_WAIT_SECONDS = 10L;

    @Test
    @DisplayName("a reference exposes its name and first assigned definition")
    void setsOnce() {
        final SyntaxRef<String> reference = Combinators.ref("type");
        final Syntax<String> definition = Combinators.text(kind(TK.IDENT));

        reference.set(definition);

        assertAll(
                () -> assertThat(reference.isSet()).isTrue(),
                () -> assertThat(reference.name()).isEqualTo("type"),
                () -> assertThat(reference.definition()).isSameAs(definition),
                () -> assertThat(reference.toString()).isEqualTo("SyntaxRef[type, set]"),
                () -> assertThatIllegalStateException().isThrownBy(() -> reference.set(definition))
                        .withMessage("reference type is already set"));
    }

    @Test
    @DisplayName("an unnamed reference reports null and rejects a null definition")
    void exposesUnnamedState() {
        final SyntaxRef<String> reference = Combinators.ref();

        assertAll(
                () -> assertThat(reference.name()).isNull(),
                () -> assertThat(reference.isSet()).isFalse(),
                () -> assertThat(reference.toString()).isEqualTo("SyntaxRef[unnamed, unset]"),
                () -> assertThatNullPointerException().isThrownBy(() -> reference.set(null))
                        .withMessage("definition"));
    }

    @Test
    @Timeout(60)
    @DisplayName("two concurrent setters produce exactly one winner")
    void assignsAtomically() throws InterruptedException {
        final SyntaxRef<String> reference = Combinators.ref("race");
        final Syntax<String> definition = Combinators.text(kind(TK.IDENT));
        final CountDownLatch ready = new CountDownLatch(2);
        final CountDownLatch start = new CountDownLatch(1);
        final AtomicInteger successes = new AtomicInteger();
        final AtomicInteger losers = new AtomicInteger();
        final AtomicReference<Throwable> failure = new AtomicReference<>();
        final Thread first = setter("reference-setter-1", reference, definition, ready, start,
                successes, losers, failure);
        final Thread second = setter("reference-setter-2", reference, definition, ready, start,
                successes, losers, failure);
        first.start();
        second.start();

        assertThat(ready.await(ASYNC_WAIT_SECONDS, TimeUnit.SECONDS)).isTrue();
        start.countDown();
        first.join(TimeUnit.SECONDS.toMillis(ASYNC_WAIT_SECONDS));
        second.join(TimeUnit.SECONDS.toMillis(ASYNC_WAIT_SECONDS));

        assertAll(
                () -> assertThat(first.isAlive()).isFalse(),
                () -> assertThat(second.isAlive()).isFalse(),
                () -> assertThat(failure.get()).isNull(),
                () -> assertThat(successes).hasValue(1),
                () -> assertThat(losers).hasValue(1),
                () -> assertThat(reference.isSet()).isTrue());
    }

    @Test
    @DisplayName("self-assignment is accepted and reported as left recursion by grammar creation")
    void acceptsSelfAssignment() {
        final SyntaxRef<String> reference = Combinators.ref("r");
        reference.set(reference);

        assertThat(reference.isSet()).isTrue();
        assertThat(org.assertj.core.api.Assertions.catchThrowable(
                () -> Grammar.of(TestGrammar.vocabulary(), reference)))
                .isInstanceOf(GrammarDefinitionException.class)
                .hasMessage("left recursion: r -> r");
    }

    /**
     * Creates one bounded concurrent setter thread.
     *
     * @param name the thread name
     * @param reference the shared reference
     * @param definition the assigned definition
     * @param ready readiness latch
     * @param start release latch
     * @param successes success count
     * @param losers expected losing count
     * @param failure unexpected failure slot
     * @return a new unstarted thread
     */
    @NotNull
    private static Thread setter(@NotNull final String name, @NotNull final SyntaxRef<String> reference,
                                 @NotNull final Syntax<String> definition, @NotNull final CountDownLatch ready,
                                 @NotNull final CountDownLatch start, @NotNull final AtomicInteger successes,
                                 @NotNull final AtomicInteger losers,
                                 @NotNull final AtomicReference<Throwable> failure) {
        final Thread thread = new Thread(() -> {
            ready.countDown();
            try {
                if (!start.await(ASYNC_WAIT_SECONDS, TimeUnit.SECONDS)) {
                    failure.compareAndSet(null, new AssertionError("setter release timed out"));
                    return;
                }
                reference.set(definition);
                successes.incrementAndGet();
            } catch (final IllegalStateException expected) {
                losers.incrementAndGet();
            } catch (final InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                failure.compareAndSet(null, interrupted);
            } catch (final Throwable unexpected) {
                failure.compareAndSet(null, unexpected);
            }
        }, name);
        thread.setDaemon(true);
        return thread;
    }
}
