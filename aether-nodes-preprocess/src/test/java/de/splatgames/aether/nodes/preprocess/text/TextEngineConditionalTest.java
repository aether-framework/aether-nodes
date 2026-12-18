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

package de.splatgames.aether.nodes.preprocess.text;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.Label;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.preprocess.PreprocessCodes;
import de.splatgames.aether.nodes.preprocess.PreprocessRequest;
import de.splatgames.aether.nodes.preprocess.directive.Condition;
import de.splatgames.aether.nodes.preprocess.directive.ConditionalKeywords;
import de.splatgames.aether.nodes.preprocess.directive.internal.ConditionalReference;
import de.splatgames.aether.nodes.preprocess.directive.internal.ConditionalScript;
import de.splatgames.aether.nodes.preprocess.directive.internal.Observation;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.Span;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.SplittableRandom;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Differentially verifies text-engine conditionals against the independent conditional-stack reference.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class TextEngineConditionalTest {

    /**
     * Compact directive alphabet excluding extra-argument forms and include frames.
     */
    @NotNull
    private static final char[] ALPHABET = "TFIEtfielnDUdupq".toCharArray();

    /**
     * Immutable engine shared by all independent cases.
     */
    @NotNull
    private static final TextPreprocessor PROCESSOR = TextPreprocessor.builder()
            .directives(TextDirectiveSyntax.columnZero("#"))
            .conditionals(ConditionalKeywords.c(), (context, line) -> switch (line.argumentText()) {
                case "T" -> Condition.of(true);
                case "F" -> Condition.of(false);
                default -> new Condition.Invalid(context.diagnostics().error(
                        PreprocessCodes.INVALID_CONDITION,
                        line.argument(),
                        Arg.text("detail", line.argumentText())));
            })
            .lineStructure(LineStructure.REMOVE_LINES)
            .build();

    /**
     * Predefined name used by the defined-family compact forms.
     */
    @NotNull
    private static final TextMacroTable PREDEFINED = TextMacroTable.of(List.of(TemplateTextMacro.of("D", "1")));

    @Test
    @Timeout(value = 60, unit = TimeUnit.SECONDS)
    @DisplayName("exhaustive short and seeded longer scripts match the conditional reference")
    void matchesReference() {
        verifyAllShortScripts();
        final SplittableRandom random = new SplittableRandom(42);
        for (int caseIndex = 0; caseIndex < 5_000; caseIndex++) {
            final int length = random.nextInt(4, 13);
            final StringBuilder script = new StringBuilder(length);
            for (int index = 0; index < length; index++) {
                script.append(ALPHABET[random.nextInt(ALPHABET.length)]);
            }
            verify(script.toString());
        }
    }

    /**
     * Verifies every compact script of length zero through three.
     */
    private static void verifyAllShortScripts() {
        verify("");
        final StringBuilder text = new StringBuilder(3);
        for (int length = 1; length <= 3; length++) {
            enumerate(text, length);
        }
    }

    /**
     * Enumerates one fixed-length prefix table without allocating intermediate arrays.
     *
     * @param text the mutable compact prefix
     * @param targetLength the exact target length
     */
    private static void enumerate(@NotNull final StringBuilder text, final int targetLength) {
        if (text.length() == targetLength) {
            verify(text.toString());
            return;
        }
        for (final char symbol : ALPHABET) {
            text.append(symbol);
            enumerate(text, targetLength);
            text.setLength(text.length() - 1);
        }
    }

    /**
     * Runs one compact script through the reference and text engine and compares externally visible state.
     *
     * @param compact the compact script
     */
    private static void verify(@NotNull final String compact) {
        final ConditionalScript script = ConditionalScript.parse(compact);
        final SourceMap sources = SourceMap.create();
        final ConditionalScript.BuiltFrame built = script.build(sources);
        final Observation expected = ConditionalReference.observe(script, built);
        final Diagnostics diagnostics = Diagnostics.create();
        final TextPreprocessResult result = PROCESSOR.run(
                PreprocessRequest.of(built.unit(), diagnostics), PREDEFINED);
        final List<Span> actualRanges = result.report().inactiveRanges();
        final List<Boolean> actualActivity = activity(built, actualRanges);
        final List<String> actualDiagnostics = diagnostics.snapshot().all().stream()
                .map(TextEngineConditionalTest::describe)
                .toList();

        assertThat(actualRanges).as("inactive ranges for %s", compact).isEqualTo(expected.ranges());
        assertThat(actualActivity).as("body activity for %s", compact).isEqualTo(expected.activity());
        assertThat(actualDiagnostics).as("diagnostics for %s", compact).isEqualTo(expected.diagnostics());
    }

    /**
     * Derives each directive's following-body activity from the engine's inactive ranges.
     *
     * @param root the materialized root frame
     * @param inactiveRanges the engine's inactive ranges
     * @return activity in directive order
     */
    @NotNull
    private static List<Boolean> activity(@NotNull final ConditionalScript.BuiltFrame root,
            @NotNull final List<Span> inactiveRanges) {
        final ArrayList<Boolean> activity = new ArrayList<>();
        for (final ConditionalScript.BuiltItem item : root.items()) {
            if (item instanceof ConditionalScript.BuiltDirective directive) {
                final Span body = root.unit().span(directive.resume(), directive.resume() + 1);
                activity.add(inactiveRanges.stream().noneMatch(range -> range.contains(body)));
            }
        }
        return List.copyOf(activity);
    }

    /**
     * Formats diagnostics identically to the independent reference fixture.
     *
     * @param diagnostic the emitted diagnostic
     * @return code, anchor, primary message, and secondary labels
     */
    @NotNull
    private static String describe(@NotNull final Diagnostic diagnostic) {
        final Label anchor = Objects.requireNonNull(diagnostic.anchor(), "anchor");
        final StringBuilder text = new StringBuilder(
                Objects.requireNonNull(diagnostic.code(), "code").id())
                .append('@')
                .append(anchor.span())
                .append(' ')
                .append(diagnostic.message().toPlainString());
        for (final Label label : diagnostic.labels()) {
            if (!label.isPrimary()) {
                text.append(" [secondary ").append(label.span());
                if (label.message() != null) {
                    text.append(' ').append(label.message().toPlainString());
                }
                text.append(']');
            }
        }
        return text.toString();
    }
}
