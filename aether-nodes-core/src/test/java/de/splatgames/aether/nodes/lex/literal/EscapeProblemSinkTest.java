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

package de.splatgames.aether.nodes.lex.literal;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies synchronous sink ordering and exception propagation.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class EscapeProblemSinkTest {

    @Test
    @DisplayName("a lambda sink receives ascending non-overlapping reports before decoding returns")
    void receivesReportsInOrder() {
        final List<String> reports = new ArrayList<>();
        final String input = "\\q\\u12\\";

        final String output = Escapes.decode(input, 0, input.length(), EscapeSyntax.javaLike(),
                (start, end, problem) -> reports.add(problem + " " + start + ".." + end));

        assertAll(
                () -> assertThat(output).isEqualTo("\\q\\u12\\"),
                () -> assertThat(reports).containsExactly(
                        "UNKNOWN_ESCAPE 0..2",
                        "INVALID_HEX 2..6",
                        "DANGLING_ESCAPE 6..7"));
    }

    @Test
    @DisplayName("an exception from the second sink call aborts decoding after the first report")
    void propagatesSinkException() {
        final List<String> delivered = new ArrayList<>();
        final EscapeProblemSink sink = (start, end, problem) -> {
            if (!delivered.isEmpty()) {
                throw new IllegalStateException("stop after first report");
            }
            delivered.add(problem + " " + start + ".." + end);
        };
        final String input = "\\q\\u12\\";

        assertAll(
                () -> assertThatThrownBy(() -> Escapes.decode(
                                input, 0, input.length(), EscapeSyntax.javaLike(), sink))
                        .isInstanceOf(IllegalStateException.class)
                        .hasMessage("stop after first report"),
                () -> assertThat(delivered).containsExactly("UNKNOWN_ESCAPE 0..2"));
    }
}
