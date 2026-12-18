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

import de.splatgames.aether.nodes.testkit.dump.DumpText;
import de.splatgames.aether.nodes.testkit.generate.Seed;
import de.splatgames.aether.nodes.testkit.internal.Utf16Boundaries;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;

import java.util.Objects;

/**
 * Reports a failed invariant with bounded input context and an optional reproduction seed.
 *
 * <p>The input itself is never retained. Construction captures its UTF-16 length and at most
 * {@value #EXCERPT_LENGTH} UTF-16 units, preserving a complete surrogate pair at the excerpt boundary. The excerpt is
 * escaped with {@link DumpText} so the message remains one deterministic printable report. An ordinary generator seed
 * is printed in decimal with both supported rerun mechanisms; an incremental case seed is labeled separately from the
 * generator-loop seed that reruns the complete test.
 *
 * <h2>Thread safety</h2>
 * Captured fields are immutable. Standard {@link Throwable} operations can still mutate the stack trace and suppressed
 * exceptions, so callers applying those operations must provide their own synchronization.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Invariant
 */
public final class InvariantViolation extends AssertionError {

    /**
     * Serialization version for the fixed assertion payload.
     */
    private static final long serialVersionUID = 1L;

    /**
     * Sentinel indicating that a failure was not produced by a seeded generator.
     */
    public static final long NO_SEED = Long.MIN_VALUE;

    /**
     * Maximum number of unescaped UTF-16 units captured from an input.
     */
    public static final int EXCERPT_LENGTH = 200;

    /**
     * Name of the property that failed.
     */
    @NotNull
    private final String invariant;

    /**
     * Property-specific failure detail.
     */
    @NotNull
    private final String detail;

    /**
     * Escaped bounded prefix of the checked input.
     */
    @NotNull
    private final String inputExcerpt;

    /**
     * Complete checked-input length in UTF-16 units.
     */
    private final int inputLength;

    /**
     * Reproduction seed or {@link #NO_SEED}.
     */
    private final long seed;

    /**
     * Outer generator seed used to rerun a case-producing loop, or {@link #NO_SEED}.
     */
    private final long rerunSeed;

    /**
     * Whether {@link #seed} regenerates one incremental edit rather than a complete generator loop.
     */
    private final boolean caseSeed;

    /**
     * Whether the stored excerpt omits input units.
     */
    private final boolean truncated;

    /**
     * Creates an unseeded invariant failure.
     *
     * @param invariant non-blank invariant name
     * @param detail property-specific detail, which may be empty
     * @param input checked input, captured only as length and bounded escaped prefix
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code invariant} is blank
     */
    public InvariantViolation(@NotNull final String invariant, @NotNull final String detail,
                              @NotNull final CharSequence input) {
        this(invariant, detail, summarize(input), NO_SEED, NO_SEED, false, null);
    }

    /**
     * Creates an invariant failure with optional seed and original cause.
     *
     * @param invariant non-blank invariant name
     * @param detail property-specific detail, which may be empty
     * @param input checked input, captured only as length and bounded escaped prefix
     * @param seed reproduction seed, or {@link #NO_SEED} to omit it
     * @param cause original failure, or {@code null}
     * @throws NullPointerException if {@code invariant}, {@code detail} or {@code input} is {@code null}
     * @throws IllegalArgumentException if {@code invariant} is blank
     */
    public InvariantViolation(@NotNull final String invariant, @NotNull final String detail,
                              @NotNull final CharSequence input, final long seed, @Nullable final Throwable cause) {
        this(invariant, detail, summarize(input), seed, NO_SEED, false, cause);
    }

    /**
     * Creates a violation whose seed regenerates one incremental edit.
     *
     * <p>A caller that also knows the generator-loop seed adds it through {@link #withRerunSeed(long)}. The two values
     * are reported separately so a direct edit draw and a complete test-loop rerun are both reproducible.
     *
     * @param invariant non-blank invariant name
     * @param detail property-specific detail, which may be empty
     * @param input checked input, captured only as length and bounded escaped prefix
     * @param seed seed that regenerates the incremental edit
     * @return a new case-seeded violation
     * @throws NullPointerException if {@code invariant}, {@code detail} or {@code input} is {@code null}
     * @throws IllegalArgumentException if {@code invariant} is blank
     */
    @NotNull
    @Contract(value = "_, _, _, _ -> new", pure = true)
    static InvariantViolation caseSeed(@NotNull final String invariant, @NotNull final String detail,
                                       @NotNull final CharSequence input, final long seed) {
        return new InvariantViolation(invariant, detail, summarize(input), seed, NO_SEED, true, null);
    }

    /**
     * Creates a violation from an already captured input summary.
     *
     * @param invariant non-blank invariant name
     * @param detail non-null detail
     * @param input stored input summary
     * @param seed reproduction seed or absence sentinel
     * @param rerunSeed generator-loop rerun seed or absence sentinel
     * @param caseSeed whether {@code seed} regenerates one incremental edit
     * @param cause original failure, or {@code null}
     * @throws NullPointerException if a required value is {@code null}
     * @throws IllegalArgumentException if {@code invariant} is blank
     */
    private InvariantViolation(@NotNull final String invariant, @NotNull final String detail,
                               @NotNull final InputSummary input, final long seed, final long rerunSeed,
                               final boolean caseSeed, @Nullable final Throwable cause) {
        super(message(invariant, detail, input, seed, rerunSeed, caseSeed), cause);
        this.invariant = invariant;
        this.detail = detail;
        this.inputExcerpt = input.excerpt();
        this.inputLength = input.length();
        this.seed = seed;
        this.rerunSeed = rerunSeed;
        this.caseSeed = caseSeed;
        this.truncated = input.truncated;
    }

    /**
     * Returns the stable name of the failed property.
     *
     * @return the non-blank invariant name
     */
    @NotNull
    @Contract(pure = true)
    public String invariant() {
        return this.invariant;
    }

    /**
     * Returns the property-specific detail without message framing.
     *
     * @return the detail, which may be empty or contain line feeds
     */
    @NotNull
    @Contract(pure = true)
    public String detail() {
        return this.detail;
    }

    /**
     * Returns the escaped bounded input prefix.
     *
     * @return escaped text without surrounding quotes
     */
    @NotNull
    @Contract(pure = true)
    public String inputExcerpt() {
        return this.inputExcerpt;
    }

    /**
     * Returns the complete input length captured before truncation.
     *
     * @return the number of UTF-16 units in the checked input
     */
    @Contract(pure = true)
    public @Range(from = 0, to = Integer.MAX_VALUE) int inputLength() {
        return this.inputLength;
    }

    /**
     * Returns the reproduction seed or the absence sentinel.
     *
     * @return the seed, or {@link #NO_SEED} when the failure is unseeded
     */
    @Contract(pure = true)
    public long seed() {
        return this.seed;
    }

    /**
     * Reports whether a reproduction seed is present.
     *
     * @return {@code true} exactly when {@link #seed()} differs from {@link #NO_SEED}
     */
    @Contract(pure = true)
    public boolean hasSeed() {
        return this.seed != NO_SEED;
    }

    /**
     * Returns a copy carrying a replacement seed.
     *
     * <p>The invariant, detail, stored input summary, case-seed role, rerun seed, cause and stack trace are copied.
     * Suppressed exceptions are not copied. Passing {@link #NO_SEED} removes the primary seed line from the copied
     * message.
     *
     * @param seed replacement seed or {@link #NO_SEED}
     * @return a new violation with the original stack trace
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public InvariantViolation withSeed(final long seed) {
        final InputSummary input = new InputSummary(this.inputLength, this.inputExcerpt, this.truncated);
        final InvariantViolation copy = new InvariantViolation(
                this.invariant, this.detail, input, seed, this.rerunSeed, this.caseSeed, this.getCause());
        copy.setStackTrace(this.getStackTrace());
        return copy;
    }

    /**
     * Reports whether the seed regenerates one incremental edit rather than a complete test loop.
     *
     * @return {@code true} when {@link #seed()} is a case seed
     */
    @Contract(pure = true)
    public boolean hasCaseSeed() {
        return this.caseSeed;
    }

    /**
     * Returns a copy carrying a separate generator-loop rerun seed.
     *
     * <p>The primary seed remains available for reproducing a case directly. The added seed is rendered as a distinct
     * rerun instruction, so it can be supplied to {@value Seed#PROPERTY} or {@value Seed#ENVIRONMENT} without changing
     * which case a generator loop produces. Suppressed exceptions are not copied.
     *
     * @param rerunSeed generator-loop seed, or {@link #NO_SEED} to omit the rerun instruction
     * @return a new violation with the original stack trace
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public InvariantViolation withRerunSeed(final long rerunSeed) {
        final InputSummary input = new InputSummary(this.inputLength, this.inputExcerpt, this.truncated);
        final InvariantViolation copy = new InvariantViolation(
                this.invariant, this.detail, input, this.seed, rerunSeed, this.caseSeed, this.getCause());
        copy.setStackTrace(this.getStackTrace());
        return copy;
    }

    /**
     * Captures and escapes a bounded input prefix without retaining the source object.
     *
     * @param input checked input
     * @return immutable input summary
     * @throws NullPointerException if {@code input} is {@code null}
     */
    @NotNull
    private static InputSummary summarize(@NotNull final CharSequence input) {
        Objects.requireNonNull(input, "input");
        final int length = input.length();
        final int end = Utf16Boundaries.capEnd(input, EXCERPT_LENGTH);
        final String excerpt = DumpText.escape(input.subSequence(0, end));
        return new InputSummary(length, excerpt, end < length);
    }

    /**
     * Builds the exact multi-line assertion message while validating constructor arguments.
     *
     * @param invariant proposed invariant name
     * @param detail proposed detail
     * @param input captured input summary
     * @param seed reproduction seed or absence sentinel
     * @param rerunSeed generator-loop rerun seed or absence sentinel
     * @param caseSeed whether {@code seed} regenerates one edit
     * @return deterministic message without a trailing line feed
     * @throws NullPointerException if a required value is {@code null}
     * @throws IllegalArgumentException if {@code invariant} is blank
     */
    @NotNull
    private static String message(@NotNull final String invariant, @NotNull final String detail,
                                  @NotNull final InputSummary input, final long seed, final long rerunSeed,
                                  final boolean caseSeed) {
        Objects.requireNonNull(invariant, "invariant");
        Objects.requireNonNull(detail, "detail");
        Objects.requireNonNull(input, "input");
        if (invariant.isBlank()) {
            throw new IllegalArgumentException("invariant must not be blank");
        }
        final StringBuilder message = new StringBuilder("invariant ").append(invariant)
                .append(" violated\ninput: ").append(input.length()).append(" UTF-16 units: \"")
                .append(input.excerpt()).append('"');
        if (input.truncated()) {
            message.append(" (first ").append(EXCERPT_LENGTH).append(" shown)");
        }
        if (seed != NO_SEED) {
            if (caseSeed) {
                message.append("\ncase seed: ").append(seed)
                        .append(" (reproduces the edit with a fresh EditGenerator draw)");
            } else {
                appendRerunSeed(message, "seed", seed);
            }
        }
        if (rerunSeed != NO_SEED) {
            appendRerunSeed(message, "rerun seed", rerunSeed);
        }
        if (!detail.isEmpty()) {
            message.append('\n').append(detail);
        }
        return message.toString();
    }

    /**
     * Appends one process-configuration seed and its exact rerun instruction.
     *
     * @param message message being assembled
     * @param label line label identifying the seed role
     * @param seed generator-loop seed
     */
    private static void appendRerunSeed(@NotNull final StringBuilder message, @NotNull final String label,
                                        final long seed) {
        message.append('\n').append(label).append(": ").append(seed)
                .append(" (rerun with -D").append(Seed.PROPERTY).append('=').append(seed)
                .append(" or ").append(Seed.ENVIRONMENT).append('=').append(seed).append(')');
    }

    /**
     * Holds only the bounded input state retained by a violation.
     *
     * @param length complete input length
     * @param excerpt escaped bounded prefix
     * @param truncated whether source units were omitted
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record InputSummary(int length, @NotNull String excerpt, boolean truncated) {

        /**
         * Validates the escaped excerpt.
         *
         * @throws NullPointerException if {@code excerpt} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        private InputSummary {
            Objects.requireNonNull(excerpt, "excerpt");
        }
    }
}
