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

package de.splatgames.aether.nodes.runtime;

import com.code_intelligence.jazzer.api.FuzzedDataProvider;
import com.code_intelligence.jazzer.junit.FuzzTest;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.SplittableRandom;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Checks structured evaluator programs against outcome, poisoning and fail-fast invariants.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class EvaluatorFuzzTest {

    /**
     * Empty seed that completes without executing an operation.
     */
    private static final byte[] EMPTY_SEED = {};

    /**
     * Seed with zero step capacity followed by one single-step operation.
     */
    private static final byte[] STEP_LIMIT_SEED = {0, 0, 0, 0, 0};

    /**
     * Seed with zero step capacity followed by the swallow-and-return operation.
     */
    private static final byte[] SWALLOW_SEED = {0, 0, 0, 0, 7};

    @FuzzTest
    @DisplayName("every structured evaluator program becomes a consistent result without escaping")
    void evaluatorNeverThrows(@NotNull final FuzzedDataProvider data) {
        runProgram(data.consumeRemainingAsBytes());
    }

    @Test
    @DisplayName("three hundred seeded programs and every corpus seed satisfy evaluator invariants")
    void seededProgramsNeverThrow() {
        final SplittableRandom random = new SplittableRandom(42L);
        for (int sequence = 0; sequence < 300; sequence++) {
            final byte[] program = new byte[random.nextInt(101)];
            random.nextBytes(program);
            runProgram(program);
        }

        assertAll(
                () -> assertThat(runProgram(EMPTY_SEED)).isInstanceOf(EvaluationResult.Completed.class),
                () -> assertThat(runProgram(STEP_LIMIT_SEED))
                        .isInstanceOfSatisfying(EvaluationResult.Aborted.class, aborted ->
                                assertThat(aborted.intercepted()).isFalse()),
                () -> assertThat(runProgram(SWALLOW_SEED))
                        .isInstanceOfSatisfying(EvaluationResult.Aborted.class, aborted ->
                                assertThat(aborted.intercepted()).isTrue()));
    }

    /**
     * Decodes and evaluates one bounded operation program, then checks every outcome invariant.
     *
     * @param program configuration bytes followed by at most 200 operations
     * @return the checked evaluator result
     */
    @NotNull
    private static EvaluationResult<String> runProgram(@NotNull final byte[] program) {
        final long maxSteps = unsigned(program, 0, 10) % 201L;
        final int maxDepth = unsigned(program, 1, 9) % 20 + 1;
        final long maxAllocation = unsigned(program, 2, 10) % 201L;
        final long maxOutput = unsigned(program, 3, 10) % 201L;
        final ExecutionLimits limits = ExecutionLimits.DEFAULTS
                .withMaxSteps(maxSteps)
                .withMaxCallDepth(maxDepth)
                .withMaxAllocationUnits(maxAllocation)
                .withMaxOutputChars(maxOutput);
        final AtomicReference<ExecutionContext> observed = new AtomicReference<>();
        final AtomicBoolean threw = new AtomicBoolean();
        final AtomicBoolean swallowed = new AtomicBoolean();
        final EvaluationResult<String> result;
        try (Evaluator evaluator = Evaluator.builder().limits(limits).callerThread().build()) {
            result = evaluator.run(context -> {
                observed.set(context);
                final int end = Math.min(program.length, 204);
                for (int index = 4; index < end; index++) {
                    final int encoded = Byte.toUnsignedInt(program[index]);
                    final int operation = encoded & 7;
                    final int amount = encoded >>> 3;
                    switch (operation) {
                        case 0 -> context.step();
                        case 1 -> context.step(amount);
                        case 2 -> context.enterCall(new GuestCallSite("f", null));
                        case 3 -> {
                            if (context.depth() > 0) {
                                context.exitCall();
                            }
                        }
                        case 4 -> context.allocate(amount);
                        case 5 -> context.output(amount);
                        case 6 -> {
                            threw.set(true);
                            throw new IllegalStateException("program failure");
                        }
                        case 7 -> {
                            try {
                                context.step(Long.MAX_VALUE);
                            } catch (final EvaluationAbort ignored) {
                                swallowed.set(true);
                                return "swallowed";
                            }
                            throw new AssertionError("finite step limit accepted Long.MAX_VALUE");
                        }
                        default -> throw new AssertionError("unreachable operation: " + operation);
                    }
                }
                return "returned";
            });
        }

        final ExecutionContext context = observed.get();
        assertThat(context).isNotNull();
        assertThat(result).isNotInstanceOf(EvaluationResult.Unresponsive.class);
        if (result instanceof final EvaluationResult.Completed<?> completed) {
            assertAll(
                    () -> assertThat(context.abort()).isNull(),
                    () -> assertThat(swallowed).isFalse(),
                    () -> assertThat(threw).isFalse(),
                    () -> assertThat(completed.diagnostics()).isEmpty(),
                    () -> assertThat(completed.valueOrThrow()).isEqualTo("returned"));
        } else if (result instanceof final EvaluationResult.Aborted<?> aborted) {
            assertAll(
                    () -> assertThat(aborted.abort()).isSameAs(context.abort()),
                    () -> assertThat(aborted.intercepted()).isEqualTo(swallowed.get()),
                    () -> assertThat(aborted.diagnostics()).hasSize(swallowed.get() ? 2 : 1),
                    () -> assertThatThrownBy(aborted::valueOrThrow)
                            .isInstanceOf(EvaluationFailedException.class));
        } else {
            final EvaluationResult.Failed<?> failed = (EvaluationResult.Failed<?>) result;
            assertAll(
                    () -> assertThat(context.abort()).isNull(),
                    () -> assertThat(threw).isTrue(),
                    () -> assertThat(swallowed).isFalse(),
                    () -> assertThat(failed.failure()).isInstanceOf(IllegalStateException.class),
                    () -> assertThat(failed.diagnostics()).hasSize(1),
                    () -> assertThatThrownBy(failed::valueOrThrow)
                            .isInstanceOf(EvaluationFailedException.class));
        }
        return result;
    }

    /**
     * Reads one unsigned configuration byte with a deterministic fallback for short seeds.
     *
     * @param bytes encoded program
     * @param index configuration-byte index
     * @param fallback value used when the byte is absent
     * @return an unsigned value in {@code [0, 255]} or the supplied fallback
     */
    private static int unsigned(@NotNull final byte[] bytes, final int index, final int fallback) {
        return index < bytes.length ? Byte.toUnsignedInt(bytes[index]) : fallback;
    }
}
