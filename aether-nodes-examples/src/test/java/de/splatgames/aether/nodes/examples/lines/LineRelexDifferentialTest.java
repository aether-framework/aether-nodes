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

package de.splatgames.aether.nodes.examples.lines;

import de.splatgames.aether.nodes.ide.TextReplacement;
import de.splatgames.aether.nodes.ide.relex.IncrementalRelexer;
import de.splatgames.aether.nodes.ide.relex.RelexResult;
import de.splatgames.aether.nodes.ide.relex.RelexVerifier;
import de.splatgames.aether.nodes.ide.relex.TextDelta;
import de.splatgames.aether.nodes.lex.ModeTable;
import de.splatgames.aether.nodes.lex.TokenBuffer;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.nodes.source.text.TextRange;
import de.splatgames.aether.nodes.testkit.generate.EditGenerator;
import de.splatgames.aether.nodes.testkit.generate.FragmentVocabulary;
import de.splatgames.aether.nodes.testkit.generate.GeneratedEdit;
import de.splatgames.aether.nodes.testkit.generate.Seed;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * Differentially verifies incremental relexing against the complete line-language example lexer.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class LineRelexDifferentialTest {

    @Test
    @DisplayName("two thousand chained line-language edits equal full tokenization")
    @Timeout(60)
    void chainedEditsEqualFullTokenization() {
        final ModeTable states = ModeTable.create(LineLexer.BASE);
        final IncrementalRelexer relexer = IncrementalRelexer.of(
                LineLexer.LEXER,
                LineKind.KINDS.vocabulary(),
                LineLexer.OPTIONS.withStates(states).withLookahead(true));
        final long seed = Seed.forTest("LineRelexDifferentialTest.chainedEditsEqualFullTokenization");
        final EditGenerator generator = EditGenerator.of(FragmentVocabulary.of(List.of(
                "key", "value", " = ", "\n", "\r\n", "# comment", "${name}", "$", "{", "}", "12", " ")),
                seed);
        String text = """
                title = Aether Nodes
                path = ${root}/src
                count = 12 # units
                empty =
                """.repeat(35);
        TokenBuffer previous = relexer.tokenize(unit(text));

        for (int index = 0; index < 2_000; index++) {
            final GeneratedEdit generated = generator.next(text);
            final TextReplacement edit = new TextReplacement(
                    TextRange.of(generated.start(), generated.end()), generated.replacement());
            final String after = generated.applyTo(text);
            final SourceUnit changed = unit(after);
            final RelexResult result = relexer.relex(previous, changed, TextDelta.of(edit));

            assertNull(RelexVerifier.firstDifference(result.tokens(), relexer.tokenize(changed)),
                    "seed=" + seed + " edit=" + index);
            text = after;
            previous = result.tokens();
        }
    }

    /**
     * Creates a standalone line-language source unit.
     *
     * @param text the complete source text
     * @return a fresh source unit
     */
    @NotNull
    private static SourceUnit unit(@NotNull final String text) {
        return SourceUnit.standalone(SourceText.of("differential.lines", text));
    }
}
