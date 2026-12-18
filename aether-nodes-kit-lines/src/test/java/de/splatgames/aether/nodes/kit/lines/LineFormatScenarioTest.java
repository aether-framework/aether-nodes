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
import de.splatgames.aether.nodes.kit.lines.shape.ClassifiedLine;
import de.splatgames.aether.nodes.kit.lines.shape.CommentSyntax;
import de.splatgames.aether.nodes.kit.lines.shape.EntrySyntax;
import de.splatgames.aether.nodes.kit.lines.shape.LineShape;
import de.splatgames.aether.nodes.kit.lines.shape.QuotedValues;
import de.splatgames.aether.nodes.kit.lines.shape.SectionSyntax;
import de.splatgames.aether.nodes.lex.literal.EscapeSyntax;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Exercises representative git-style, systemd-style and configparser-style line formats end to end.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class LineFormatScenarioTest {

    @Test
    @DisplayName("git-style sections quoted values and backslash continuations retain their configured semantics")
    void readsGitStyleFixture() {
        final CommentSyntax comments = comments();
        final SectionSyntax sections = SectionSyntax.builder().quotedQualifier('"', '\\').build();
        final EntrySyntax entries = EntrySyntax.builder()
                .delimiter("=")
                .quotes("\"")
                .quoteEscape('\\')
                .inlineComments(comments)
                .build();
        final LineFormat format = LineFormat.builder()
                .continuation(Continuation.backslash())
                .comments(comments)
                .sections(sections)
                .entries(entries)
                .build();
        final String text = """
                # repository
                [core]
                editor = vim
                [user "Ada"]
                name = "Ada\\tLovelace"
                email = ada@example.test
                [alias]
                co = checkout
                lg = log --oneline \\
                    --decorate
                ; end

                """;
        final Diagnostics diagnostics = Diagnostics.create();
        final List<ClassifiedLine> lines = format.readAll(
                SourceUnit.standalone(SourceText.of("git.conf", text)), diagnostics);
        final EscapeSyntax escapes = EscapeSyntax.none()
                .withSimple('"', '"')
                .withSimple('\\', '\\')
                .withSimple('t', '\t')
                .withSimple('n', '\n');

        final String dump = dump(lines, escapes, diagnostics);

        assertAll(
                () -> assertThat(dump).isEqualTo("""
                        0 comment repository
                        1 section core
                        2 entry editor=vim
                        3 section user qualifier=Ada
                        4 entry name=Ada<TAB>Lovelace
                        5 entry email=ada@example.test
                        6 section alias
                        7 entry co=checkout
                        8 entry lg=log --oneline     --decorate
                        9 comment end
                        10 blank
                        """),
                () -> assertThat(diagnostics.finish().all()).isEmpty());
    }

    @Test
    @DisplayName("systemd-style joins with spaces strips following indentation and skips configured comment lines")
    void readsSystemdStyleFixture() {
        final CommentSyntax comments = CommentSyntax.lineComments("#", ";");
        final BackslashContinuation continuation = BackslashContinuation.builder()
                .joiner(" ")
                .skipCommentLines(comments)
                .stripLeadingWhitespace(true)
                .build();
        final LineFormat format = LineFormat.builder()
                .continuation(continuation)
                .comments(comments)
                .sections(SectionSyntax.brackets())
                .entries(EntrySyntax.delimiters("="))
                .build();
        final String text = """
                # unit
                [Service]
                ExecStart=/usr/bin/tool\\
                    --flag
                Description=hello\\
                # skipped while open
                    world
                Restart=on-failure
                [Install]
                WantedBy=multi-user.target
                ; end

                """;
        final Diagnostics diagnostics = Diagnostics.create();
        final List<ClassifiedLine> lines = format.readAll(
                SourceUnit.standalone(SourceText.of("unit.service", text)), diagnostics);

        final String dump = dump(lines, EscapeSyntax.none(), diagnostics);

        assertAll(
                () -> assertThat(dump).isEqualTo("""
                        0 comment unit
                        1 section Service
                        2 entry ExecStart=/usr/bin/tool --flag
                        3 entry Description=hello world
                        4 entry Restart=on-failure
                        5 section Install
                        6 entry WantedBy=multi-user.target
                        7 comment end
                        8 blank
                        """),
                () -> assertThat(diagnostics.finish().all()).isEmpty());
    }

    @Test
    @DisplayName("configparser-style indentation preserves joiners and recognizes comments only after whitespace")
    void readsConfigparserStyleFixture() {
        final CommentSyntax comments = comments();
        final EntrySyntax entries = EntrySyntax.builder()
                .delimiter("=")
                .delimiter(":")
                .bareKeys(EntrySyntax.BareKeys.ALLOW)
                .inlineComments(comments)
                .build();
        final IndentationContinuation continuation = IndentationContinuation.builder()
                .blankLines(IndentationContinuation.BlankLines.CONTINUE_IF_FOLLOWED)
                .build();
        final LineFormat format = LineFormat.builder()
                .continuation(continuation)
                .comments(comments)
                .sections(SectionSyntax.brackets())
                .entries(entries)
                .build();
        final String text = """
                [server]
                host = example.org
                paths =
                  /srv/a
                  /srv/b
                flag
                url: http://h/#x
                note = one ; comment
                [other]
                key = value
                # end

                """;
        final Diagnostics diagnostics = Diagnostics.create();
        final List<ClassifiedLine> lines = format.readAll(
                SourceUnit.standalone(SourceText.of("app.ini", text)), diagnostics);

        final String dump = dump(lines, EscapeSyntax.none(), diagnostics);

        assertAll(
                () -> assertThat(dump).isEqualTo("""
                        0 section server
                        1 entry host=example.org
                        2 entry paths=<LF>/srv/a<LF>/srv/b
                        3 entry flag=<bare>
                        4 entry url=http://h/#x
                        5 entry note=one comment=; comment
                        6 section other
                        7 entry key=value
                        8 comment end
                        9 blank
                        """),
                () -> assertThat(diagnostics.finish().all()).isEmpty());
    }

    /**
     * Creates the shared full-line and after-whitespace inline comment fixture.
     *
     * @return an immutable comment syntax
     */
    @NotNull
    private static CommentSyntax comments() {
        return CommentSyntax.builder()
                .lineComment("#")
                .lineComment(";")
                .inlineComment("#", CommentSyntax.InlineRule.AFTER_WHITESPACE)
                .inlineComment(";", CommentSyntax.InlineRule.AFTER_WHITESPACE)
                .build();
    }

    /**
     * Renders shape ranges as selected text for a compact literal scenario oracle.
     *
     * @param lines the classified lines
     * @param escapes the value escape syntax
     * @param diagnostics the collector used by quote decoding
     * @return one stable line per classified shape
     */
    @NotNull
    private static String dump(@NotNull final List<ClassifiedLine> lines,
            @NotNull final EscapeSyntax escapes,
            @NotNull final Diagnostics diagnostics
    ) {
        final StringBuilder result = new StringBuilder();
        for (final ClassifiedLine line : lines) {
            result.append(line.line().index()).append(' ');
            switch (line.shape()) {
                case LineShape.Blank _ -> result.append("blank");
                case LineShape.Comment comment -> result.append("comment ").append(line.text(comment.body()));
                case LineShape.Section section -> {
                    result.append("section ").append(line.text(section.name()));
                    if (section.qualifier() != null) {
                        result.append(" qualifier=").append(line.text(section.qualifier()));
                    }
                }
                case LineShape.Entry entry -> {
                    result.append("entry ").append(line.text(entry.key())).append('=');
                    if (entry.value() == null) {
                        result.append("<bare>");
                    } else {
                        final String value = QuotedValues.unquote(
                                line, entry.value(), "\"", escapes, diagnostics);
                        result.append(value.replace("\t", "<TAB>").replace("\n", "<LF>"));
                    }
                    if (entry.comment() != null) {
                        result.append(" comment=").append(line.text(entry.comment()));
                    }
                }
                case LineShape.Unrecognized unrecognized ->
                        result.append("unrecognized ").append(line.text(unrecognized.content()));
            }
            result.append('\n');
        }
        return result.toString();
    }
}
