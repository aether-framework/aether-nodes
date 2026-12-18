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

package de.splatgames.aether.nodes.examples.snippets.driver;

import de.splatgames.aether.nodes.driver.cli.OptionKey;
import de.splatgames.aether.nodes.driver.cli.OptionSet;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Verifies every compiled typed-driver snippet and every parse-outcome branch.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class OptionSnippetsTest {

    @Test
    @DisplayName("declareOptionKeys extends the standard set with one typed option")
    void declaresOptionKeys() {
        final OptionSet options = OptionSnippets.declareOptionKeys();
        assertAll(
                () -> assertEquals(27, options.keys().size()),
                () -> assertTrue(options.keys().stream()
                        .map(OptionKey::longName)
                        .toList()
                        .contains("--opt-level")));
    }

    @Test
    @DisplayName("parseCommandLine handles an ordinary parsed command line")
    void parsesCommandLine() {
        assertEquals(
                "level 2 inputs [a.calc]",
                OptionSnippets.parseCommandLine(List.of("-O2", "a.calc"), Map.of(), Path.of(".")));
    }

    @Test
    @DisplayName("parseCommandLine handles both help levels")
    void parsesHelpRequests() {
        assertAll(
                () -> assertEquals("help STANDARD", OptionSnippets.parseCommandLine(
                        List.of("--help"), Map.of(), Path.of("."))),
                () -> assertEquals("help ADVANCED", OptionSnippets.parseCommandLine(
                        List.of("--help-advanced"), Map.of(), Path.of("."))));
    }

    @Test
    @DisplayName("parseCommandLine handles version and explanation requests")
    void parsesInformationRequests() {
        assertAll(
                () -> assertEquals("version", OptionSnippets.parseCommandLine(
                        List.of("--version"), Map.of(), Path.of("."))),
                () -> assertEquals("explain AN0800", OptionSnippets.parseCommandLine(
                        List.of("--explain", "AN0800"), Map.of(), Path.of("."))));
    }

    @Test
    @DisplayName("parseCommandLine handles invalid input")
    void parsesInvalidInput() {
        assertEquals(
                "unknown option `--outptu`",
                OptionSnippets.parseCommandLine(List.of("--outptu", "x"), Map.of(), Path.of(".")));
    }

    @Test
    @DisplayName("computeActionKey is deterministic and changes with source content")
    void computesActionKey() {
        final byte[] bytes = "source".getBytes(StandardCharsets.UTF_8);
        final String first = OptionSnippets.computeActionKey(bytes, OptionSet.standard().defaults());
        final String second = OptionSnippets.computeActionKey(bytes, OptionSet.standard().defaults());
        final String changed = OptionSnippets.computeActionKey(
                "sourcf".getBytes(StandardCharsets.UTF_8), OptionSet.standard().defaults());

        assertAll(
                () -> assertEquals(
                        "319303259a85ead20eb6aca71d722e3371fdf4f10a29510fdd32cf5f27daefe4", first),
                () -> assertEquals(first, second),
                () -> assertEquals(
                        "7937775475a60c5cb1dd65a23571a5341a92bd70617641c7032b1a0b4b602b19", changed),
                () -> assertNotEquals(first, changed));
    }
}
