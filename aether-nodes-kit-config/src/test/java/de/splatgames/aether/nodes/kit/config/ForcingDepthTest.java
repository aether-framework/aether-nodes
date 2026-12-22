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

package de.splatgames.aether.nodes.kit.config;

import de.splatgames.aether.nodes.kit.config.merge.MergePolicy;
import de.splatgames.aether.nodes.kit.config.merge.MergeStrategy;
import de.splatgames.aether.nodes.kit.config.value.ConfigValue;
import de.splatgames.aether.nodes.kit.config.value.DeferredComputation;
import de.splatgames.aether.nodes.kit.config.value.DeferredValue;
import de.splatgames.aether.nodes.kit.config.value.IntegerValue;
import de.splatgames.aether.nodes.kit.config.value.UnknownValue;
import de.splatgames.aether.nodes.source.Span;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * Verifies force-depth boundaries and native-stack headroom on bounded platform threads.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ForcingDepthTest {

    /**
     * Explicit stack with measurement-derived headroom for the default force-depth limit.
     */
    private static final long STACK_SIZE = 512L * 1024L;

    /**
     * Shared layer for generated chains.
     */
    private static final Layer USER = Layer.of("user", 10);

    @Test
    @DisplayName("a 201-leaf chain reports AN1024 once on winner and valueOf forcing paths")
    void reportsDepthOnceAndCompletesLaterLeaves() throws InterruptedException {
        runOnStack(STACK_SIZE, () -> assertOverLimitChain(MergeStrategy.lastWins(), true));
        runOnStack(STACK_SIZE, () -> assertOverLimitChain(MergeStrategy.unify(), false));
    }

    @Test
    @DisplayName("exactly 128 deferred levels pass and the 129th is refused")
    void enforcesExactDefaultBoundary() {
        final ConfigResolution atLimit = chain(128, MergeStrategy.lastWins(), null).resolve();
        final ConfigResolution overLimit = chain(129, MergeStrategy.lastWins(), null).resolve();

        assertAll(
                () -> assertThat(atLimit.diagnostics()).isEmpty(),
                () -> assertThat(atLimit.config().integer("k0")).isEqualTo(128L),
                () -> assertThat(overLimit.diagnostics().codeIds()).containsExactly("AN1024"),
                () -> assertThat(overLimit.config().value(ConfigPath.of("k0")))
                        .isInstanceOf(UnknownValue.class));
    }

    @Test
    @DisplayName("a depth limit of one allows a plain dependency and rejects a deferred dependency")
    void enforcesDepthOne() {
        final ResolveOptions options = ResolveOptions.builder()
                .limits(ConfigLimits.defaults().withMaxForceDepth(1))
                .build();
        final ConfigResolution plain = LayeredConfig.builder()
                .set(USER, ConfigPath.of("a"), DeferredValue.of(
                        context -> context.lookup(ConfigPath.of("b"))), null)
                .set(USER, ConfigPath.of("b"), IntegerValue.of(1), null)
                .build()
                .resolve(options);
        final ConfigResolution deferred = LayeredConfig.builder()
                .set(USER, ConfigPath.of("a"), DeferredValue.of(
                        context -> context.lookup(ConfigPath.of("b"))), null)
                .set(USER, ConfigPath.of("b"), DeferredValue.of(context -> IntegerValue.of(1)), null)
                .build()
                .resolve(options);

        assertAll(
                () -> assertThat(plain.diagnostics()).isEmpty(),
                () -> assertThat(plain.config().integer("a")).isEqualTo(1L),
                () -> assertThat(deferred.diagnostics().codeIds()).containsExactly("AN1024"),
                () -> assertThat(deferred.config().value(ConfigPath.of("a")))
                        .isInstanceOf(UnknownValue.class),
                () -> assertThat(deferred.config().value(ConfigPath.of("b")))
                        .isInstanceOf(UnknownValue.class));
    }

    @Test
    @DisplayName("an unbounded stream of returned deferred values stops at the force-depth limit")
    void boundsReturnedDeferredChain() {
        final int[] computations = {0};
        final AtomicReference<DeferredComputation> computation = new AtomicReference<>();
        computation.set(context -> {
            computations[0]++;
            return DeferredValue.of(computation.get());
        });

        final ConfigResolution resolution = LayeredConfig.builder()
                .set(USER, ConfigPath.of("x"), DeferredValue.of(computation.get()), null)
                .build()
                .resolve();

        assertAll(
                () -> assertThat(resolution.diagnostics().codeIds()).containsExactly("AN1024"),
                () -> assertThat(resolution.config().value(ConfigPath.of("x")))
                        .isInstanceOf(UnknownValue.class),
                () -> assertThat(computations[0]).isEqualTo(128));
    }

    @Test
    @DisplayName("the default force-depth limit fits the platform default thread stack")
    void defaultLimitFitsDefaultPlatformStack() throws InterruptedException {
        runOnStack(0, () -> assertOverLimitChain(MergeStrategy.lastWins(), false));
    }

    /**
     * Resolves and checks the 201-leaf overflow shape for one strategy.
     *
     * @param strategy the merge strategy to exercise
     * @param verifyCounts whether to check the single-candidate invocation counts
     */
    private static void assertOverLimitChain(@NotNull final MergeStrategy strategy,
            final boolean verifyCounts
    ) {
        final int[] computations = new int[201];
        final ConfigResolution resolution = chain(200, strategy, computations).resolve(options(strategy));
        final UnknownValue first = (UnknownValue) resolution.config().value(ConfigPath.of("k0"));
        final UnknownValue refused = (UnknownValue) resolution.config().value(ConfigPath.of("k128"));

        assertAll(
                () -> assertThat(resolution.diagnostics().codeIds()).containsExactly("AN1024"),
                () -> assertThat(resolution.diagnostics().get(0).message().toPlainString())
                        .isEqualTo("evaluating `k0` needs more than 128 nested evaluations"),
                () -> assertThat(resolution.diagnostics().get(0).anchorSpan()).isEqualTo(Span.of(0, 256, 257)),
                () -> assertThat(first.isPoisoned()).isTrue(),
                () -> assertThat(refused.isPoisoned()).isTrue(),
                () -> assertThat(first.poison()).isSameAs(refused.poison()),
                () -> assertThat(resolution.config().integer("k129")).isEqualTo(71L),
                () -> assertThat(resolution.config().integer("k200")).isZero());
        if (verifyCounts) {
            for (int index = 0; index < 128; index++) {
                assertThat(computations[index]).as("k%d computation count", index).isEqualTo(1);
            }
            assertThat(computations[128]).isZero();
            for (int index = 129; index < 200; index++) {
                assertThat(computations[index]).as("k%d computation count", index).isEqualTo(1);
            }
        }
    }

    /**
     * Builds a chain with the requested number of deferred links followed by one plain zero leaf.
     *
     * @param deferredCount number of deferred leaves
     * @param strategy strategy shape, with two candidates per leaf for {@code unify}
     * @param computations optional per-path invocation counters
     * @return the immutable layered configuration
     */
    @SuppressWarnings("ReferenceEquality")
    @NotNull
    private static LayeredConfig chain(final int deferredCount,
            @NotNull final MergeStrategy strategy,
            @Nullable final int[] computations
    ) {
        final LayeredConfig.Builder builder = LayeredConfig.builder();
        for (int index = 0; index < deferredCount; index++) {
            final int current = index;
            final ConfigPath path = ConfigPath.of("k" + index);
            final ConfigPath next = ConfigPath.of("k" + (index + 1));
            final DeferredComputation incrementing = context -> {
                if (computations != null) {
                    computations[current]++;
                }
                final ConfigValue value = context.lookup(next);
                if (value instanceof IntegerValue(final long integer)) {
                    return IntegerValue.of(integer + 1);
                }
                return value == null ? UnknownValue.of("missing chain dependency") : value;
            };
            builder.set(USER, path, DeferredValue.of(incrementing), Span.of(0, index * 2, index * 2 + 1));
            if (strategy == MergeStrategy.unify()) {
                builder.set(USER, path, DeferredValue.of(incrementing), Span.of(0, index * 2, index * 2 + 1));
            }
        }
        builder.set(
                USER,
                ConfigPath.of("k" + deferredCount),
                IntegerValue.of(0),
                Span.of(0, deferredCount * 2, deferredCount * 2 + 1));
        return builder.build();
    }

    /**
     * Creates options selecting one strategy.
     *
     * @param strategy the default merge strategy
     * @return immutable resolution options
     */
    @NotNull
    private static ResolveOptions options(@NotNull final MergeStrategy strategy) {
        return ResolveOptions.builder().mergePolicy(MergePolicy.of(strategy)).build();
    }

    /**
     * Runs assertions on a platform thread with a bounded join and rethrows any captured failure.
     *
     * @param stackSize requested native stack bytes, or zero for the platform default
     * @param body assertion body
     * @throws InterruptedException if the test thread is interrupted while joining
     */
    private static void runOnStack(final long stackSize, @NotNull final Runnable body) throws InterruptedException {
        final AtomicReference<Throwable> failure = new AtomicReference<>();
        final Thread thread = new Thread(null, () -> {
            try {
                body.run();
            } catch (final Throwable throwable) {
                failure.set(throwable);
            }
        }, "deep-chain", stackSize);
        thread.start();
        final boolean terminated = thread.join(Duration.ofSeconds(60));
        assertThat(terminated).as("deep-chain thread terminated within ten seconds").isTrue();
        final Throwable thrown = failure.get();
        if (thrown instanceof final RuntimeException runtime) {
            throw runtime;
        }
        if (thrown instanceof final Error error) {
            throw error;
        }
        if (thrown != null) {
            fail("deep-chain thread failed", thrown);
        }
    }
}
