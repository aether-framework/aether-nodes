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

package de.splatgames.aether.nodes.format;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.Arrays;
import java.util.LinkedList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies factory structure, shared values, copying, and null contracts.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class DocsTest {

    @Test
    @DisplayName("stateless factories return their shared identities")
    void statelessFactoriesAreShared() {
        assertAll(
                () -> assertThat(Docs.empty()).isSameAs(Docs.empty()),
                () -> assertThat(Docs.text("")).isSameAs(Docs.empty()),
                () -> assertThat(Docs.line()).isSameAs(Docs.line()),
                () -> assertThat(Docs.softLine()).isSameAs(Docs.softLine()),
                () -> assertThat(Docs.hardLine()).isSameAs(Docs.hardLine()),
                () -> assertThat(Docs.literalLine()).isSameAs(Docs.literalLine()),
                () -> assertThat(Docs.lineSuffixBoundary()).isSameAs(Docs.lineSuffixBoundary()),
                () -> assertThat(Docs.breakParent()).isSameAs(Docs.breakParent()));
    }

    @Test
    @DisplayName("varargs wrappers unwrap exactly one element and wrap every other length")
    void varargsWrappersPreserveRequestedShape() {
        final Doc value = Docs.text("x");
        assertAll(
                () -> assertThat(Docs.group(value)).isEqualTo(new Doc.Group(value, false, null)),
                () -> assertThat(((Doc.Group) Docs.group()).contents())
                        .isEqualTo(new Doc.Concat(List.of())),
                () -> assertThat(((Doc.Group) Docs.group(value, value)).contents())
                        .isEqualTo(new Doc.Concat(List.of(value, value))),
                () -> assertThat(((Doc.Indent) Docs.indent(value)).contents()).isSameAs(value),
                () -> assertThat(((Doc.Align) Docs.align(2, value)).contents()).isSameAs(value),
                () -> assertThat(((Doc.Group) Docs.breakingGroup(value)).shouldBreak()).isTrue(),
                () -> assertThat(((Doc.Group) Docs.group(GroupId.create("g"), value)).contents()).isSameAs(value));
    }

    @Test
    @DisplayName("explicit concat always creates a concat of exactly the supplied parts")
    void concatAlwaysBuildsConcat() {
        final Doc value = Docs.text("x");
        assertAll(
                () -> assertThat(Docs.concat()).isEqualTo(new Doc.Concat(List.of())),
                () -> assertThat(Docs.concat(value)).isEqualTo(new Doc.Concat(List.of(value))),
                () -> assertThat(Docs.concat(List.of(value, Docs.empty())))
                        .isEqualTo(new Doc.Concat(List.of(value, Docs.empty()))));
    }

    @Test
    @Timeout(60)
    @SuppressWarnings("JdkObsolete")
    @DisplayName("list factories copy one hundred thousand linked-list parts linearly")
    void listFactoriesCopyLinkedListsLinearly() {
        final List<Doc> parts = new LinkedList<>();
        for (int index = 0; index < 100_000; index++) {
            parts.add(Docs.text("x"));
        }

        assertAll(
                () -> assertThat(((Doc.Concat) Docs.concat(parts)).parts()).hasSize(100_000),
                () -> assertThat(((Doc.Fill) Docs.fill(parts)).parts()).hasSize(100_000),
                () -> assertThat(((Doc.Concat) Docs.join(Docs.line(), parts)).parts()).hasSize(199_999));
    }

    @Test
    @DisplayName("literal text converts CR LF and CRLF to one literal line each")
    void literalTextSplitsPhysicalTerminators() {
        assertAll(
                () -> assertThat(Docs.literalText("a")).isEqualTo(Docs.text("a")),
                () -> assertThat(Docs.literalText("a\nb")).isEqualTo(new Doc.Concat(List.of(
                        Docs.text("a"), Docs.literalLine(), Docs.text("b")))),
                () -> assertThat(Docs.literalText("a\r\nb")).isEqualTo(new Doc.Concat(List.of(
                        Docs.text("a"), Docs.literalLine(), Docs.text("b")))),
                () -> assertThat(Docs.literalText("a\rb")).isEqualTo(new Doc.Concat(List.of(
                        Docs.text("a"), Docs.literalLine(), Docs.text("b")))),
                () -> assertThat(Docs.literalText("a\r\n\nb")).isEqualTo(new Doc.Concat(List.of(
                        Docs.text("a"), Docs.literalLine(), Docs.literalLine(), Docs.text("b")))),
                () -> assertThat(Docs.literalText("a\n")).isEqualTo(new Doc.Concat(List.of(
                        Docs.text("a"), Docs.literalLine()))),
                () -> assertThat(Docs.literalText("\n")).isEqualTo(new Doc.Concat(List.of(Docs.literalLine()))),
                () -> assertThat(Docs.literalText("")).isSameAs(Docs.empty()));
    }

    @Test
    @DisplayName("join reuses one separator and always returns a concat")
    void joinBuildsExactSequence() {
        final Doc separator = Docs.text(",");
        final Doc first = Docs.text("a");
        final Doc second = Docs.text("b");
        final Doc third = Docs.text("c");
        assertAll(
                () -> assertThat(Docs.join(separator, List.of())).isEqualTo(new Doc.Concat(List.of())),
                () -> assertThat(Docs.join(separator, List.of(first)))
                        .isEqualTo(new Doc.Concat(List.of(first))),
                () -> assertThat(Docs.join(separator, List.of(first, second, third)))
                        .isEqualTo(new Doc.Concat(List.of(first, separator, second, separator, third))),
                () -> assertThat(((Doc.Concat) Docs.join(separator, List.of(first, second))).parts().get(1))
                        .isSameAs(separator));
    }

    @Test
    @DisplayName("bracketed builds the documented group shape")
    void bracketedBuildsExactShape() {
        final Doc contents = Docs.text("body");
        final Doc expected = new Doc.Group(new Doc.Concat(List.of(
                Docs.text("("),
                new Doc.Indent(new Doc.Concat(List.of(Docs.softLine(), contents))),
                Docs.softLine(),
                Docs.text(")"))), false, null);

        assertThat(Docs.bracketed("(", contents, ")")).isEqualTo(expected);
    }

    @Test
    @DisplayName("factories reject null arrays lists elements and named arguments")
    void factoriesRejectNullsWithNames() {
        assertAll(
                () -> assertThatNullPointerException().isThrownBy(() -> Docs.text(null)).withMessage("text"),
                () -> assertThatNullPointerException().isThrownBy(() -> Docs.literalText(null))
                        .withMessage("multiLine"),
                () -> assertThatNullPointerException().isThrownBy(() -> Docs.concat((Doc[]) null))
                        .withMessage("parts"),
                () -> assertThatNullPointerException().isThrownBy(() -> Docs.concat(Docs.empty(), null))
                        .withMessage("parts[1] is null"),
                () -> assertThatNullPointerException().isThrownBy(() -> Docs.group((Doc[]) null))
                        .withMessage("contents"),
                () -> assertThatNullPointerException().isThrownBy(() -> Docs.indent(Docs.empty(), null))
                        .withMessage("contents[1] is null"),
                () -> assertThatNullPointerException().isThrownBy(() -> Docs.fill(Arrays.asList(Docs.empty(), null)))
                        .withMessage("parts[1] is null"),
                () -> assertThatNullPointerException().isThrownBy(() -> Docs.join(null, List.of()))
                        .withMessage("separator"),
                () -> assertThatNullPointerException().isThrownBy(() -> Docs.join(Docs.empty(), null))
                        .withMessage("docs"),
                () -> assertThatNullPointerException().isThrownBy(() -> Docs.ifBreak(null, Docs.empty()))
                        .withMessage("breakContents"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> Docs.ifBreak(Docs.empty(), Docs.empty(), null))
                        .withMessage("group"),
                () -> assertThatNullPointerException().isThrownBy(() -> Docs.bracketed(null, Docs.empty(), "]"))
                        .withMessage("open"),
                () -> assertThatNullPointerException().isThrownBy(() -> Docs.bracketed("[", null, "]"))
                        .withMessage("contents"),
                () -> assertThatNullPointerException().isThrownBy(() -> Docs.bracketed("[", Docs.empty(), null))
                        .withMessage("close"));
    }

    @Test
    @DisplayName("bracketed rejects line terminators through text validation")
    void bracketedRejectsLineTerminators() {
        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> Docs.bracketed("(\n", Docs.empty(), ")"))
                        .withMessage("text must not contain a line terminator: index 1"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> Docs.bracketed("(", Docs.empty(), "\r)"))
                        .withMessage("text must not contain a line terminator: index 0"));
    }
}
