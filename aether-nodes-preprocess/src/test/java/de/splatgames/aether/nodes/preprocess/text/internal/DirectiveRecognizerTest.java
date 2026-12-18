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

import de.splatgames.aether.nodes.preprocess.text.TextDirectiveSyntax;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies line-start recognition and bounded opaque-region state transitions.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class DirectiveRecognizerTest {

    @Test
    @DisplayName("line-start syntax recognizes only an adjacent ASCII directive name")
    void recognizesLineStartDirectives() {
        final DirectiveRecognizer recognizer = new DirectiveRecognizer(TextDirectiveSyntax.lineStart("@"));

        assertAll(
                () -> assertThat(recognizer.recognize("@define X", 0, 9,
                        DirectiveRecognizer.OpaqueState.outside()))
                        .isEqualTo(new DirectiveRecognizer.Recognition(1, 7)),
                () -> assertThat(recognizer.recognize("  \t@if x", 0, 8,
                        DirectiveRecognizer.OpaqueState.outside()))
                        .isEqualTo(new DirectiveRecognizer.Recognition(4, 6)),
                () -> assertThat(recognizer.recognize("@ define", 0, 8,
                        DirectiveRecognizer.OpaqueState.outside())).isNull(),
                () -> assertThat(recognizer.recognize("@1x", 0, 3,
                        DirectiveRecognizer.OpaqueState.outside())).isNull(),
                () -> assertThat(recognizer.recognize("x@if", 0, 4,
                        DirectiveRecognizer.OpaqueState.outside())).isNull(),
                () -> assertThat(recognizer.recognize(" @if", 0, 4,
                        DirectiveRecognizer.OpaqueState.outside())).isNull());
    }

    @Test
    @DisplayName("column-zero syntax rejects an indented prefix")
    void enforcesColumnZero() {
        final DirectiveRecognizer recognizer = new DirectiveRecognizer(TextDirectiveSyntax.columnZero("#"));

        assertThat(recognizer.recognize(" #if", 0, 4, DirectiveRecognizer.OpaqueState.outside())).isNull();
    }

    @Test
    @DisplayName("opaque regions suppress directives across physical lines")
    void tracksOpaqueRegionsAcrossLines() {
        final String text = "/* a\n@if\n*/ @if";
        final DirectiveRecognizer recognizer = new DirectiveRecognizer(
                TextDirectiveSyntax.lineStart("@").withOpaqueRegion("/*", "*/"));
        final DirectiveRecognizer.ScanResult first = recognizer.scan(
                text, 0, 5, DirectiveRecognizer.OpaqueState.outside());
        final DirectiveRecognizer.ScanResult second = recognizer.scan(text, 5, 9, first.state());
        final DirectiveRecognizer.ScanResult third = recognizer.scan(text, 9, text.length(), second.state());

        assertAll(
                () -> assertThat(first.state().isInside()).isTrue(),
                () -> assertThat(recognizer.recognize(text, 5, 8, first.state())).isNull(),
                () -> assertThat(second.state().isInside()).isTrue(),
                () -> assertThat(recognizer.recognize(text, 9, text.length(), second.state())).isNull(),
                () -> assertThat(third.state()).isEqualTo(DirectiveRecognizer.OpaqueState.outside()));
    }

    @Test
    @DisplayName("the first declared opaque region wins ties")
    void resolvesOpaqueOpenTiesByDeclarationOrder() {
        final DirectiveRecognizer recognizer = new DirectiveRecognizer(TextDirectiveSyntax.lineStart("@")
                .withOpaqueRegion("/*", "one")
                .withOpaqueRegion("/*", "two"));

        final DirectiveRecognizer.ScanResult result = recognizer.scan(
                "/* two", 0, 6, DirectiveRecognizer.OpaqueState.outside());

        assertThat(result.state()).isEqualTo(new DirectiveRecognizer.OpaqueState(0));
    }

    @Test
    @DisplayName("significant text excludes horizontal space terminators and opaque contents")
    void classifiesSignificantText() {
        final DirectiveRecognizer recognizer = new DirectiveRecognizer(
                TextDirectiveSyntax.lineStart("@").withOpaqueRegion("/*", "*/"));

        assertAll(
                () -> assertThat(recognizer.scan("  /* c */ \t\n", 0, 12,
                        DirectiveRecognizer.OpaqueState.outside()).significantText()).isFalse(),
                () -> assertThat(recognizer.scan("x\n", 0, 2,
                        DirectiveRecognizer.OpaqueState.outside()).significantText()).isTrue());
    }

    @Test
    @DisplayName("rejects an opaque state for a region not configured by the syntax")
    void rejectsUnknownOpaqueState() {
        final DirectiveRecognizer recognizer = new DirectiveRecognizer(TextDirectiveSyntax.lineStart("@"));

        assertThatIllegalArgumentException()
                .isThrownBy(() -> recognizer.scan("x", 0, 1, new DirectiveRecognizer.OpaqueState(0)));
    }
}
