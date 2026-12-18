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

package de.splatgames.aether.nodes.driver.cli;

import com.code_intelligence.jazzer.junit.FuzzTest;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Checks standard option-parser outcome and diagnostic invariants for arbitrary token streams.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class OptionParsingFuzzTest {

    /**
     * Diagnostic ids produced before later driver stages perform semantic validation.
     */
    @NotNull
    private static final Set<String> PARSER_CODES = Set.of(
            "AN0800", "AN0801", "AN0802", "AN0803", "AN0804", "AN0809", "AN0810");

    @FuzzTest
    void parse(@NotNull final byte @NotNull [] data) {
        final List<String> tokens = splitTokens(data);
        final ParseOutcome outcome = StandardOptions.ALL.parse(ExpandedArguments.of(tokens));
        if (outcome instanceof ParseOutcome.Invalid invalid) {
            assertThat(invalid.diagnostics()).isNotEmpty();
            assertThat(invalid.diagnostics().codeIds()).allMatch(PARSER_CODES::contains);
        } else {
            assertThat(outcome).isInstanceOfAny(
                    ParseOutcome.Parsed.class,
                    ParseOutcome.Help.class,
                    ParseOutcome.Version.class,
                    ParseOutcome.Explain.class);
        }
    }

    @Test
    @DisplayName("committed parser seeds reach their intended option shapes")
    void committedSeedsReachParserShapes() throws IOException {
        final ParseOutcome outputValue = parseSeed("output-value");
        final ParseOutcome adjacentWarn = parseSeed("adjacent-warn");
        final ParseOutcome negatedValue = parseSeed("negated-value");

        assertAll(
                () -> assertThat(outputValue.options().get(StandardOptions.OUTPUT)).isEqualTo(Path.of("x")),
                () -> assertThat(adjacentWarn.options().getAll(StandardOptions.WARN)).containsExactly("x"),
                () -> assertThat(negatedValue).isInstanceOfSatisfying(ParseOutcome.Invalid.class,
                        invalid -> assertThat(invalid.diagnostics().codeIds()).containsExactly("AN0804")));
    }

    /**
     * Parses one committed seed through the same entry point as the fuzz method.
     *
     * @param name seed file name
     * @return parser outcome for the seed
     * @throws IOException if the test resource cannot be read
     */
    @NotNull
    private static ParseOutcome parseSeed(@NotNull final String name) throws IOException {
        return StandardOptions.ALL.parse(ExpandedArguments.of(splitTokens(readSeed(name))));
    }

    /**
     * Reads one parser seed from the class path.
     *
     * @param name seed file name
     * @return seed bytes
     * @throws NullPointerException if {@code name} is {@code null}
     * @throws IOException if the resource cannot be read
     */
    private static byte @NotNull [] readSeed(@NotNull final String name) throws IOException {
        Objects.requireNonNull(name, "name");
        final String resource = "OptionParsingFuzzTestInputs/parse/" + name;
        final InputStream opened = OptionParsingFuzzTest.class.getResourceAsStream(resource);
        try (InputStream input = Objects.requireNonNull(opened, resource)) {
            return input.readAllBytes();
        }
    }

    /**
     * Splits arbitrary bytes at NUL and decodes each segment injectively as ISO-8859-1.
     *
     * @param data fuzz bytes
     * @return tokens including empty segments
     */
    @NotNull
    private static List<String> splitTokens(@NotNull final byte[] data) {
        final List<String> tokens = new ArrayList<>();
        int start = 0;
        for (int index = 0; index <= data.length; index++) {
            if (index == data.length || data[index] == 0) {
                tokens.add(new String(data, start, index - start, StandardCharsets.ISO_8859_1));
                start = index + 1;
            }
        }
        return List.copyOf(tokens);
    }
}
