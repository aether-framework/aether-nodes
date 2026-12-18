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

package de.splatgames.aether.nodes.examples.mote.part1;

import de.splatgames.aether.nodes.testkit.Golden;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Verifies the first complete Mote lexer checkpoint.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@DisplayName("Mote tutorial part one")
final class MotePart1Test {

    @Test
    @DisplayName("token dump preserves trivia, ranges and flags")
    void dumpsTokens() throws IOException {
        final Path inputFile = Path.of("src/test/resources/examples/mote/part1/tokens.mote");
        final String input = Files.readString(inputFile, StandardCharsets.UTF_8);

        final String dump = Mote.tokenize(input).dump();
        assertFalse(input.endsWith("\n"));
        Golden.assertMatches(
                Path.of("src/test/resources/examples/mote/part1/tokens.tokens"), dump);
        assertTrue(dump.endsWith("\n"));
    }

    @Test
    @DisplayName("token dump retains malformed characters and numbers with diagnostics")
    void dumpsMalformedTokens() throws IOException {
        final Path inputFile = Path.of("src/test/resources/examples/mote/part1/errors.mote");
        final String input = Files.readString(inputFile, StandardCharsets.UTF_8);

        final String dump = Mote.tokenize(input).dump();
        assertFalse(input.endsWith("\n"));
        Golden.assertMatches(
                Path.of("src/test/resources/examples/mote/part1/errors.tokens"), dump);
        assertTrue(dump.endsWith("\n"));
    }

    @Test
    @DisplayName("every prefix tokenizes without throwing")
    void tokenizesEveryPrefix() {
        final String text = "total + 2 * (3 - 4) // sum";
        for (int end = 0; end <= text.length(); end++) {
            final int prefixEnd = end;
            assertDoesNotThrow(() -> Mote.tokenize(text.substring(0, prefixEnd)));
        }
    }
}
