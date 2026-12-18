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

package de.splatgames.aether.nodes.preprocess.token.internal;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.kind.SyntaxKind;
import de.splatgames.aether.nodes.lex.TokenBuffer;
import de.splatgames.aether.nodes.lex.TokenFlags;
import de.splatgames.aether.nodes.lex.Tokenizer;
import de.splatgames.aether.nodes.source.ExpansionBuilder;
import de.splatgames.aether.nodes.source.ExpansionKind;
import de.splatgames.aether.nodes.source.ExpansionLayout;
import de.splatgames.aether.nodes.source.SegmentRole;
import de.splatgames.aether.nodes.source.SourceId;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.Span;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.HashMap;
import java.util.Map;
import java.util.Objects;

/**
 * Lazily materializes expanded rows into one preprocessed source unit and lossless token buffers.
 *
 * <p>The assembly unit is independent of the requested separator kind and is therefore built at most once. Relexing is
 * performed once for each completed separator-specific buffer so original trivia in preserved gaps can be retained;
 * invalid or non-trivia gaps receive one caller-selected trivia token instead. Inserted separators are anchored at the
 * preceding output location so diagnostics at their insertion point map to the preceding source token instead of the
 * root call-site start. Callers serialize access through {@code ExpandedTokens}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class Assembly {

    /**
     * Immutable preprocessing output backing this assembly.
     */
    @NotNull private final TokenOutput output;
    /**
     * Active source-map lineage retaining all locations and spellings.
     */
    @NotNull private final SourceMap sources;
    /**
     * Completed separator-specific buffers keyed by registry-local kind id.
     */
    @NotNull private final Map<Integer, TokenBuffer> buffers = new HashMap<>();
    /**
     * Completed shared assembly unit and token extents, or {@code null}.
     */
    @Nullable private Materialized materialized;

    /**
     * Creates an unmaterialized assembly plan.
     *
     * @param output immutable token output
     * @throws NullPointerException if {@code output} is {@code null}
     */
    public Assembly(@NotNull final TokenOutput output) {
        this.output = Objects.requireNonNull(output, "output");
        this.sources = output.root().map();
    }

    /**
     * Returns a lossless token buffer using one fallback separator kind.
     *
     * <p>Cancellation is checked before consulting completed caches. A cancelled attempt never adds a token-buffer
     * cache entry. A successfully created assembly unit remains reusable if cancellation is observed only during later
     * relexing.
     *
     * @param separatorTrivia fallback trivia kind for a gap the lexer cannot reproduce as trivia
     * @param cancellation cancellation source for assembly and relexing
     * @return completed lossless token buffer over the shared assembly unit
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code separatorTrivia} is foreign or is not a trivia token kind
     * @throws de.splatgames.aether.nodes.source.SourceLimitException if the source map cannot register the
     * assembly unit
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    public TokenBuffer tokenBuffer(@NotNull final SyntaxKind separatorTrivia,
            @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(separatorTrivia, "separatorTrivia");
        Objects.requireNonNull(cancellation, "cancellation").checkCancelled();
        if (separatorTrivia.registry() != this.output.vocabulary().registry()
                || !separatorTrivia.isToken() || !separatorTrivia.isTrivia() || separatorTrivia.isEof()) {
            throw new IllegalArgumentException("separatorTrivia must be a trivia token kind of the output vocabulary");
        }
        final TokenBuffer cached = this.buffers.get(separatorTrivia.id());
        if (cached != null) {
            return cached;
        }
        Materialized assembly = this.materialized;
        if (assembly == null) {
            assembly = this.buildAssembly(cancellation);
            this.materialized = assembly;
        }
        final TokenBuffer result = this.buildBuffer(assembly, separatorTrivia, cancellation);
        this.buffers.put(separatorTrivia.id(), result);
        return result;
    }

    /**
     * Builds and registers the shared preprocessed-output unit.
     *
     * @param cancellation effective cancellation source
     * @return completed unit and significant-token extents
     * @throws de.splatgames.aether.nodes.source.SourceLimitException if source-map limits reject the unit
     */
    @NotNull
    private Materialized buildAssembly(@NotNull final Cancellation cancellation) {
        final SourceUnit root = this.output.root();
        final String name = "<preprocessed " + root.name() + '>';
        final ExpansionBuilder builder = this.sources
                .beginExpansion(root.span(), name, ExpansionKind.PREPROCESSED_OUTPUT)
                .unitName(name)
                .layout(ExpansionLayout.VIRTUAL)
                .detail(this.output.detail());
        final int count = this.output.kinds().length - 1;
        final int[] starts = new int[count];
        final int[] ends = new int[count];
        int operationsUntilPoll = 1_024;
        for (int index = 0; index < count; index++) {
            if (--operationsUntilPoll == 0) {
                cancellation.checkCancelled();
                operationsUntilPoll = 1_024;
            }
            final boolean contiguous = index > 0
                    && (this.output.assemblyFlags()[index] & OutputRecorder.ASSEMBLY_CONTIGUOUS) != 0;
            if (contiguous) {
                final int gap = this.output.locationStarts()[index] - this.output.locationEnds()[index - 1];
                starts[index] = builder.length() + gap;
                builder.appendCopied(Span.of(
                        this.output.locationUnits()[index], this.output.locationEnds()[index - 1],
                        this.output.locationEnds()[index]), SegmentRole.ARGUMENT);
                ends[index] = builder.length();
                continue;
            }
            if (index > 0) {
                final Span anchor = Span.empty(
                        SourceId.of(this.output.locationUnits()[index - 1]), this.output.locationEnds()[index - 1]);
                builder.appendSynthesized(
                        (this.output.flags()[index] & TokenFlags.PRECEDED_BY_NEWLINE) != 0 ? "\n" : " ",
                        anchor);
            }
            starts[index] = builder.length();
            final Span location = Span.of(
                    this.output.locationUnits()[index], this.output.locationStarts()[index],
                    this.output.locationEnds()[index]);
            if ((this.output.assemblyFlags()[index] & OutputRecorder.ASSEMBLY_ANCHORED) != 0) {
                final String text = this.spelling(index);
                builder.appendSynthesized(text, safeAnchor(location, text));
            } else {
                builder.appendCopied(location, SegmentRole.ARGUMENT);
            }
            ends[index] = builder.length();
        }
        cancellation.checkCancelled();
        return new Materialized(builder.finish(), starts, ends);
    }

    /**
     * Relexes assembly trivia and overlays authoritative significant token rows and diagnostics.
     *
     * @param assembly shared assembly unit and token extents
     * @param separatorTrivia fallback separator kind
     * @param cancellation effective cancellation source
     * @return completed lossless token buffer
     */
    @NotNull
    private TokenBuffer buildBuffer(@NotNull final Materialized assembly,
            @NotNull final SyntaxKind separatorTrivia,
            @NotNull final Cancellation cancellation) {
        final TokenBuffer relexed = Tokenizer.tokenize(
                assembly.unit, this.output.vocabulary(), this.output.lexer(),
                this.output.lexOptions().withCancellation(cancellation));
        final TokenBuffer.Builder builder = TokenBuffer.builder(assembly.unit, this.output.vocabulary());
        final int count = this.output.kinds().length - 1;
        int relexIndex = 0;
        int diagnosticIndex = 0;
        final CancellationPoller poller = new CancellationPoller(cancellation);
        for (int index = 0; index < count; index++) {
            poller.operation();
            final int gapStart = index == 0 ? 0 : assembly.ends[index - 1];
            final int gapEnd = assembly.starts[index];
            relexIndex = appendGap(
                    builder, relexed, relexIndex, gapStart, gapEnd, separatorTrivia, poller);
            builder.add(
                    this.output.vocabulary().registry().kind(this.output.kinds()[index]),
                    assembly.starts[index], this.output.flags()[index] & TokenFlags.LEXER_SETTABLE);
            while (diagnosticIndex < this.output.diagnosticOwners().length
                    && this.output.diagnosticOwners()[diagnosticIndex] == index) {
                poller.operation();
                builder.diagnostic(this.output.diagnostics().get(diagnosticIndex));
                diagnosticIndex++;
            }
            while (relexIndex < relexed.size() - 1
                    && relexed.start(relexIndex) < assembly.ends[index]) {
                poller.operation();
                relexIndex++;
            }
            if (assembly.starts[index] == assembly.ends[index]
                    && relexIndex < relexed.size() - 1
                    && relexed.start(relexIndex) == assembly.starts[index]
                    && relexed.end(relexIndex) == assembly.ends[index]
                    && relexed.kindId(relexIndex) == this.output.kinds()[index]) {
                poller.operation();
                relexIndex++;
            }
        }
        cancellation.checkCancelled();
        return builder.build(assembly.unit.length());
    }

    /**
     * Adds a lexer-reproducible trivia gap or one fallback separator.
     *
     * @param builder destination token-buffer builder
     * @param relexed complete relexed assembly
     * @param from first unconsumed relexed token
     * @param gapStart inclusive gap start
     * @param gapEnd exclusive gap end
     * @param separatorTrivia fallback trivia kind
     * @param poller threshold cancellation poller
     * @return first relexed token not consumed by the gap
     */
    private static int appendGap(@NotNull final TokenBuffer.Builder builder,
            @NotNull final TokenBuffer relexed,
            final int from,
            final int gapStart,
            final int gapEnd,
            @NotNull final SyntaxKind separatorTrivia,
            @NotNull final CancellationPoller poller) {
        if (gapStart == gapEnd) {
            return from;
        }
        int cursor = from;
        while (cursor < relexed.size() - 1 && relexed.end(cursor) <= gapStart) {
            poller.operation();
            cursor++;
        }
        final int first = cursor;
        int tiledEnd = gapStart;
        boolean valid = true;
        while (cursor < relexed.size() - 1 && relexed.start(cursor) < gapEnd) {
            poller.operation();
            if (!relexed.kind(cursor).isTrivia()
                    || relexed.start(cursor) != tiledEnd
                    || relexed.end(cursor) > gapEnd) {
                valid = false;
            }
            tiledEnd = Math.max(tiledEnd, relexed.end(cursor));
            cursor++;
        }
        valid &= first < cursor && tiledEnd == gapEnd;
        if (valid) {
            for (int index = first; index < cursor; index++) {
                poller.operation();
                builder.add(relexed.kind(index), relexed.start(index),
                        relexed.flags(index) & TokenFlags.LEXER_SETTABLE);
            }
        } else {
            builder.add(separatorTrivia, gapStart, 0);
        }
        return cursor;
    }

    /**
     * Reads one authoritative output spelling.
     *
     * @param index non-EOF output index
     * @return exact token spelling
     * @throws IllegalStateException if the retained spelling unit is no longer live
     */
    @NotNull
    private String spelling(final int index) {
        final int unitId = this.output.spellingUnits()[index];
        final SourceUnit unit = this.sources.findUnit(SourceId.of(unitId));
        if (unit == null) {
            throw new IllegalStateException("token spelling unit is not live: #" + unitId);
        }
        return unit.text().slice(this.output.spellingStarts()[index], this.output.spellingEnds()[index]);
    }

    /**
     * Chooses an anchor that cannot replace synthesized text with different equal-length origin text.
     *
     * @param location reduced-detail group call site
     * @param text synthesized token spelling
     * @return the call site for unequal lengths, otherwise an empty span at its start
     */
    @NotNull
    private static Span safeAnchor(@NotNull final Span location, @NotNull final String text) {
        return location.length() == text.length()
                ? Span.empty(location.unit(), location.start()) : location;
    }

    /**
     * Polls one cancellation source after fixed cumulative operation thresholds.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class CancellationPoller {

        /**
         * Effective cancellation source.
         */
        @NotNull private final Cancellation cancellation;
        /**
         * Completed proportional operations.
         */
        private long operations;
        /**
         * Next cumulative cancellation threshold.
         */
        private long nextPoll = 1_024L;

        /**
         * Creates one poller.
         *
         * @param cancellation effective cancellation source
         * @throws NullPointerException if {@code cancellation} is {@code null}
         */
        private CancellationPoller(@NotNull final Cancellation cancellation) {
            this.cancellation = Objects.requireNonNull(cancellation, "cancellation");
        }

        /**
         * Records one proportional operation and polls at the next threshold.
         */
        private void operation() {
            this.operations++;
            if (this.operations >= this.nextPoll) {
                this.cancellation.checkCancelled();
                this.nextPoll = this.operations + 1_024L;
            }
        }
    }

    /**
     * Holds one shared assembly unit and significant-token extents.
     *
     * @param unit assembly source unit
     * @param starts significant-token starts
     * @param ends significant-token ends
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Materialized(@NotNull SourceUnit unit,
            @NotNull int[] starts,
            @NotNull int[] ends) {

        /**
         * Validates immutable materialized state.
         *
         * @throws NullPointerException if a component is {@code null}
         * @throws IllegalArgumentException if the extent arrays have different lengths
         */
        private Materialized {
            Objects.requireNonNull(unit, "unit");
            Objects.requireNonNull(starts, "starts");
            Objects.requireNonNull(ends, "ends");
            if (starts.length != ends.length) {
                throw new IllegalArgumentException("assembly token extents have inconsistent lengths");
            }
        }
    }
}
