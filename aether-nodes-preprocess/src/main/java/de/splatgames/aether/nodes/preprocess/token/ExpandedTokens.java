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

package de.splatgames.aether.nodes.preprocess.token;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.report.ErrorReported;
import de.splatgames.aether.nodes.kind.SyntaxKind;
import de.splatgames.aether.nodes.kind.Vocabulary;
import de.splatgames.aether.nodes.lex.TokenBuffer;
import de.splatgames.aether.nodes.lex.TokenFlags;
import de.splatgames.aether.nodes.lex.TokenInput;
import de.splatgames.aether.nodes.preprocess.PreprocessReport;
import de.splatgames.aether.nodes.preprocess.token.internal.Assembly;
import de.splatgames.aether.nodes.preprocess.token.internal.TokenOutput;
import de.splatgames.aether.nodes.source.SourceId;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.Span;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;
import java.util.Objects;

/**
 * Exposes immutable token-preprocessing output with public locations and authoritative spellings.
 *
 * <h2>Contract</h2>
 * The final row is always the configured EOF token. Token locations are live spans in {@link #sources()}, while token
 * spellings may come from a distinct root, definition, expansion, or synthetic unit in the same lineage. Lexer
 * diagnostics from root tokens that contributed to output are retained in root order by {@link #diagnostics()}.
 *
 * <p>Instances intentionally retain identity equality. They own one live source-map lineage and one run report rather
 * than representing a portable structural value.
 *
 * <h2>Thread safety</h2>
 * Instances are thread-safe. Their observable token state is immutable; lazy assembly caches are synchronized. The
 * source map may still be extended by callers, but referenced source units are immutable.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see TokenPreprocessor
 * @see TokenInput
 */
public final class ExpandedTokens implements TokenInput {

    /**
     * Token vocabulary.
     */
    @NotNull private final Vocabulary vocabulary;
    /**
     * Root source-map lineage.
     */
    @NotNull private final SourceMap sources;
    /**
     * Provenance-detail name for bounded summaries.
     */
    @NotNull private final String detail;
    /**
     * Kind ids including EOF.
     */
    @NotNull private final char[] kinds;
    /**
     * Public flags including EOF.
     */
    @NotNull private final byte[] flags;
    /**
     * Public location unit ids.
     */
    @NotNull private final int[] locationUnits;
    /**
     * Public location starts.
     */
    @NotNull private final int[] locationStarts;
    /**
     * Public location ends.
     */
    @NotNull private final int[] locationEnds;
    /**
     * Spelling unit ids.
     */
    @NotNull private final int[] spellingUnits;
    /**
     * Spelling starts.
     */
    @NotNull private final int[] spellingStarts;
    /**
     * Spelling ends.
     */
    @NotNull private final int[] spellingEnds;
    /**
     * Root lexer diagnostics in output order.
     */
    @NotNull private final List<Diagnostic> diagnostics;
    /**
     * Completed preprocessing report.
     */
    @NotNull private final PreprocessReport report;
    /**
     * Final immutable macro environment.
     */
    @NotNull private final MacroTable macros;
    /**
     * Lazily materialized shared assembly and separator-specific buffers.
     */
    @NotNull private final Assembly assembly;

    /**
     * Creates a public immutable view over one internal session output.
     *
     * @param output trimmed internal session output
     * @throws NullPointerException if {@code output} is {@code null}
     */
    ExpandedTokens(@NotNull final TokenOutput output) {
        Objects.requireNonNull(output, "output");
        this.vocabulary = output.vocabulary();
        this.sources = output.root().map();
        this.detail = output.detail().name();
        this.kinds = output.kinds();
        this.flags = output.flags();
        this.locationUnits = output.locationUnits();
        this.locationStarts = output.locationStarts();
        this.locationEnds = output.locationEnds();
        this.spellingUnits = output.spellingUnits();
        this.spellingStarts = output.spellingStarts();
        this.spellingEnds = output.spellingEnds();
        this.diagnostics = output.diagnostics();
        this.report = output.report();
        this.macros = output.macros();
        this.assembly = new Assembly(output);
    }

    /**
     * Returns the configured vocabulary.
     *
     * @return token vocabulary
     */
    @NotNull
    @Override
    @Contract(pure = true)
    public Vocabulary vocabulary() {
        return this.vocabulary;
    }

    /**
     * Returns the token count including EOF.
     *
     * @return positive token count
     */
    @Override
    @Contract(pure = true)
    public int size() {
        return this.kinds.length;
    }

    /**
     * Returns one token kind.
     *
     * @param index token index
     * @return vocabulary kind
     * @throws IndexOutOfBoundsException if {@code index} is invalid
     */
    @NotNull
    @Override
    @Contract(pure = true)
    public SyntaxKind kind(final int index) {
        Objects.checkIndex(index, this.kinds.length);
        return this.vocabulary.registry().kind(this.kinds[index]);
    }

    /**
     * Returns one registry-local kind id.
     *
     * @param index token index
     * @return kind id
     * @throws IndexOutOfBoundsException if {@code index} is invalid
     */
    @Override
    @Contract(pure = true)
    public int kindId(final int index) {
        Objects.checkIndex(index, this.kinds.length);
        return this.kinds[index];
    }

    /**
     * Returns one public token-flag combination.
     *
     * @param index token index
     * @return flags contained by {@link TokenFlags#ALL}
     * @throws IndexOutOfBoundsException if {@code index} is invalid
     */
    @Override
    @Contract(pure = true)
    public int flags(final int index) {
        Objects.checkIndex(index, this.flags.length);
        return this.flags[index] & 0xff & TokenFlags.ALL;
    }

    /**
     * Returns one public location unit id.
     *
     * @param index token index
     * @return non-negative source-unit id
     * @throws IndexOutOfBoundsException if {@code index} is invalid
     */
    @Override
    @Contract(pure = true)
    public int unitId(final int index) {
        Objects.checkIndex(index, this.locationUnits.length);
        return this.locationUnits[index];
    }

    /**
     * Returns one public location start.
     *
     * @param index token index
     * @return inclusive UTF-16 offset
     * @throws IndexOutOfBoundsException if {@code index} is invalid
     */
    @Override
    @Contract(pure = true)
    public int start(final int index) {
        Objects.checkIndex(index, this.locationStarts.length);
        return this.locationStarts[index];
    }

    /**
     * Returns one public location end.
     *
     * @param index token index
     * @return exclusive UTF-16 offset
     * @throws IndexOutOfBoundsException if {@code index} is invalid
     */
    @Override
    @Contract(pure = true)
    public int end(final int index) {
        Objects.checkIndex(index, this.locationEnds.length);
        return this.locationEnds[index];
    }

    /**
     * Reads one authoritative token spelling.
     *
     * @param index token index
     * @return exact spelling, empty for EOF
     * @throws IndexOutOfBoundsException if {@code index} is invalid
     * @throws IllegalStateException if a retained spelling unit is no longer live
     */
    @NotNull
    @Override
    @Contract(pure = true)
    public String text(final int index) {
        Objects.checkIndex(index, this.spellingUnits.length);
        final SourceUnit unit = this.sources.findUnit(SourceId.of(this.spellingUnits[index]));
        if (unit == null) {
            throw new IllegalStateException("token spelling unit is not live: #" + this.spellingUnits[index]);
        }
        return unit.text().slice(this.spellingStarts[index], this.spellingEnds[index]);
    }

    /**
     * Compares one authoritative spelling without allocating a substring.
     *
     * @param index token index
     * @param expected expected complete spelling
     * @return {@code true} when lengths and characters match
     * @throws NullPointerException if {@code expected} is {@code null}
     * @throws IndexOutOfBoundsException if {@code index} is invalid
     * @throws IllegalStateException if a retained spelling unit is no longer live
     */
    @Override
    @Contract(pure = true)
    public boolean textEquals(final int index, @NotNull final String expected) {
        Objects.requireNonNull(expected, "expected");
        Objects.checkIndex(index, this.spellingUnits.length);
        final int start = this.spellingStarts[index];
        final int end = this.spellingEnds[index];
        if (end - start != expected.length()) {
            return false;
        }
        final SourceUnit unit = this.sources.findUnit(SourceId.of(this.spellingUnits[index]));
        if (unit == null) {
            throw new IllegalStateException("token spelling unit is not live: #" + this.spellingUnits[index]);
        }
        return unit.text().regionEquals(start, expected);
    }

    /**
     * Reports that expansion output may span multiple source units and ranges.
     *
     * @return {@code false}
     */
    @Override
    @Contract(pure = true)
    public boolean isContiguous() {
        return false;
    }

    /**
     * Returns root lexer diagnostics attached to output rows.
     *
     * @return immutable diagnostics in root order
     */
    @NotNull
    @Override
    @Contract(pure = true)
    public @Unmodifiable List<Diagnostic> diagnostics() {
        return this.diagnostics;
    }

    /**
     * Returns one complete public token location.
     *
     * @param index token index
     * @return live source span
     * @throws IndexOutOfBoundsException if {@code index} is invalid
     */
    @NotNull
    @Contract(pure = true)
    public Span location(final int index) {
        Objects.checkIndex(index, this.locationUnits.length);
        return Span.of(this.locationUnits[index], this.locationStarts[index], this.locationEnds[index]);
    }

    /**
     * Returns the live source-map lineage retaining locations and spellings.
     *
     * @return source map
     */
    @NotNull
    @Contract(pure = true)
    public SourceMap sources() {
        return this.sources;
    }

    /**
     * Returns the completed resource-use and failure report.
     *
     * @return preprocessing report
     */
    @NotNull
    @Contract(pure = true)
    public PreprocessReport report() {
        return this.report;
    }

    /**
     * Returns the final immutable macro environment.
     *
     * @return macro table after the run
     */
    @NotNull
    @Contract(pure = true)
    public MacroTable macros() {
        return this.macros;
    }

    /**
     * Returns proof of the first effective preprocessing error.
     *
     * @return error proof, or {@code null} when no preprocessing error was reported
     */
    @Nullable
    @Contract(pure = true)
    public ErrorReported errorProof() {
        return this.report.errorProof();
    }

    /**
     * Materializes this output into a lossless token buffer using one fallback separator kind.
     *
     * <p>The first successful call creates one shared {@code PREPROCESSED_OUTPUT} source unit. Completed buffers are
     * cached by separator kind, so repeated calls return the same immutable value without relexing.
     *
     * @param separatorTrivia fallback trivia kind for gaps that cannot be reproduced by the configured lexer
     * @return lossless token buffer over the shared assembly unit
     * @throws NullPointerException if {@code separatorTrivia} is {@code null}
     * @throws IllegalArgumentException if {@code separatorTrivia} is foreign or is not a trivia token kind
     * @throws de.splatgames.aether.nodes.source.SourceLimitException if the source map rejects the assembly unit
     */
    @NotNull
    public synchronized TokenBuffer toTokenBuffer(@NotNull final SyntaxKind separatorTrivia) {
        return this.assembly.tokenBuffer(
                Objects.requireNonNull(separatorTrivia, "separatorTrivia"), Cancellation.NONE);
    }

    /**
     * Materializes this output with cooperative cancellation.
     *
     * <p>Cancellation is checked before completed caches are consulted and throughout proportional assembly work. A
     * cancelled attempt does not cache a partial token buffer.
     *
     * @param separatorTrivia fallback trivia kind for gaps that cannot be reproduced by the configured lexer
     * @param cancellation cancellation source for assembly and relexing
     * @return lossless token buffer over the shared assembly unit
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code separatorTrivia} is foreign or is not a trivia token kind
     * @throws de.splatgames.aether.nodes.source.SourceLimitException if the source map rejects the assembly unit
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    public synchronized TokenBuffer toTokenBuffer(@NotNull final SyntaxKind separatorTrivia,
            @NotNull final Cancellation cancellation) {
        return this.assembly.tokenBuffer(
                Objects.requireNonNull(separatorTrivia, "separatorTrivia"),
                Objects.requireNonNull(cancellation, "cancellation"));
    }

    /**
     * Returns a bounded count, detail, and exhaustion summary.
     *
     * @return stable bounded summary
     */
    @NotNull
    @Override
    public String toString() {
        return "ExpandedTokens[" + (this.kinds.length - 1) + " tokens, " + this.detail
                + ", budgetExhausted=" + this.report.budgetExhausted() + ']';
    }
}
