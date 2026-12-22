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

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.preprocess.DirectiveOccurrence;
import de.splatgames.aether.nodes.preprocess.PreprocessReport;
import de.splatgames.aether.nodes.preprocess.PreprocessRequest;
import de.splatgames.aether.nodes.preprocess.directive.Condition;
import de.splatgames.aether.nodes.preprocess.directive.ConditionalKeywords;
import de.splatgames.aether.nodes.preprocess.text.LineStructure;
import de.splatgames.aether.nodes.preprocess.text.TextDirectiveSyntax;
import de.splatgames.aether.nodes.preprocess.text.TextPreprocessResult;
import de.splatgames.aether.nodes.preprocess.text.TextPreprocessor;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Exhaustively compares token and text conditional structure on all short directive scripts.
 *
 * <p>The length-five cap covers 19,607 non-empty documents and keeps this gate under its measured budget while
 * exercising every local transition and every four-level malformed nesting shape.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class TokenConditionalParityTest {

    /**
     * Script elements explored at every generated position.
     */
    private static final List<String> ELEMENTS = List.of(
            "#if 0", "#if 1", "#elif 0", "#elif 1", "#else", "#endif", "t");

    /**
     * Largest exhaustive script length.
     */
    private static final int MAX_LENGTH = 5;

    @Test
    @Timeout(value = 120, unit = TimeUnit.SECONDS)
    @DisplayName("text and token engines agree for every conditional script through length five")
    void matchesTextConditionalStructure() {
        final TextPreprocessor text = TextPreprocessor.builder()
                .directives(TextDirectiveSyntax.lineStart("#"))
                .conditionals(ConditionalKeywords.c(),
                        (context, line) -> Condition.of("1".equals(line.argumentText())))
                .lineStructure(LineStructure.REMOVE_LINES)
                .build();
        final TokenPreprocessor token = MiniCpp.directiveBuilder()
                .conditionals(ConditionalKeywords.c(),
                        (context, line) -> Condition.of(
                                "1".equals(context.argumentTokens(line).text())))
                .build();

        for (int length = 1; length <= MAX_LENGTH; length++) {
            final int count = power(ELEMENTS.size(), length);
            for (int script = 0; script < count; script++) {
                final String source = document(script, length);
                assertThat(runToken(token, source)).as(source).isEqualTo(runText(text, source));
            }
        }
    }

    /**
     * Generates one base-N script in deterministic lexical element order.
     *
     * @param encoded script ordinal
     * @param length number of elements
     * @return newline-terminated script
     */
    @NotNull
    private static String document(final int encoded, final int length) {
        int remaining = encoded;
        final String[] lines = new String[length];
        for (int index = length - 1; index >= 0; index--) {
            lines[index] = ELEMENTS.get(remaining % ELEMENTS.size());
            remaining /= ELEMENTS.size();
        }
        return length == 0 ? "" : String.join("\n", lines) + '\n';
    }

    /**
     * Computes a small non-negative integer power exactly.
     *
     * @param base base
     * @param exponent non-negative exponent
     * @return exact result
     */
    private static int power(final int base, final int exponent) {
        int result = 1;
        for (int index = 0; index < exponent; index++) {
            result *= base;
        }
        return result;
    }

    /**
     * Runs the text engine and extracts source-id-independent report data.
     *
     * @param processor configured text engine
     * @param source script text
     * @return comparison snapshot
     */
    @NotNull
    private static Snapshot runText(@NotNull final TextPreprocessor processor,
            @NotNull final String source) {
        final SourceMap sources = SourceMap.create();
        final SourceUnit root = sources.addRoot(SourceText.of("parity.txt", source));
        final Diagnostics diagnostics = Diagnostics.create();
        final TextPreprocessResult result = processor.run(PreprocessRequest.of(root, diagnostics));
        return snapshot(result.report(), diagnostics);
    }

    /**
     * Runs the token engine and extracts source-id-independent report data.
     *
     * @param processor configured token engine
     * @param source script text
     * @return comparison snapshot
     */
    @NotNull
    private static Snapshot runToken(@NotNull final TokenPreprocessor processor,
            @NotNull final String source) {
        final SourceMap sources = SourceMap.create();
        final SourceUnit root = sources.addRoot(SourceText.of("parity.txt", source));
        final Diagnostics diagnostics = Diagnostics.create();
        final ExpandedTokens result = processor.run(PreprocessRequest.of(root, diagnostics));
        return snapshot(result.report(), diagnostics);
    }

    /**
     * Converts report and diagnostic positions to comparable scalar strings.
     *
     * @param report completed preprocess report
     * @param diagnostics source collector
     * @return immutable comparison snapshot
     */
    @NotNull
    private static Snapshot snapshot(@NotNull final PreprocessReport report,
            @NotNull final Diagnostics diagnostics) {
        final List<String> ranges = report.inactiveRanges().stream()
                .map(TokenConditionalParityTest::span)
                .toList();
        final ArrayList<String> directives = new ArrayList<>();
        for (final DirectiveOccurrence occurrence : report.directives()) {
            directives.add(occurrence.name() + ':' + span(occurrence.line()) + ':'
                    + span(occurrence.nameSpan()) + ':' + occurrence.executed());
        }
        final ArrayList<String> problems = new ArrayList<>();
        for (final Diagnostic diagnostic : diagnostics.snapshot().all()) {
            final Span anchor = Objects.requireNonNull(diagnostic.anchorSpan(), "diagnostic anchor");
            problems.add(Objects.requireNonNull(diagnostic.code(), "diagnostic code").id()
                    + ':' + span(anchor));
        }
        return new Snapshot(ranges, List.copyOf(directives), List.copyOf(problems));
    }

    /**
     * Formats one span without its source-map lineage identity.
     *
     * @param span source span
     * @return start and end offsets
     */
    @NotNull
    private static String span(@NotNull final Span span) {
        return span.start() + ".." + span.end();
    }

    /**
     * Stores the report facets that must remain identical across engines.
     *
     * @param inactive inactive source ranges
     * @param directives recognized directives
     * @param diagnostics ordered diagnostic anchors
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Snapshot(@NotNull List<String> inactive,
            @NotNull List<String> directives,
            @NotNull List<String> diagnostics) {
    }
}
