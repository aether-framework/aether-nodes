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

package de.splatgames.aether.nodes.testkit.fuzz;

import de.splatgames.aether.nodes.testkit.generate.EditGenerator;
import de.splatgames.aether.nodes.testkit.generate.FragmentVocabulary;
import de.splatgames.aether.nodes.testkit.invariant.IncrementalCase;
import de.splatgames.aether.nodes.testkit.invariant.Invariant;
import de.splatgames.aether.nodes.testkit.invariant.InvariantViolation;
import de.splatgames.aether.nodes.testkit.invariant.Invariants;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies invariant orchestration, failure conversion and UTF-16 capping.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class FuzzChecksTest {

    @Test
    @DisplayName("runs invariants in order and stops at the first violation")
    void runsInOrderAndShortCircuits() {
        final List<String> calls = new ArrayList<>();
        final InvariantViolation failure = new InvariantViolation("second", "failed", "input");
        final List<Invariant<String>> invariants = List.of(
                input -> calls.add("first"),
                input -> {
                    calls.add("second");
                    throw failure;
                },
                input -> calls.add("third"));

        assertThatThrownBy(() -> FuzzChecks.check("input", invariants)).isSameAs(failure);
        assertThat(calls).containsExactly("first", "second");
    }

    @Test
    @DisplayName("validates every invariant element before running the first")
    void validatesElementsBeforeExecution() {
        final List<String> calls = new ArrayList<>();
        final Invariant<String> first = input -> calls.add(input);
        final List<Invariant<String>> invariants = Arrays.asList(first, null);

        assertThatNullPointerException()
                .isThrownBy(() -> FuzzChecks.check("input", invariants))
                .withMessage("invariants[1]");
        assertThat(calls).isEmpty();
    }

    @Test
    @DisplayName("wraps checked exceptions with index, seed and cause")
    void wrapsCheckedException() {
        final IOException failure = new IOException("boom");
        final Invariant<String> invariant = input -> {
            throw failure;
        };

        final InvariantViolation violation = org.assertj.core.api.Assertions.catchThrowableOfType(
                InvariantViolation.class,
                () -> FuzzChecks.check("input", List.of(invariant), 42L));

        assertAll(
                () -> assertThat(violation.invariant()).isEqualTo("invariants[0]"),
                () -> assertThat(violation.detail()).isEqualTo("threw java.io.IOException: boom"),
                () -> assertThat(violation.seed()).isEqualTo(42L),
                () -> assertThat(violation.getCause()).isSameAs(failure));
    }

    @Test
    @DisplayName("wraps assertion failures with index, escaped detail, seed and cause")
    void wrapsAssertionFailure() {
        final AssertionError failure = new AssertionError("assertion\rfailed");
        final Invariant<String> invariant = input -> {
            throw failure;
        };

        final InvariantViolation violation = org.assertj.core.api.Assertions.catchThrowableOfType(
                InvariantViolation.class,
                () -> FuzzChecks.check("input", List.of(invariant), 42L));

        assertAll(
                () -> assertThat(violation.invariant()).isEqualTo("invariants[0]"),
                () -> assertThat(violation.detail())
                        .isEqualTo("threw java.lang.AssertionError: assertion\\rfailed"),
                () -> assertThat(violation.seed()).isEqualTo(42L),
                () -> assertThat(violation.getCause()).isSameAs(failure));
    }

    @Test
    @DisplayName("accepts an empty invariant list")
    void acceptsEmptyInvariantList() {
        assertThatCode(() -> FuzzChecks.check("input", List.of())).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("converts stack overflow into a bounded invariant violation")
    void convertsStackOverflow() {
        final Invariant<String> invariant = FuzzChecksTest::overflow;

        final InvariantViolation violation = org.assertj.core.api.Assertions.catchThrowableOfType(
                InvariantViolation.class,
                () -> FuzzChecks.check("input", List.of(invariant)));

        assertThat(violation.invariant()).isEqualTo("invariants[0]");
        assertThat(violation.detail()).isEqualTo("stack overflow");
        assertThat(violation.getCause()).isInstanceOf(StackOverflowError.class);
    }

    @Test
    @DisplayName("preserves a case seed already present on a violation")
    void preservesExistingSeed() {
        final InvariantViolation failure = new InvariantViolation("case", "failed", "input", 7L, null);
        final Invariant<String> invariant = input -> {
            throw failure;
        };

        assertThatThrownBy(() -> FuzzChecks.check("input", List.of(invariant), 42L)).isSameAs(failure);
    }

    @Test
    @DisplayName("reports the outer rerun seed alongside a generated case seed")
    void reportsOuterRerunSeedAlongsideCaseSeed() {
        final long generatorSeed = 42L;
        final String before = "let x = 1;\r\ny = x + 2;\r\n";
        final FragmentVocabulary vocabulary = FragmentVocabulary.of(List.of("+", "let", "x"));
        final IncrementalCase testCase = EditGenerator.of(vocabulary, generatorSeed).cases(before, 1)
                .findFirst().orElseThrow();
        final Invariant<IncrementalCase> invariant = Invariants.incrementalEqualsFull(
                String::valueOf, (base, current) -> base, String::valueOf);

        final InvariantViolation violation = org.assertj.core.api.Assertions.catchThrowableOfType(
                InvariantViolation.class,
                () -> FuzzChecks.check(testCase.after(), List.of(input -> invariant.check(testCase)), generatorSeed));

        assertAll(
                () -> assertThat(violation.seed()).isEqualTo(testCase.seed()),
                () -> assertThat(violation.getMessage()).contains("case seed: " + testCase.seed()
                        + " (reproduces the edit with a fresh EditGenerator draw)\n"
                        + "rerun seed: 42 (rerun with -Daether.seed=42 or AETHER_SEED=42)"));
    }

    @Test
    @DisplayName("restores caller interruption while converting a timeout invariant interruption")
    void restoresCallerInterruption() {
        final CountDownLatch release = new CountDownLatch(1);
        final Invariant<String> invariant = Invariants.terminatesWithin(Duration.ofSeconds(1), input -> {
            try {
                if (!release.await(60, TimeUnit.SECONDS)) {
                    throw new AssertionError("interrupted invariant worker did not leave its bounded wait");
                }
            } catch (final InterruptedException ignored) {
                Thread.currentThread().interrupt();
            }
            return input.length();
        });

        Thread.currentThread().interrupt();
        try {
            final InvariantViolation violation = org.assertj.core.api.Assertions.catchThrowableOfType(
                    InvariantViolation.class, () -> FuzzChecks.check("input", List.of(invariant)));

            assertAll(
                    () -> assertThat(violation.detail()).isEqualTo("threw java.lang.InterruptedException: null"),
                    () -> assertThat(Thread.currentThread().isInterrupted()).isTrue());
        } finally {
            release.countDown();
            Thread.interrupted();
        }
    }

    @Test
    @DisplayName("attaches an outer seed without changing an unseeded run")
    void attachesSeedOnlyWhenSupplied() {
        final InvariantViolation failure = new InvariantViolation("case", "failed", "input");
        final Invariant<String> invariant = input -> {
            throw failure;
        };

        assertThatThrownBy(() -> FuzzChecks.check("input", List.of(invariant))).isSameAs(failure);
        final InvariantViolation seeded = org.assertj.core.api.Assertions.catchThrowableOfType(
                InvariantViolation.class,
                () -> FuzzChecks.check("input", List.of(invariant), 42L));
        assertThat(seeded).isNotSameAs(failure);
        assertThat(seeded.seed()).isEqualTo(42L);
    }

    @Test
    @DisplayName("propagates errors other than assertion and stack overflow")
    void propagatesOtherErrors() {
        final OutOfMemoryError failure = new OutOfMemoryError("constructed");
        final Invariant<String> invariant = input -> {
            throw failure;
        };

        assertThatThrownBy(() -> FuzzChecks.check("input", List.of(invariant))).isSameAs(failure);
    }

    @Test
    @DisplayName("caps before a surrogate pair and preserves an already short instance")
    void capsWithoutSplittingPair() {
        final String shortInput = new String("abc");

        assertThat(FuzzChecks.cap("a😀", 2)).isEqualTo("a");
        assertThat(FuzzChecks.cap(shortInput, shortInput.length())).isSameAs(shortInput);
        assertThat(FuzzChecks.cap("", 0)).isEmpty();
    }

    @Test
    @DisplayName("validates cap and check arguments")
    void validatesArguments() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> FuzzChecks.cap("x", -1))
                .withMessage("maxLength must be non-negative: -1");
        assertThatNullPointerException().isThrownBy(() -> FuzzChecks.cap(null, 0)).withMessage("input");
        assertThatNullPointerException()
                .isThrownBy(() -> FuzzChecks.check(null, List.of()))
                .withMessage("input");
        assertThatNullPointerException()
                .isThrownBy(() -> FuzzChecks.check("", null))
                .withMessage("invariants");
    }

    /**
     * Recurses until the fuzz boundary converts the resulting stack overflow.
     *
     * @param input unchanged input
     * @throws StackOverflowError always
     */
    @SuppressWarnings("InfiniteRecursion")
    private static void overflow(@NotNull final String input) {
        if (input.isEmpty()) {
            throw new AssertionError("non-empty test input required");
        }
        overflow(input);
    }
}
