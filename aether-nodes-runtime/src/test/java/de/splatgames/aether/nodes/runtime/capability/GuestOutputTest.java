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

package de.splatgames.aether.nodes.runtime.capability;

import de.splatgames.aether.nodes.runtime.ExecutionContext;
import de.splatgames.aether.nodes.runtime.ExecutionLimits;
import de.splatgames.aether.nodes.runtime.OutputLimitExceeded;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.UncheckedIOException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies output accounting, delivery and host-I/O conversion.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class GuestOutputTest {

    @Test
    @DisplayName("a write at the limit succeeds and the next write delivers nothing")
    void chargesBeforeDelivery() {
        final StringBuilder target = new StringBuilder();
        final GuestOutput output = GuestOutput.to(target);
        final ExecutionLimits limits = ExecutionLimits.DEFAULTS.withMaxOutputChars(10L);
        final ExecutionContext context = ExecutionContext.builder().limits(limits).build();

        output.write("0123456789", context);

        assertThatThrownBy(() -> output.write("x", context)).isInstanceOf(OutputLimitExceeded.class);
        assertAll(
                () -> assertThat(target).hasToString("0123456789"),
                () -> assertThat(context.outputCharsUsed()).isEqualTo(10L));
    }

    @Test
    @DisplayName("output accounting counts UTF-16 units")
    void countsUtf16Units() {
        final StringBuilder target = new StringBuilder();
        final ExecutionLimits limits = ExecutionLimits.DEFAULTS.withMaxOutputChars(2L);
        final ExecutionContext context = ExecutionContext.builder().limits(limits).build();

        GuestOutput.to(target).write("😀", context);

        assertAll(
                () -> assertThat(target).hasToString("😀"),
                () -> assertThat(context.outputCharsUsed()).isEqualTo(2L));
    }

    @Test
    @DisplayName("discarded output remains subject to the output limit")
    void discardingStillCharges() {
        final ExecutionLimits limits = ExecutionLimits.DEFAULTS.withMaxOutputChars(3L);
        final ExecutionContext context = ExecutionContext.builder().limits(limits).build();

        assertThatThrownBy(() -> GuestOutput.discarding().write("abcd", context))
                .isInstanceOf(OutputLimitExceeded.class);
        assertThat(context.outputCharsUsed()).isZero();
    }

    @Test
    @DisplayName("appendable I/O failure becomes an unchecked I/O exception after the charge")
    void convertsAppendableFailure() {
        final ExecutionContext context = ExecutionContext.builder().build();
        final GuestOutput output = GuestOutput.to(new FailingAppendable());

        assertThatThrownBy(() -> output.write("abc", context))
                .isInstanceOf(UncheckedIOException.class)
                .hasMessage("guest output could not be written")
                .cause().isInstanceOf(IOException.class).hasMessage("disk full");
        assertThat(context.outputCharsUsed()).isEqualTo(3L);
    }

    @Test
    @DisplayName("a poisoned context rethrows its sticky abort before delivering even empty text")
    void poisonedContextDeliversNothing() {
        final StringBuilder target = new StringBuilder();
        final ExecutionLimits limits = ExecutionLimits.DEFAULTS.withMaxOutputChars(0L);
        final ExecutionContext context = ExecutionContext.builder().limits(limits).build();
        final OutputLimitExceeded abort = catchThrowableOfType(OutputLimitExceeded.class, () -> context.output(1L));

        final OutputLimitExceeded repeated = catchThrowableOfType(
                OutputLimitExceeded.class, () -> GuestOutput.to(target).write("", context));

        assertAll(
                () -> assertThat(repeated).isSameAs(abort),
                () -> assertThat(target).isEmpty());
    }

    @Test
    @DisplayName("the appendable factory rejects null and reports only the target type")
    void appendableFactoryContract() {
        final GuestOutput output = GuestOutput.to(new StringBuilder("secret"));

        assertAll(
                () -> assertThatNullPointerException().isThrownBy(() -> GuestOutput.to(null))
                        .withMessage("target"),
                () -> assertThat(output.toString()).isEqualTo("GuestOutput.to(java.lang.StringBuilder)")
                        .doesNotContain("secret"),
                () -> assertThat(GuestOutput.discarding().toString()).isEqualTo("GuestOutput.discarding()"),
                () -> assertThat(GuestOutput.discarding()).isSameAs(GuestOutput.discarding()));
    }

    @Test
    @DisplayName("write rejects null arguments before charging or delivery")
    void writeRejectsNullArguments() {
        final ExecutionContext context = ExecutionContext.builder().build();
        final GuestOutput output = GuestOutput.discarding();

        assertAll(
                () -> assertThatNullPointerException().isThrownBy(() -> output.write(null, context))
                        .withMessage("text"),
                () -> assertThatNullPointerException().isThrownBy(() -> output.write("x", null))
                        .withMessage("context"),
                () -> assertThat(context.outputCharsUsed()).isZero());
    }

    /**
     * Appendable that deterministically reports one host I/O failure.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class FailingAppendable implements Appendable {

        /**
         * Rejects a character sequence.
         *
         * @param sequence the ignored sequence
         * @return never returns normally
         * @throws IOException always with the literal host failure
         */
        @NotNull
        @Override
        public Appendable append(@Nullable final CharSequence sequence) throws IOException {
            throw new IOException("disk full");
        }

        /**
         * Rejects a character-sequence range.
         *
         * @param sequence the ignored sequence
         * @param start the ignored start
         * @param end the ignored end
         * @return never returns normally
         * @throws IOException always with the literal host failure
         */
        @NotNull
        @Override
        public Appendable append(@Nullable final CharSequence sequence, final int start, final int end)
                throws IOException {
            throw new IOException("disk full");
        }

        /**
         * Rejects a character.
         *
         * @param value the ignored character
         * @return never returns normally
         * @throws IOException always with the literal host failure
         */
        @NotNull
        @Override
        public Appendable append(final char value) throws IOException {
            throw new IOException("disk full");
        }
    }
}
