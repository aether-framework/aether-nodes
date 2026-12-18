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

package de.splatgames.aether.nodes.examples.conf;

import de.splatgames.aether.nodes.syntax.SyntaxTree;
import de.splatgames.aether.nodes.testkit.fuzz.FuzzChecks;
import de.splatgames.aether.nodes.testkit.generate.FragmentVocabulary;
import de.splatgames.aether.nodes.testkit.generate.Seed;
import de.splatgames.aether.nodes.testkit.generate.TokenSequenceGenerator;
import de.splatgames.aether.nodes.testkit.invariant.DiagnosticsOutput;
import de.splatgames.aether.nodes.testkit.invariant.Invariant;
import de.splatgames.aether.nodes.testkit.invariant.Invariants;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import static org.junit.jupiter.api.Assertions.assertFalse;

/**
 * Applies seeded losslessness, diagnostic, formatting and meaning invariants to generated configuration text.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ConfPropertyTest {

    @Test
    @DisplayName("seeded generated configuration texts preserve every syntax and meaning invariant")
    void generatedTextsKeepEveryInvariant() {
        final long seed = Seed.forTest("ConfPropertyTest.generatedTextsKeepEveryInvariant");
        final FragmentVocabulary vocabulary = FragmentVocabulary
                .fromFixedTextKinds(ConfKind.KINDS.registry())
                .with(List.of(
                        "[server]\n", "host = a\n", "[server]\nhost = a\n",
                        "server", "host", "port", "x y", "80", "# note", "@define X 1",
                        "@include \"defaults.conf\"", "@if defined X", "@else", "@endif",
                        "${X}", "$${", "\n", "\r\n", "é", "😀"));
        final TokenSequenceGenerator generator = TokenSequenceGenerator.of(vocabulary, seed);
        final List<String> textsWithResolvedHost = new ArrayList<>();
        final Invariant<String> meaning = text -> {
            final String formatted = ConfFormatter.format("gen.conf", text);
            final String before = ConfFixtures.summary(text);
            final String after = ConfFixtures.summary(formatted);
            if (before.contains("server.host=")) {
                textsWithResolvedHost.add(text);
            }
            if (!before.equals(after)) {
                throw new AssertionError("formatting changed meaning: " + before + " != " + after);
            }
        };
        final List<Invariant<String>> invariants = List.of(
                Invariants.lossless(ConfPropertyTest::parse),
                Invariants.rangeConsistency(ConfPropertyTest::parse),
                Invariants.diagnosticsWellFormed(text -> DiagnosticsOutput.of(
                        ConfLanguage.LANGUAGE.parse("gen.conf", text))),
                Invariants.idempotent(text -> ConfFormatter.format("gen.conf", text)),
                Invariants.total(text -> ConfFixtures.check(text).render()),
                meaning);

        for (int index = 0; index < 25; index++) {
            FuzzChecks.check(generator.next(24), invariants, seed);
        }

        assertFalse(textsWithResolvedHost.isEmpty());
    }

    /**
     * Parses generated text and requires the recovered tree.
     *
     * @param text complete generated text
     * @return recovered lossless tree
     */
    @NotNull
    private static SyntaxTree parse(@NotNull final String text) {
        return Objects.requireNonNull(ConfLanguage.LANGUAGE.parse("gen.conf", text).value());
    }
}
