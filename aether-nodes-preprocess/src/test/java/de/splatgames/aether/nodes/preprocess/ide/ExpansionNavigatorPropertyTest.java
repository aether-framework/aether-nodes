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

package de.splatgames.aether.nodes.preprocess.ide;

import de.splatgames.aether.nodes.lex.TokenBuffer;
import de.splatgames.aether.nodes.preprocess.token.MiniCpp;
import de.splatgames.aether.nodes.source.ProvenanceDetail;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.Span;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.List;
import java.util.Map;
import java.util.SplittableRandom;

/**
 * Checks navigation and rename invariants over seeded token-macro programs at every provenance detail.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ExpansionNavigatorPropertyTest {

    @Test
    @Timeout(60)
    @DisplayName("seeded macro programs preserve mapping invariants across detail levels")
    void seededProgramsPreserveInvariants() {
        final SplittableRandom seedSource = new SplittableRandom(0x50_5036_1DEL);
        final long[] seeds = new long[300];
        final StringBuilder source = new StringBuilder();
        for (int testCase = 0; testCase < seeds.length; testCase++) {
            seeds[testCase] = seedSource.nextLong();
            source.append(generateProgram(new SplittableRandom(seeds[testCase]), testCase));
        }
        final DetailOutput full = run(source.toString(), ProvenanceDetail.FULL);
        final DetailOutput flattened = run(source.toString(), ProvenanceDetail.FLATTENED);
        final DetailOutput none = run(source.toString(), ProvenanceDetail.NONE);
        final int tokenCount = full.buffer().size() - 1;
        final int[] tokenCases = tokenCases(full.buffer(), seeds.length);

        check(flattened.buffer().size() - 1 == tokenCount, "flattened token count");
        check(none.buffer().size() - 1 == tokenCount, "none token count");
        for (int token = 0; token < tokenCount; token++) {
            final int testCase = tokenCases[token];
            final long seed = seeds[testCase];
            final String tokenDescription = "seed " + seed + " case " + testCase + " token " + token;
            check(flattened.buffer().kindId(token) == full.buffer().kindId(token),
                    tokenDescription + " flattened kind");
            final boolean noDetailTrivia = none.buffer().kind(token).isTrivia()
                    && full.buffer().kind(token).isTrivia();
            check(none.buffer().kindId(token) == full.buffer().kindId(token) || noDetailTrivia,
                    tokenDescription + " none kind");
            check(flattened.buffer().text(token).equals(full.buffer().text(token)),
                    tokenDescription + " flattened text");
            check(none.buffer().text(token).equals(full.buffer().text(token)) || noDetailTrivia,
                    tokenDescription + " none text");
            if (full.buffer().kind(token).isError()) {
                continue;
            }
            checkRoundTrip(full, token, seed, testCase);
            checkRoundTrip(flattened, token, seed, testCase);
            checkRoundTrip(none, token, seed, testCase);
            final RenameFeasibility fullRename = full.navigator().renameFeasibility(
                    List.of(full.buffer().span(token)));
            final RenameFeasibility flattenedRename = flattened.navigator().renameFeasibility(
                    List.of(flattened.buffer().span(token)));
            assertEquivalent(fullRename, flattenedRename, tokenDescription + " full/flattened");
            if (!noDetailTrivia) {
                final RenameFeasibility noneRename = none.navigator().renameFeasibility(
                        List.of(none.buffer().span(token)));
                assertNoneCompatible(fullRename, noneRename, tokenDescription + " none");
            }
        }
    }

    /**
     * Generates four non-recursive macro definitions and one to six nested invocation expressions.
     *
     * <p>Every program includes parameter pasting. Samples with at least two invocations add nested invocation
     * arguments and body expansion. Every fiftieth sample puts directives inside an invocation argument.
     *
     * @param random deterministic case random source
     * @param testCase case index used to isolate macro names and output markers
     * @return complete directive-capable source
     */
    @NotNull
    private static String generateProgram(@NotNull final SplittableRandom random, final int testCase) {
        final int[] arities = {0, 1, 2, 1};
        final String prefix = "C" + testCase + "F";
        final StringBuilder source = new StringBuilder();
        source.append("#define ").append(prefix).append("0\n");
        source.append("#define ").append(prefix).append("1(p0) p0 fixed1\n");
        source.append("#define ").append(prefix).append("2(p0,p1) p0 ## p1\n");
        source.append("#define ").append(prefix).append("3(p0) ").append(prefix).append("0 p0\n");
        source.append("caseStart").append(testCase).append(' ');
        final int invocations = 1 + random.nextInt(6);
        final String pasted = invocation(random, arities, prefix, 2, "v0");
        if (testCase % 50 == 0 && invocations > 1) {
            source.append(prefix).append("1 (v0\n#undef ").append(prefix).append("1\n#define ")
                    .append(prefix).append("1 2\n").append(prefix).append("1)");
        } else if (invocations == 1) {
            source.append(pasted);
        } else {
            source.append(invocation(random, arities, prefix, 3, pasted));
        }
        for (int invocation = 2; invocation < invocations; invocation++) {
            source.append(" plain").append(invocation).append(' ').append(prefix).append('0');
        }
        return source.append(" caseEnd").append(testCase).append('\n').toString();
    }

    /**
     * Builds one valid invocation, placing a supplied expression in its first argument when it has parameters.
     *
     * @param random deterministic random source
     * @param arities macro arities by index
     * @param prefix case-local macro-name prefix
     * @param macro selected macro index
     * @param first first argument expression or suffix for an object macro
     * @return invocation source
     */
    @NotNull
    private static String invocation(@NotNull final SplittableRandom random,
            @NotNull final int[] arities,
            @NotNull final String prefix,
            final int macro,
            @NotNull final String first) {
        if (arities[macro] == 0) {
            return prefix + macro;
        }
        final StringBuilder result = new StringBuilder(prefix).append(macro).append('(').append(first);
        for (int parameter = 1; parameter < arities[macro]; parameter++) {
            result.append(',').append('v').append(random.nextInt(10));
        }
        return result.append(')').toString();
    }

    /**
     * Associates each output token with the most recent case-start marker.
     *
     * @param buffer full-detail parser input
     * @param caseCount generated case count
     * @return case index parallel to non-EOF tokens
     */
    @NotNull
    private static int[] tokenCases(@NotNull final TokenBuffer buffer, final int caseCount) {
        final int[] result = new int[buffer.size() - 1];
        int current = -1;
        for (int token = 0; token < result.length; token++) {
            final String text = buffer.text(token);
            if (text.startsWith("caseStart")) {
                current = Integer.parseInt(text.substring("caseStart".length()));
                check(current >= 0 && current < caseCount, "case marker " + text);
            }
            check(current >= 0, "token before first case marker at " + token);
            result[token] = current;
        }
        return result;
    }

    /**
     * Runs one source and materializes its parser-input assembly.
     *
     * @param source generated source
     * @param detail provenance detail
     * @return run data and navigator
     */
    @NotNull
    private static DetailOutput run(@NotNull final String source, @NotNull final ProvenanceDetail detail) {
        final MiniCpp.Run run = MiniCpp.run(MiniCpp.directiveBuilder().detail(detail), source, Map.of());
        check(MiniCpp.codes(run.diagnostics()).isEmpty(), detail + " diagnostics");
        final TokenBuffer buffer = run.output().toTokenBuffer(MiniCpp.KINDS.kind(MiniCpp.Kind.WHITESPACE));
        return new DetailOutput(buffer, ExpansionNavigator.of(run.output().sources()));
    }

    /**
     * Checks editable round-trip text and navigation liveness for one parser-input token.
     *
     * @param output detail-specific output
     * @param token token index
     * @param seed program seed
     * @param testCase case index
     */
    private static void checkRoundTrip(@NotNull final DetailOutput output,
            final int token,
            final long seed,
            final int testCase) {
        final Span span = output.buffer().span(token);
        final SourceMap sources = output.navigator().sources();
        final Span editable = output.navigator().editableOrigin(span);
        final String description = "seed " + seed + " case " + testCase + " token " + token;
        if (editable != null) {
            check(sources.text(editable).equals(sources.text(span)), description + " text");
            check(output.navigator().expandedOccurrences(editable).contains(span), description + " round trip");
        }
        final Span target = output.navigator().navigationTarget(span);
        check(sources.findUnit(target.unit()) != null, description + " navigation unit");
    }

    /**
     * Checks full and flattened rename parity while ignoring diagnostic-only macro names.
     *
     * @param full full-detail result
     * @param flattened flattened-detail result
     * @param description assertion description
     */
    private static void assertEquivalent(@NotNull final RenameFeasibility full,
            @NotNull final RenameFeasibility flattened,
            @NotNull final String description) {
        if (full instanceof final RenameFeasibility.Allowed allowed) {
            check(flattened.equals(allowed), description);
        } else {
            final RenameFeasibility.Rejected rejected = (RenameFeasibility.Rejected) full;
            check(flattened instanceof RenameFeasibility.Rejected candidate
                    && candidate.reason() == rejected.reason(), description);
        }
    }

    /**
     * Checks that no-detail edits are a safe subset of full-detail edits.
     *
     * @param full full-detail result
     * @param none no-detail result
     * @param description assertion description
     */
    private static void assertNoneCompatible(@NotNull final RenameFeasibility full,
            @NotNull final RenameFeasibility none,
            @NotNull final String description) {
        if (none instanceof final RenameFeasibility.Allowed allowed) {
            check(full.equals(allowed), description);
        } else {
            final RenameFeasibility.Rejected rejected = (RenameFeasibility.Rejected) none;
            check(rejected.reason() == RejectReason.SYNTHESIZED, description + " reason");
            check(rejected.macroName() == null, description + " macro name");
        }
    }

    /**
     * Fails one invariant with its seeded location.
     *
     * @param condition invariant result
     * @param description seeded failure description
     * @throws AssertionError if the invariant is false
     */
    private static void check(final boolean condition, @NotNull final String description) {
        if (!condition) {
            throw new AssertionError(description);
        }
    }

    /**
     * Holds one detail-specific parser input and navigator.
     *
     * @param buffer parser-input token buffer
     * @param navigator navigator over the buffer's source map
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record DetailOutput(@NotNull TokenBuffer buffer, @NotNull ExpansionNavigator navigator) {
    }
}
