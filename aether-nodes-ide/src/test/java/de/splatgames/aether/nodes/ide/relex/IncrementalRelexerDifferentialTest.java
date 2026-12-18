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

package de.splatgames.aether.nodes.ide.relex;

import de.splatgames.aether.nodes.ide.TextReplacement;
import de.splatgames.aether.nodes.lex.LexOptions;
import de.splatgames.aether.nodes.lex.Lexer;
import de.splatgames.aether.nodes.lex.ModeTable;
import de.splatgames.aether.nodes.lex.TokenBuffer;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.TextRange;
import de.splatgames.aether.nodes.testkit.generate.EditGenerator;
import de.splatgames.aether.nodes.testkit.generate.FragmentVocabulary;
import de.splatgames.aether.nodes.testkit.generate.GeneratedEdit;
import de.splatgames.aether.nodes.testkit.generate.Seed;
import de.splatgames.aether.nodes.testkit.invariant.IncrementalCase;
import de.splatgames.aether.nodes.testkit.invariant.Invariant;
import de.splatgames.aether.nodes.testkit.invariant.Invariants;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Differentially compares chained and independent relexes with full tokenization across stateful corpora.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class IncrementalRelexerDifferentialTest {

    /**
     * Stateful and text-boundary fragments used by every edit generator.
     */
    @NotNull
    private static final FragmentVocabulary FRAGMENTS = FragmentVocabulary.of(List.of(
            "a", "bc", " ", "\n", "\n  ", "\"", "${", "}", "{", "/*", "*/", "+", "12", "\r\n", "😀", "x"));

    /**
     * Three corpora that emphasize modes, comments, and virtual indentation tokens.
     */
    @NotNull
    private static final List<String> CORPORA = List.of(
            "alpha + \"s${left + {right}}t\" omega\n".repeat(55),
            "alpha /* closed */ beta + 12\n/* unterminated ".repeat(38),
            "alpha\r\n  beta + 12\r\n    gamma\r\n".repeat(58));

    @Test
    @DisplayName("chained edits over every corpus and restart policy equal full tokenization")
    @Timeout(60)
    void chainedEditsEqualFull() {
        for (int corpusIndex = 0; corpusIndex < CORPORA.size(); corpusIndex++) {
            runChained("base-" + corpusIndex, RelexTestLanguage.BASE_RESTART,
                    RelexTestLanguage.options(RelexTestLanguage.table()), CORPORA.get(corpusIndex), 3_000);
            runChained("all-" + corpusIndex, RelexTestLanguage.ALL_RESTART,
                    RelexTestLanguage.options(RelexTestLanguage.table()), CORPORA.get(corpusIndex), 3_000);
        }
    }

    @Test
    @DisplayName("independently generated edits satisfy the testkit incremental invariant")
    @Timeout(60)
    void independentEditsEqualFull() throws Exception {
        final ModeTable table = RelexTestLanguage.table();
        final IncrementalRelexer relexer = IncrementalRelexer.of(
                RelexTestLanguage.BASE_RESTART,
                RelexTestLanguage.KINDS.vocabulary(),
                RelexTestLanguage.options(table));
        final long seed = Seed.forTest("IncrementalRelexerDifferentialTest.independentEditsEqualFull");
        final EditGenerator generator = EditGenerator.of(FRAGMENTS, seed);
        final Invariant<IncrementalCase> invariant = Invariants.incrementalEqualsFull(
                text -> relexer.tokenize(RelexTestLanguage.unit(text)),
                (previous, testCase) -> {
                    final GeneratedEdit edit = testCase.edit();
                    final TextReplacement replacement = replacement(edit);
                    final SourceUnit changed = RelexTestLanguage.unit(testCase.after());
                    return relexer.relex(previous, changed, TextDelta.of(replacement)).tokens();
                },
                TokenBuffer::dump);

        try (final java.util.stream.Stream<IncrementalCase> cases = generator.cases(CORPORA.getFirst(), 2_000)) {
            final java.util.Iterator<IncrementalCase> iterator = cases.iterator();
            while (iterator.hasNext()) {
                invariant.check(iterator.next());
            }
        }
    }

    @Test
    @DisplayName("small token, mode-depth and mode-table limits remain equivalent")
    @Timeout(60)
    void limitedConfigurationsEqualFull() {
        final ModeTable tokenTable = RelexTestLanguage.table();
        runChained("token-limit", RelexTestLanguage.BASE_RESTART,
                RelexTestLanguage.options(tokenTable).withMaxTokens(20), "a + 1\n".repeat(8), 500);

        final ModeTable depthTable = RelexTestLanguage.table();
        runChained("depth-limit", RelexTestLanguage.BASE_RESTART,
                RelexTestLanguage.options(depthTable).withMaxModeDepth(3),
                "\"a${\"b${c}d\"}e\" + x\n".repeat(10), 500);

        final ModeTable tinyTable = ModeTable.create(LexOptions.defaults().initialModes(), 2);
        runChained("table-limit", RelexTestLanguage.ALL_RESTART,
                RelexTestLanguage.options(tinyTable), "a \"x${b + c}y\" d\n".repeat(10), 500);
    }

    /**
     * Applies a continuing sequence of generated edits and compares every result immediately.
     *
     * @param name stable seed name and assertion label
     * @param lexer restart-policy variant
     * @param options recording and limit options
     * @param initialText initial corpus text
     * @param count number of chained edits
     */
    private static void runChained(@NotNull final String name, @NotNull final Lexer lexer,
                                   @NotNull final LexOptions options, @NotNull final String initialText,
                                   final int count) {
        final IncrementalRelexer relexer = IncrementalRelexer.of(
                lexer, RelexTestLanguage.KINDS.vocabulary(), options);
        final long seed = Seed.forTest("IncrementalRelexerDifferentialTest." + name);
        final EditGenerator generator = EditGenerator.of(FRAGMENTS, seed);
        String text = initialText;
        TokenBuffer previous = relexer.tokenize(RelexTestLanguage.unit(text));
        for (int index = 0; index < count; index++) {
            final GeneratedEdit generated = generator.next(text);
            final TextReplacement edit = replacement(generated);
            final String after = generated.applyTo(text);
            final SourceUnit changed = RelexTestLanguage.unit(after);
            final RelexResult result = relexer.relex(previous, changed, TextDelta.of(edit));
            final TokenBuffer full = relexer.tokenize(changed);

            assertThat(RelexVerifier.firstDifference(result.tokens(), full))
                    .as("%s seed=%s edit=%s", name, seed, index)
                    .isNull();
            assertThat(result.tokens().size())
                    .as("%s size invariant edit=%s", name, index)
                    .isEqualTo(previous.size() - result.removed() + result.inserted());
            text = after;
            previous = result.tokens();
        }
    }

    /**
     * Converts a generated edit without changing its UTF-16 coordinates.
     *
     * @param generated the generated edit
     * @return the IDE replacement value
     */
    @NotNull
    private static TextReplacement replacement(@NotNull final GeneratedEdit generated) {
        return new TextReplacement(
                TextRange.of(generated.start(), generated.end()), generated.replacement());
    }
}
