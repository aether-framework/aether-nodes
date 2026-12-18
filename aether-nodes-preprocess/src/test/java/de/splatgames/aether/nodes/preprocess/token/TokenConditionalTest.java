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

package de.splatgames.aether.nodes.preprocess.token;

import de.splatgames.aether.nodes.preprocess.DirectiveOccurrence;
import de.splatgames.aether.nodes.source.Span;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies conditional structure and reporting in token preprocessing units.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class TokenConditionalTest {

    @Test
    @DisplayName("if elif else selects one branch and reports exact inactive ranges")
    void selectsConditionalBranch() {
        final String source = "#if 0\nx\n#elif 1\ny\n#else\nz\n#endif\n";
        final MiniCpp.Run run = MiniCpp.run(MiniCpp.directiveBuilder(), source, Map.of());
        final List<Span> inactive = run.output().report().inactiveRanges();
        final List<DirectiveOccurrence> directives = run.output().report().directives();

        assertAll(
                () -> assertThat(MiniCpp.spellings(run.output())).isEqualTo("y"),
                () -> assertThat(MiniCpp.codes(run.diagnostics())).isEmpty(),
                () -> assertThat(inactive).extracting(Span::start, Span::end)
                        .containsExactly(tuple(6, 8), tuple(24, 26)),
                () -> assertThat(directives).extracting(
                                DirectiveOccurrence::name, DirectiveOccurrence::executed)
                        .containsExactly(
                                tuple("if", true), tuple("elif", true),
                                tuple("else", true), tuple("endif", true)));
    }

    @Test
    @DisplayName("CRLF conditional skipping records exactly the inactive source line")
    void recordsCrLfInactiveRange() {
        final String source = "#if 0\r\nx\r\n#endif\r\n";
        final MiniCpp.Run run = MiniCpp.run(MiniCpp.directiveBuilder(), source, Map.of());

        assertAll(
                () -> assertThat(MiniCpp.spellings(run.output())).isEmpty(),
                () -> assertThat(MiniCpp.codes(run.diagnostics())).isEmpty(),
                () -> assertThat(run.output().report().inactiveRanges()).extracting(Span::start, Span::end)
                        .containsExactly(tuple(7, 10)));
    }

    @Test
    @DisplayName("conditional directives in skipped groups maintain structure without evaluation")
    void recordsSkippedNestedConditionals() {
        final MiniCpp.Run run = MiniCpp.run(
                MiniCpp.directiveBuilder(),
                "#if 0\n#if 1 / 0\nbad\n#endif\n#else\nok\n#endif", Map.of());

        assertAll(
                () -> assertThat(MiniCpp.spellings(run.output())).isEqualTo("ok"),
                () -> assertThat(MiniCpp.codes(run.diagnostics())).isEmpty(),
                () -> assertThat(run.output().report().directives()).extracting(
                                DirectiveOccurrence::name, DirectiveOccurrence::executed)
                        .containsExactly(
                                tuple("if", true), tuple("if", false), tuple("endif", false),
                                tuple("else", true), tuple("endif", true)));
    }

    @Test
    @DisplayName("inactive source suppresses handlers, expression parsing, and lexer diagnostics")
    void suppressesAllInactiveSourceEffects() {
        final MiniCpp.Run run = MiniCpp.run(
                MiniCpp.directiveBuilder(),
                "#if 0\n#include \"missing.h\"\n#bogus\n#if garbage (((\n"
                        + "\"unterminated\n#endif\n#endif\nok",
                Map.of());

        assertAll(
                () -> assertThat(MiniCpp.spellings(run.output())).isEqualTo("ok"),
                () -> assertThat(MiniCpp.codes(run.diagnostics())).isEmpty(),
                () -> assertThat(run.output().diagnostics()).isEmpty(),
                () -> assertThat(run.output().report().includes()).isEmpty());
    }

    @Test
    @DisplayName("elif evaluates only when no earlier branch has been selected")
    void evaluatesOnlyReachableElifExpressions() {
        final MiniCpp.Run live = MiniCpp.run(
                MiniCpp.directiveBuilder(),
                "#if 0\nno\n#elif 1 / 0\nbad\n#endif", Map.of());
        final MiniCpp.Run dead = MiniCpp.run(
                MiniCpp.directiveBuilder(),
                "#if 1\nyes\n#elif 1 / 0\nbad\n#endif", Map.of());
        final MiniCpp.Run empty = MiniCpp.run(
                MiniCpp.directiveBuilder(),
                "#define E\n#if E\nbad\n#endif", Map.of());

        assertAll(
                () -> assertThat(MiniCpp.codes(live.diagnostics())).containsExactly("AN0427"),
                () -> assertThat(MiniCpp.spellings(live.output())).isEmpty(),
                () -> assertThat(MiniCpp.codes(dead.diagnostics())).isEmpty(),
                () -> assertThat(MiniCpp.spellings(dead.output())).isEqualTo("yes"),
                () -> assertThat(MiniCpp.codes(empty.diagnostics())).containsExactly("AN0425"));
    }

    @Test
    @DisplayName("ifdef and ifndef use the live macro environment")
    void evaluatesDefinitionQueries() {
        final MiniCpp.Run run = MiniCpp.run(
                MiniCpp.directiveBuilder(),
                "#define X 1\n#ifdef X\na\n#endif\n#undef X\n#ifndef X\nb\n#endif", Map.of());

        assertAll(
                () -> assertThat(MiniCpp.spellings(run.output())).isEqualTo("a b"),
                () -> assertThat(MiniCpp.codes(run.diagnostics())).isEmpty());
    }

    @Test
    @DisplayName("malformed defined-family arguments and trailing structure text report exact codes")
    void reportsConditionalArgumentProblems() {
        final MiniCpp.Run invalid = MiniCpp.run(
                MiniCpp.directiveBuilder(), "#ifdef 3\nbad\n#endif", Map.of());
        final MiniCpp.Run extra = MiniCpp.run(
                MiniCpp.directiveBuilder(),
                "#define X\n#ifdef X extra\nyes\n#endif junk", Map.of());
        final MiniCpp.Run duplicateElse = MiniCpp.run(
                MiniCpp.directiveBuilder(),
                "#if 0\nno\n#else\nyes\n#else\nno\n#endif", Map.of());

        assertAll(
                () -> assertThat(MiniCpp.codes(invalid.diagnostics())).containsExactly("AN0430"),
                () -> assertThat(MiniCpp.spellings(invalid.output())).isEmpty(),
                () -> assertThat(MiniCpp.codes(extra.diagnostics()))
                        .containsExactly("AN0431", "AN0431"),
                () -> assertThat(MiniCpp.spellings(extra.output())).isEqualTo("yes"),
                () -> assertThat(MiniCpp.codes(duplicateElse.diagnostics())).containsExactly("AN0422"));
    }

    @Test
    @DisplayName("conditional stacks are isolated at included-unit boundaries")
    void isolatesConditionalStacksAcrossIncludes() {
        final MiniCpp.Run run = MiniCpp.run(
                MiniCpp.directiveBuilder(),
                "#include \"open.h\"\n#endif\nafter",
                Map.of("/open.h", "#if 1\ninside"));

        assertAll(
                () -> assertThat(MiniCpp.spellings(run.output())).isEqualTo("inside after"),
                () -> assertThat(MiniCpp.codes(run.diagnostics()))
                        .containsExactly("AN0423", "AN0421"));
    }

    @Test
    @DisplayName("conditional nesting overflow remains balanced through matching endif directives")
    void recoversFromConditionalNestingOverflow() {
        final String source = "#if 1\n".repeat(513)
                + "inside\n"
                + "#endif\n".repeat(513)
                + "after";
        final MiniCpp.Run run = MiniCpp.run(MiniCpp.directiveBuilder(), source, Map.of());

        assertAll(
                () -> assertThat(MiniCpp.codes(run.diagnostics())).containsExactly("AN0424"),
                () -> assertThat(MiniCpp.spellings(run.output())).endsWith("after"));
    }

    @Test
    @DisplayName("unclosed and misplaced conditional directives retain standard diagnostics")
    void reportsConditionalStructureErrors() {
        final MiniCpp.Run misplaced = MiniCpp.run(
                MiniCpp.directiveBuilder(), "#else\nx\n#endif", Map.of());
        final MiniCpp.Run unclosed = MiniCpp.run(
                MiniCpp.directiveBuilder(), "#if 1\nx", Map.of());

        assertAll(
                () -> assertThat(MiniCpp.codes(misplaced.diagnostics()))
                        .containsExactly("AN0421", "AN0421"),
                () -> assertThat(MiniCpp.codes(unclosed.diagnostics())).containsExactly("AN0423"));
    }
}
