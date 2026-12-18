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

package de.splatgames.aether.nodes.testkit.generate;

import de.splatgames.aether.nodes.testkit.invariant.IncrementalCase;
import de.splatgames.aether.nodes.testkit.invariant.InvariantViolation;
import de.splatgames.aether.nodes.testkit.internal.SplitMix64;
import de.splatgames.aether.nodes.testkit.internal.Utf16Boundaries;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;

import java.util.List;
import java.util.Objects;
import java.util.Spliterator;
import java.util.Spliterators;
import java.util.function.Consumer;
import java.util.stream.Stream;
import java.util.stream.StreamSupport;

/**
 * Generates reproducible insertions, deletions and replacements over UTF-16 text.
 *
 * <p>The operation mix is 40 percent fragment insertion, 25 percent deletion of one through sixteen UTF-16 units,
 * 20 percent fragment replacement, 10 percent insertion of one input code point and 5 percent line-break editing.
 * Empty input converts operations needing an existing unit to fragment insertion without another random draw.
 * Endpoints never split a surrogate pair. By default any operation may place an endpoint between the carriage return
 * and line feed of an existing CRLF; {@link #splitLineBreaks(boolean)} can disable every CRLF-splitting endpoint.
 *
 * <!-- @formatter:off -->
 * {@snippet lang=java id=seededEdits :
 * final FragmentVocabulary vocabulary = FragmentVocabulary.of(List.of("+", "let", "x"));
 * final long seed = Seed.forTest("PropertySnippets.seededEdits");
 * final Invariant<IncrementalCase> invariant = Invariants.incrementalEqualsFull(
 *         DumpSnippets::parseTiny,
 *         (tree, testCase) -> DumpSnippets.parseTiny(testCase.after()),
 *         result -> Dumps.tree(Objects.requireNonNull(result.value(), "tree")));
 * try (Stream<IncrementalCase> cases = EditGenerator.of(vocabulary, seed).cases("a + ?", 8)) {
 *     cases.forEach(testCase -> FuzzChecks.check(
 *             testCase.after(),
 *             List.of(input -> invariant.check(testCase)),
 *             seed));
 * }
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Reproduction and compatibility</h2>
 * The draw order and SplitMix64 transition are compatibility contracts. A case emitted by {@link #cases(String, int)}
 * carries a seed that reproduces its edit through a fresh generator and one {@link #next(String)} call with the same
 * line-break setting.
 *
 * <h2>Performance and thread safety</h2>
 * A normal draw is constant-time plus replacement allocation. A CRLF-split draw scans the input once; a case stream
 * computes its CRLF table once. The generator is mutable and confined to one thread. Its case stream is ordered,
 * sequential and unsplittable even when {@link Stream#parallel()} is requested.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see GeneratedEdit
 * @see IncrementalCase
 */
public final class EditGenerator {

    /**
     * Maximum number of cases represented by one lazy stream.
     */
    public static final int MAX_CASES = 1_000_000;

    /**
     * Immutable sorted fragment vocabulary.
     */
    @NotNull
    private final FragmentVocabulary vocabulary;

    /**
     * Mutable compatibility random stream.
     */
    @NotNull
    private final SplitMix64 random;

    /**
     * Whether generated edit endpoints may fall between CR and LF.
     */
    private boolean splitLineBreaks;

    /**
     * Creates one generator before its first draw.
     *
     * @param vocabulary non-empty fragment vocabulary
     * @param seed initial SplitMix64 state
     */
    private EditGenerator(@NotNull final FragmentVocabulary vocabulary, final long seed) {
        this.vocabulary = vocabulary;
        this.random = SplitMix64.of(seed);
        this.splitLineBreaks = true;
    }

    /**
     * Creates a generator at a reproducible initial state.
     *
     * @param vocabulary fragments used by insertions and replacements
     * @param seed initial generator state
     * @return a new mutable generator with CRLF splitting enabled
     * @throws NullPointerException if {@code vocabulary} is {@code null}
     * @throws IllegalArgumentException if {@code vocabulary} is empty
     */
    @NotNull
    @Contract(value = "_, _ -> new", pure = true)
    public static EditGenerator of(@NotNull final FragmentVocabulary vocabulary, final long seed) {
        Objects.requireNonNull(vocabulary, "vocabulary");
        if (vocabulary.isEmpty()) {
            throw new IllegalArgumentException("vocabulary is empty");
        }
        return new EditGenerator(vocabulary, seed);
    }

    /**
     * Selects whether generated edit endpoints may fall inside an existing CRLF.
     *
     * <p>When enabled, every operation may use the boundary between carriage return and line feed. When disabled, every
     * operation adjusts both endpoints away from that boundary. The setting affects subsequent direct draws and is
     * captured by each case stream when it is created.
     *
     * @param allow whether line-break splitting is enabled
     * @return this generator
     */
    @NotNull
    @Contract(value = "_ -> this", mutates = "this")
    public EditGenerator splitLineBreaks(final boolean allow) {
        this.splitLineBreaks = allow;
        return this;
    }

    /**
     * Draws the next edit for one text from the generator's continuing stream.
     *
     * @param text complete input text
     * @return a valid edit whose endpoints are within {@code text}
     * @throws NullPointerException if {@code text} is {@code null}
     */
    @NotNull
    @Contract(mutates = "this")
    public GeneratedEdit next(@NotNull final String text) {
        Objects.requireNonNull(text, "text");
        return draw(this.random, text, this.splitLineBreaks, null);
    }

    /**
     * Returns a lazy ordered stream of independently reproducible cases.
     *
     * <p>Creating the stream consumes no random value. Each consumed element advances this generator by one 64-bit
     * draw, uses that value as a fresh edit seed and remaps {@link Long#MIN_VALUE} to {@link Long#MAX_VALUE}.
     * Interleaving direct draws and stream consumption is legal and deterministic. The stream contains exactly
     * {@code count} cases.
     *
     * @param text original text shared by every case
     * @param count number of cases from 1 through {@value #MAX_CASES}
     * @return a lazy sequential unsplittable stream
     * @throws NullPointerException if {@code text} is {@code null}
     * @throws IllegalArgumentException if {@code count} is outside {@code 1..1000000}
     */
    @NotNull
    @Contract(mutates = "this")
    public Stream<IncrementalCase> cases(@NotNull final String text,
            @Range(from = 1, to = MAX_CASES) final int count) {
        Objects.requireNonNull(text, "text");
        if (count < 1 || count > MAX_CASES) {
            throw new IllegalArgumentException("count must be between 1 and " + MAX_CASES + ": " + count);
        }
        final boolean capturedSplit = this.splitLineBreaks;
        final int[] crlf = capturedSplit ? crlfOffsets(text) : new int[0];
        final Spliterator<IncrementalCase> spliterator =
                new CaseSpliterator(this, text, count, capturedSplit, crlf);
        return StreamSupport.stream(spliterator, false);
    }

    /**
     * Renders configuration and current random state without consuming a draw.
     *
     * @return bounded generator state
     */
    @Override
    @NotNull
    public String toString() {
        return "EditGenerator[fragments=" + this.vocabulary.size()
                + ", splitLineBreaks=" + this.splitLineBreaks + ", " + this.random + ']';
    }

    /**
     * Implements the frozen operation and draw order.
     *
     * @param random random stream used for this edit
     * @param text complete input text
     * @param split whether CRLF split insertion is enabled
     * @param knownCrlf precomputed CRLF offsets, or {@code null} for lazy direct-draw discovery
     * @return one valid generated edit
     */
    @NotNull
    private GeneratedEdit draw(@NotNull final SplitMix64 random, @NotNull final String text, final boolean split,
                               @Nullable final int[] knownCrlf) {
        final int length = text.length();
        Operation operation = operation(random.nextInt(100));
        if (length == 0 && (operation == Operation.DELETE
                || operation == Operation.REPLACE || operation == Operation.INSERT_CHAR)) {
            operation = Operation.INSERT;
        }
        return switch (operation) {
            case INSERT -> {
                final int position = boundary(random, text, split);
                final String fragment = fragment(random);
                yield new GeneratedEdit(position, position, fragment);
            }
            case DELETE -> {
                final int start = left(text, random.nextInt(length), split);
                final int rawEnd = Math.min(length, start + 1 + random.nextInt(16));
                final int end = right(text, rawEnd, split);
                yield new GeneratedEdit(start, end, "");
            }
            case REPLACE -> {
                final int start = left(text, random.nextInt(length), split);
                final int rawEnd = Math.min(length, start + 1 + random.nextInt(16));
                final int end = right(text, rawEnd, split);
                final String fragment = fragment(random);
                yield new GeneratedEdit(start, end, fragment);
            }
            case INSERT_CHAR -> {
                final int rawIndex = random.nextInt(length);
                final int index = Character.isLowSurrogate(text.charAt(rawIndex)) && rawIndex > 0
                        && Character.isHighSurrogate(text.charAt(rawIndex - 1)) ? rawIndex - 1 : rawIndex;
                final int characterEnd = Character.isHighSurrogate(text.charAt(index)) && index + 1 < length
                        && Character.isLowSurrogate(text.charAt(index + 1)) ? index + 2 : index + 1;
                final String character = text.substring(index, characterEnd);
                final int position = boundary(random, text, split);
                yield new GeneratedEdit(position, position, character);
            }
            case LINE_BREAK -> lineBreak(random, text, split, knownCrlf);
        };
    }

    /**
     * Draws a line-break insertion or an insertion inside an existing CRLF.
     *
     * @param random random stream
     * @param text complete input text
     * @param split whether CRLF split insertion is enabled
     * @param knownCrlf precomputed CRLF offsets, or {@code null}
     * @return line-break edit
     */
    @NotNull
    private GeneratedEdit lineBreak(@NotNull final SplitMix64 random, @NotNull final String text, final boolean split,
                                    @Nullable final int[] knownCrlf) {
        final int selected = random.nextInt(4);
        if (selected == 3 && split) {
            final int[] crlf = knownCrlf == null ? crlfOffsets(text) : knownCrlf;
            if (crlf.length > 0) {
                final int offset = crlf[random.nextInt(crlf.length)];
                final String fragment = fragment(random);
                return new GeneratedEdit(offset + 1, offset + 1, fragment);
            }
        }
        final String replacement = switch (selected == 3 ? 0 : selected) {
            case 0 -> "\n";
            case 1 -> "\r";
            case 2 -> "\r\n";
            default -> throw new AssertionError("unreachable line-break draw");
        };
        final int position = boundary(random, text, split);
        return new GeneratedEdit(position, position, replacement);
    }

    /**
     * Maps a percentage draw to the fixed operation bands.
     *
     * @param draw value from zero through 99
     * @return selected operation
     */
    @NotNull
    private static Operation operation(final int draw) {
        if (draw < 40) {
            return Operation.INSERT;
        }
        if (draw < 65) {
            return Operation.DELETE;
        }
        if (draw < 85) {
            return Operation.REPLACE;
        }
        if (draw < 95) {
            return Operation.INSERT_CHAR;
        }
        return Operation.LINE_BREAK;
    }

    /**
     * Draws one sorted vocabulary entry.
     *
     * @param random random stream
     * @return selected fragment
     */
    @NotNull
    private String fragment(@NotNull final SplitMix64 random) {
        final List<String> fragments = this.vocabulary.fragments();
        return fragments.get(random.nextInt(fragments.size()));
    }

    /**
     * Draws and adjusts one insertion boundary toward the left.
     *
     * @param random random stream
     * @param text complete input text
     * @param split whether CRLF splitting is allowed
     * @return safe boundary
     */
    private static int boundary(@NotNull final SplitMix64 random, @NotNull final String text, final boolean split) {
        return left(text, random.nextInt(text.length() + 1), split);
    }

    /**
     * Moves a forbidden boundary to the beginning of its pair.
     *
     * @param text complete input text
     * @param position proposed boundary
     * @param split whether CRLF splitting is allowed
     * @return adjusted boundary
     */
    private static int left(@NotNull final String text, final int position, final boolean split) {
        if (Utf16Boundaries.splitsSurrogatePair(text, position)) {
            return position - 1;
        }
        if (!split && Utf16Boundaries.splitsCrlf(text, position)) {
            return position - 1;
        }
        return position;
    }

    /**
     * Moves a forbidden boundary to the end of its pair.
     *
     * @param text complete input text
     * @param position proposed boundary
     * @param split whether CRLF splitting is allowed
     * @return adjusted boundary
     */
    private static int right(@NotNull final String text, final int position, final boolean split) {
        if (Utf16Boundaries.splitsSurrogatePair(text, position)) {
            return position + 1;
        }
        if (!split && Utf16Boundaries.splitsCrlf(text, position)) {
            return position + 1;
        }
        return position;
    }

    /**
     * Finds every carriage-return offset beginning a CRLF sequence.
     *
     * @param text complete input text
     * @return ascending offsets
     */
    @NotNull
    private static int[] crlfOffsets(@NotNull final String text) {
        int count = 0;
        for (int index = 0; index + 1 < text.length(); index++) {
            if (text.charAt(index) == '\r' && text.charAt(index + 1) == '\n') {
                count++;
                index++;
            }
        }
        final int[] offsets = new int[count];
        int output = 0;
        for (int index = 0; index + 1 < text.length(); index++) {
            if (text.charAt(index) == '\r' && text.charAt(index + 1) == '\n') {
                offsets[output] = index;
                output++;
                index++;
            }
        }
        return offsets;
    }

    /**
     * Distinguishes the fixed edit-mix bands.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private enum Operation {

        /**
         * Insert one vocabulary fragment.
         */
        INSERT,

        /**
         * Delete one bounded non-empty range.
         */
        DELETE,

        /**
         * Replace one bounded non-empty range with a fragment.
         */
        REPLACE,

        /**
         * Insert one code point or unpaired surrogate from the input.
         */
        INSERT_CHAR,

        /**
         * Insert a line break or split one existing CRLF.
         */
        LINE_BREAK
    }

    /**
     * Produces lazy cases without permitting parallel splitting.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class CaseSpliterator extends Spliterators.AbstractSpliterator<IncrementalCase> {

        /**
         * Generator whose main random stream supplies per-case seeds.
         */
        @NotNull
        private final EditGenerator generator;

        /**
         * Original text shared by every case.
         */
        @NotNull
        private final String text;

        /**
         * Captured line-break setting.
         */
        private final boolean split;

        /**
         * CRLF offsets computed once for the shared text.
         */
        @NotNull
        private final int[] crlf;

        /**
         * Number of cases already emitted.
         */
        private int emitted;

        /**
         * Total number of cases promised.
         */
        private final int count;

        /**
         * Creates one finite unsplittable source.
         *
         * @param generator owning generator
         * @param text shared original text
         * @param count exact case count
         * @param split captured line-break setting
         * @param crlf precomputed CRLF offsets
         */
        private CaseSpliterator(@NotNull final EditGenerator generator, @NotNull final String text, final int count,
                                final boolean split, @NotNull final int[] crlf) {
            super(count, Spliterator.ORDERED | Spliterator.SIZED | Spliterator.NONNULL | Spliterator.IMMUTABLE);
            this.generator = generator;
            this.text = text;
            this.count = count;
            this.split = split;
            this.crlf = crlf;
        }

        /**
         * Emits one independently seeded edit when capacity remains.
         *
         * @param action consumer receiving the next case
         * @return {@code true} when a case was emitted
         * @throws NullPointerException if {@code action} is {@code null}
         */
        @Override
        public boolean tryAdvance(@NotNull final Consumer<? super IncrementalCase> action) {
            Objects.requireNonNull(action, "action");
            if (this.emitted >= this.count) {
                return false;
            }
            final long drawnSeed = this.generator.random.nextLong();
            final long caseSeed = drawnSeed == InvariantViolation.NO_SEED ? Long.MAX_VALUE : drawnSeed;
            final GeneratedEdit edit = this.generator.draw(
                    SplitMix64.of(caseSeed), this.text, this.split, this.crlf);
            action.accept(new IncrementalCase(this.text, edit, caseSeed));
            this.emitted++;
            return true;
        }

        /**
         * Returns the exact number of cases not yet emitted.
         *
         * @return remaining case count
         */
        @Override
        public long estimateSize() {
            return (long) this.count - this.emitted;
        }

        /**
         * Refuses splitting so all case-seed draws remain on one ordered stream.
         *
         * @return always {@code null}
         */
        @Override
        @Nullable
        public Spliterator<IncrementalCase> trySplit() {
            return null;
        }
    }
}
