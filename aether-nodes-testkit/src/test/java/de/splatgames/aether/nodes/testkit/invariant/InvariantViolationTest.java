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

package de.splatgames.aether.nodes.testkit.invariant;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies bounded invariant failure reports and seed copying.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class InvariantViolationTest {

    @Test
    @DisplayName("renders the exact unseeded escaped message")
    void rendersUnseededMessage() {
        final InvariantViolation violation = new InvariantViolation("lossless", "detail", "a\nb");

        assertAll(
                () -> assertThat(violation.getMessage()).isEqualTo(
                        "invariant lossless violated\ninput: 3 UTF-16 units: \"a\\nb\"\ndetail"),
                () -> assertThat(violation.invariant()).isEqualTo("lossless"),
                () -> assertThat(violation.detail()).isEqualTo("detail"),
                () -> assertThat(violation.inputExcerpt()).isEqualTo("a\\nb"),
                () -> assertThat(violation.inputLength()).isEqualTo(3),
                () -> assertThat(violation.seed()).isEqualTo(Long.MIN_VALUE),
                () -> assertThat(violation.hasSeed()).isFalse());
    }

    @Test
    @DisplayName("renders a decimal seed with both rerun mechanisms")
    void rendersSeed() {
        final InvariantViolation violation = new InvariantViolation("total", "", "x", 42L, null);

        assertThat(violation.getMessage()).isEqualTo("""
                invariant total violated
                input: 1 UTF-16 units: "x"
                seed: 42 (rerun with -Daether.seed=42 or AETHER_SEED=42)""");
        assertThat(violation.hasSeed()).isTrue();
    }

    @Test
    @DisplayName("empty detail omits its line")
    void emptyDetailIsOmitted() {
        final InvariantViolation violation = new InvariantViolation("total", "", "");

        assertThat(violation.getMessage())
                .isEqualTo("invariant total violated\ninput: 0 UTF-16 units: \"\"");
    }

    @Test
    @DisplayName("truncation backs up before a surrogate pair")
    void truncationPreservesPairBoundary() {
        final String input = "a".repeat(199) + "😀";
        final InvariantViolation violation = new InvariantViolation("lossless", "", input);

        assertAll(
                () -> assertThat(violation.inputLength()).isEqualTo(201),
                () -> assertThat(violation.inputExcerpt()).hasSize(199),
                () -> assertThat(violation.getMessage()).contains("(first 200 shown)"));
    }

    @Test
    @DisplayName("withSeed preserves stack trace and cause but not suppressed exceptions")
    void withSeedPreservesFailureState() {
        final IllegalStateException cause = new IllegalStateException("boom");
        final InvariantViolation original = new InvariantViolation("total", "detail", "input",
                InvariantViolation.NO_SEED, cause);
        final StackTraceElement[] trace = {
                new StackTraceElement("Example", "check", "Example.java", 7)
        };
        original.setStackTrace(trace);
        original.addSuppressed(new IllegalArgumentException("suppressed"));

        final InvariantViolation copied = original.withSeed(9L);

        assertAll(
                () -> assertThat(copied).isNotSameAs(original),
                () -> assertThat(copied.getCause()).isSameAs(cause),
                () -> assertThat(copied.getStackTrace()).containsExactly(trace),
                () -> assertThat(copied.getSuppressed()).isEmpty(),
                () -> assertThat(copied.seed()).isEqualTo(9L));
    }

    @Test
    @DisplayName("reserved seed removes the seed line from a copy")
    void reservedSeedRemovesSeed() {
        final InvariantViolation original = new InvariantViolation("total", "", "x", 4L, null);

        final InvariantViolation copied = original.withSeed(InvariantViolation.NO_SEED);

        assertThat(copied.hasSeed()).isFalse();
        assertThat(copied.getMessage()).doesNotContain("seed:");
        assertThat(InvariantViolation.NO_SEED).isEqualTo(Long.MIN_VALUE);
    }

    @Test
    @DisplayName("rejects blank invariant names")
    void rejectsBlankInvariant() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new InvariantViolation(" ", "detail", "input"))
                .withMessage("invariant must not be blank");
    }

    @Test
    @DisplayName("rejects null required constructor values")
    void rejectsNulls() {
        assertThatNullPointerException()
                .isThrownBy(() -> new InvariantViolation(null, "detail", "input"))
                .withMessage("invariant");
        assertThatNullPointerException()
                .isThrownBy(() -> new InvariantViolation("name", null, "input"))
                .withMessage("detail");
        assertThatNullPointerException()
                .isThrownBy(() -> new InvariantViolation("name", "detail", null))
                .withMessage("input");
    }
}
