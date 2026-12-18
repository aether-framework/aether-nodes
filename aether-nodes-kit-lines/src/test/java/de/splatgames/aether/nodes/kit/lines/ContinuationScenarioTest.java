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

package de.splatgames.aether.nodes.kit.lines;

import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.kit.lines.shape.CommentSyntax;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies descriptive multi-line configurations assembled only from public continuation builders.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ContinuationScenarioTest {

    @Test
    @DisplayName("git-style values use terminal backslashes without inserted text")
    void readsGitStyleValues() {
        final BackslashContinuation continuation = BackslashContinuation.builder().build();
        final String text = String.join("\n", List.of(
                "name=alpha\\",
                "beta",
                "plain=one",
                "path=/usr/\\",
                "local/\\",
                "bin",
                "empty=\\",
                "",
                "tail=x",
                "pair=\\\\",
                "z",
                "one=1",
                "two=2\\",
                "continued",
                "last=3"));

        final ScenarioResult result = read(text, continuation);

        assertAll(
                () -> assertThat(result.texts()).containsExactly(
                        "name=alphabeta",
                        "plain=one",
                        "path=/usr/local/bin",
                        "empty=",
                        "tail=x",
                        "pair=\\z",
                        "one=1",
                        "two=2continued",
                        "last=3"),
                () -> assertThat(result.ranges()).containsExactly(
                        "1..2", "3..3", "4..6", "7..8", "9..9", "10..11", "12..12", "13..14", "15..15"));
    }

    @Test
    @DisplayName("systemd-style unit lines insert spaces, strip indentation and skip configured comments")
    void readsSystemdStyleUnitLines() {
        final BackslashContinuation continuation = BackslashContinuation.builder()
                .joiner(" ")
                .skipCommentLines(CommentSyntax.lineComments("#", ";"))
                .stripLeadingWhitespace(true)
                .build();
        final String text = String.join("\n", List.of(
                "[Unit]",
                "Description=Long\\",
                "# comment",
                "; another",
                "    service name",
                "After=network.target",
                "ExecStart=/bin/tool\\",
                "    --flag\\",
                "    value",
                "# standalone",
                "Environment=ONE=1\\",
                "# hidden",
                "    TWO=2",
                "Restart=always",
                "Empty=\\",
                ""));

        final ScenarioResult result = read(text, continuation);

        assertAll(
                () -> assertThat(result.texts()).containsExactly(
                        "[Unit]",
                        "Description=Long service name",
                        "After=network.target",
                        "ExecStart=/bin/tool --flag value",
                        "# standalone",
                        "Environment=ONE=1 TWO=2",
                        "Restart=always",
                        "Empty="),
                () -> assertThat(result.ranges()).containsExactly(
                        "1..1", "2..5", "6..6", "7..9", "10..10", "11..13", "14..14", "15..15"));
    }

    @Test
    @DisplayName("configparser-style indentation keeps rollback lines and joins deeper value pieces")
    void readsConfigparserStyleIndentation() {
        final IndentationContinuation continuation = IndentationContinuation.builder()
                .blankLines(IndentationContinuation.BlankLines.CONTINUE_IF_FOLLOWED)
                .commentLines(CommentSyntax.lineComments("#", ";"), IndentationContinuation.CommentLines.SKIP)
                .headPredicate(ContinuationScenarioTest::containsEquals)
                .build();
        final String text = String.join("\n", List.of(
                "[section]",
                "key = first",
                "  second",
                "# skipped",
                "  third",
                "",
                "",
                "other = one",
                "    deep",
                "  still",
                "# hold",
                "next = value",
                "  continuation",
                "    more",
                "tail",
                "quoted = x",
                "\tTabbed",
                "end = y"));

        final ScenarioResult result = read(text, continuation);

        assertAll(
                () -> assertThat(result.texts()).containsExactly(
                        "[section]",
                        "key = first\nsecond\nthird",
                        "",
                        "",
                        "other = one\ndeep\nstill",
                        "# hold",
                        "next = value\ncontinuation\nmore",
                        "tail",
                        "quoted = x\nTabbed",
                        "end = y"),
                () -> assertThat(result.ranges()).containsExactly(
                        "1..1", "2..5", "6..6", "7..7", "8..10", "11..11", "12..14", "15..15", "16..17",
                        "18..18"));
    }

    /**
     * Reads one complete scenario into literal-friendly text and physical-range lists.
     *
     * @param text the physical source
     * @param continuation the configured strategy
     * @return the ordered observation
     */
    @NotNull
    private static ScenarioResult read(@NotNull final String text,
            @NotNull final Continuation continuation
    ) {
        final SourceUnit unit = SourceUnit.standalone(SourceText.of("scenario.conf", text));
        final LogicalLineReader reader = LogicalLineReader.open(
                unit, continuation, LineLimits.defaults(), Diagnostics.create());
        final List<String> texts = new ArrayList<>();
        final List<String> ranges = new ArrayList<>();
        while (true) {
            final LogicalLine line = reader.next();
            if (line == null) {
                break;
            }
            texts.add(line.text());
            ranges.add((line.firstPhysicalLine() + 1) + ".." + (line.lastPhysicalLine() + 1));
        }
        return new ScenarioResult(List.copyOf(texts), List.copyOf(ranges));
    }

    /**
     * Tests whether one physical content range contains an equals sign.
     */
    private static boolean containsEquals(@NotNull final String text,
            final int start,
            final int contentEnd
    ) {
        final int equals = text.indexOf('=', start);
        return equals >= 0 && equals < contentEnd;
    }

    /**
     * Holds one scenario's ordered texts and one-based physical line ranges.
     *
     * @param texts the logical texts
     * @param ranges the inclusive physical line ranges
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record ScenarioResult(@NotNull List<String> texts, @NotNull List<String> ranges) {
    }
}
