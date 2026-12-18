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

import de.splatgames.aether.nodes.LanguageResult;
import de.splatgames.aether.nodes.syntax.SyntaxTree;
import de.splatgames.aether.nodes.testkit.corpus.GoldenDirectory;
import de.splatgames.aether.nodes.testkit.dump.Dumps;
import de.splatgames.aether.nodes.testkit.junit.AetherDynamicTests;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.DynamicNode;
import org.junit.jupiter.api.TestFactory;

import java.nio.file.Path;
import java.util.Objects;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Runs line-language corpus files against committed tree and human-diagnostic snapshots.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class LinesGoldenTest {

    @TestFactory
    @DisplayName("line-language golden inputs match both snapshots and every prefix remains lossless")
    @NotNull
    Stream<DynamicNode> golden() {
        final GoldenDirectory directory = GoldenDirectory.of(
                        Path.of("src/test/resources/examples/lines"), ".lines")
                .snapshot("tree", input -> Dumps.parse(parse(input)))
                .snapshot("human", input -> parse(input).render())
                .check((name, input) -> {
                    assertLossless(input, parse(input));
                    parseEveryPrefix(input);
                    if (name.endsWith("crlf.lines")) {
                        assertTrue(input.contains("\r\n"), "CRLF corpus input was converted");
                    }
                })
                .errorPredicate(input -> parse(input).hasErrors());
        return AetherDynamicTests.golden(directory);
    }

    /**
     * Parses one corpus input under its stable display name.
     *
     * @param input complete source contents
     * @return the finished tree result
     */
    @NotNull
    private static LanguageResult<SyntaxTree> parse(@NotNull final String input) {
        return LineConfigLanguage.parse("<input>", input);
    }

    /**
     * Verifies exact source reproduction.
     *
     * @param expected original source text
     * @param result finished tree result
     */
    private static void assertLossless(@NotNull final String expected,
                                       @NotNull final LanguageResult<SyntaxTree> result) {
        assertEquals(expected, Objects.requireNonNull(result.value()).text());
    }

    /**
     * Parses every UTF-16 prefix and verifies its tree remains lossless.
     *
     * @param input complete corpus source
     */
    private static void parseEveryPrefix(@NotNull final String input) {
        for (int end = 0; end <= input.length(); end++) {
            final String prefix = input.substring(0, end);
            assertLossless(prefix, parse(prefix));
        }
    }
}
