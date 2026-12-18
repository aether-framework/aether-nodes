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
 * Runs the configuration corpus against committed human, tree and formatted snapshots.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ConfGoldenTest {

    @TestFactory
    @DisplayName("configuration corpus inputs match all snapshots and every prefix remains lossless")
    @NotNull
    Stream<DynamicNode> golden() {
        final GoldenDirectory directory = GoldenDirectory.of(
                        Path.of("src/test/resources/examples/conf"), ".conf")
                .snapshot("human", input -> ConfFixtures.check(input).render())
                .snapshot("expanded", input -> ConfFixtures.expanded(input))
                .snapshot("tree", input -> Dumps.parse(ConfLanguage.LANGUAGE.parse("app.conf", input)))
                .snapshot("formatted", input -> ConfFormatter.format("app.conf", input))
                .errorPredicate(input -> ConfFixtures.check(input).diagnostics().hasErrors())
                .check((name, input) -> {
                    if (!name.endsWith("ok/comments.conf")
                            && !name.endsWith("err/typo.conf")
                            && !name.endsWith("ok/unformatted.conf")) {
                        parseEveryPrefix(input);
                    }
                    if (name.endsWith("crlf.conf")) {
                        assertTrue(input.contains("\r\n"), "CRLF corpus input was converted");
                    }
                });
        return AetherDynamicTests.golden(directory);
    }

    /**
     * Parses every UTF-16 prefix and verifies exact text reproduction.
     *
     * @param input complete corpus source
     */
    private static void parseEveryPrefix(@NotNull final String input) {
        for (int end = 0; end <= input.length(); end++) {
            final String prefix = input.substring(0, end);
            final LanguageResult<SyntaxTree> result = ConfLanguage.LANGUAGE.parse("app.conf", prefix);
            assertEquals(prefix, Objects.requireNonNull(result.value()).text());
        }
    }
}
