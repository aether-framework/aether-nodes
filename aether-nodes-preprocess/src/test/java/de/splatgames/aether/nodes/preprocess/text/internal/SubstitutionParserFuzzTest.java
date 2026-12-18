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

package de.splatgames.aether.nodes.preprocess.text.internal;

import com.code_intelligence.jazzer.api.FuzzedDataProvider;
import com.code_intelligence.jazzer.junit.FuzzTest;
import de.splatgames.aether.nodes.preprocess.text.SubstitutionSyntax;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Fuzzes bounded substitution parsing and replays named structural seeds.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class SubstitutionParserFuzzTest {

    /**
     * Standard fuzz syntax.
     */
    @NotNull
    private static final SubstitutionSyntax SYNTAX = SubstitutionSyntax.delimited("${", "}").withEscape("$${");

    /**
     * Directory containing named parser seeds.
     */
    @NotNull
    private static final Path SEED_DIRECTORY = Path.of(
            "src/test/resources/de/splatgames/aether/nodes/preprocess/text/internal/"
                    + "SubstitutionParserFuzzTestInputs/parsesBounded");

    @FuzzTest
    @DisplayName("every opening delimiter parses to ordered bounds inside its physical line")
    void parsesBounded(@NotNull final FuzzedDataProvider data) {
        verify(data.consumeRemainingAsAsciiString());
    }

    @Test
    @DisplayName("named seeds replay nested quoted unterminated and escaped shapes")
    void namedSeedsReachIntendedShapes() throws IOException {
        final SubstitutionParser.Result nested = first(readSeed("nested"));
        final SubstitutionParser.Result quoted = first(readSeed("quoted"));
        final SubstitutionParser.Result unterminated = first(readSeed("unterminated"));
        final SubstitutionParser.Result escape = first(readSeed("escape"));

        assertAll(
                () -> assertThat(nested).isInstanceOfSatisfying(SubstitutionParser.Invocation.class,
                        value -> assertThat(value.argumentCount()).isEqualTo(2)),
                () -> assertThat(quoted).isInstanceOfSatisfying(SubstitutionParser.Invocation.class,
                        value -> assertThat(value.argumentCount()).isEqualTo(2)),
                () -> assertThat(unterminated).isInstanceOf(SubstitutionParser.Unterminated.class),
                () -> assertThat(escape).isInstanceOfSatisfying(SubstitutionParser.Invocation.class,
                        value -> assertThat(value.argumentCount()).isEqualTo(2)));
    }

    /**
     * Verifies every opener against ordering, containment, and horizontal trimming invariants.
     *
     * @param text the arbitrary ASCII input
     */
    private static void verify(@NotNull final String text) {
        int search = 0;
        while (search < text.length()) {
            final int occurrence = text.indexOf("${", search);
            if (occurrence < 0) {
                return;
            }
            final int limit = lineLimit(text, occurrence);
            final SubstitutionParser.Result result = SubstitutionParser.parse(text, occurrence, limit, SYNTAX);
            assertThat(result.end()).isGreaterThan(occurrence).isLessThanOrEqualTo(limit);
            if (result instanceof SubstitutionParser.Unterminated unterminated) {
                assertThat(unterminated.nameStart()).isBetween(occurrence + 2, limit);
                assertThat(unterminated.nameEnd()).isBetween(unterminated.nameStart(), limit);
            } else if (result instanceof SubstitutionParser.Invocation invocation) {
                assertInvocation(text, occurrence, limit, invocation);
            }
            search = occurrence + 1;
        }
    }

    /**
     * Verifies one completed invocation's bounds and trimmed arguments.
     *
     * @param text the containing text
     * @param occurrence the opener offset
     * @param limit the physical-line limit
     * @param invocation the completed parse
     */
    private static void assertInvocation(@NotNull final String text,
            final int occurrence,
            final int limit,
            @NotNull final SubstitutionParser.Invocation invocation) {
        assertThat(invocation.nameStart()).isGreaterThanOrEqualTo(occurrence + 2);
        assertThat(invocation.nameEnd()).isBetween(invocation.nameStart(), invocation.end());
        assertThat(invocation.end()).isLessThanOrEqualTo(limit);
        int previous = invocation.nameEnd();
        for (int index = 0; index < invocation.argumentCount(); index++) {
            final int start = invocation.argumentStart(index);
            final int end = invocation.argumentEnd(index);
            assertThat(start).isGreaterThanOrEqualTo(previous).isLessThanOrEqualTo(end);
            assertThat(end).isLessThanOrEqualTo(invocation.end());
            if (start < end) {
                assertThat(text.charAt(start)).isNotIn(' ', '\t');
                assertThat(text.charAt(end - 1)).isNotIn(' ', '\t');
            }
            previous = end;
        }
    }

    /**
     * Returns the first line terminator or input end at or after an opener.
     *
     * @param text the input
     * @param start the opener offset
     * @return the exclusive parser limit
     */
    private static int lineLimit(@NotNull final String text, final int start) {
        int position = start;
        while (position < text.length()) {
            final char current = text.charAt(position);
            if (current == '\n' || current == '\r') {
                return position;
            }
            position++;
        }
        return text.length();
    }

    /**
     * Parses the first opener from a named seed after validating all of its openers.
     *
     * @param text the seed text
     * @return the first parse result
     */
    @NotNull
    private static SubstitutionParser.Result first(@NotNull final String text) {
        verify(text);
        final int occurrence = text.indexOf("${");
        return SubstitutionParser.parse(text, occurrence, lineLimit(text, occurrence), SYNTAX);
    }

    /**
     * Reads one named UTF-8 seed.
     *
     * @param name the seed name
     * @return its exact text
     * @throws IOException if the seed cannot be read
     */
    @NotNull
    private static String readSeed(@NotNull final String name) throws IOException {
        return Files.readString(SEED_DIRECTORY.resolve(name), StandardCharsets.UTF_8);
    }
}
