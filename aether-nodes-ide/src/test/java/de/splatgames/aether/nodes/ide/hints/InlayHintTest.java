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
package de.splatgames.aether.nodes.ide.hints;

import de.splatgames.aether.nodes.ide.navigation.Markup;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

/**
 * Verifies the parts, the limits and the equality of one inlay hint.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class InlayHintTest {

    @Test
    @DisplayName("each factory sets its kind, and only a parameter name has a gap behind it")
    void factories() {
        final InlayHint other = InlayHint.of(3, "= 300 s");
        final InlayHint type = InlayHint.type(0, ": int");
        final InlayHint parameter = InlayHint.parameter(7, "value:");

        assertThat(other.offset()).isEqualTo(3);
        assertThat(other.label()).isEqualTo("= 300 s");
        assertThat(other.kind()).isSameAs(InlayHintKind.OTHER);
        assertThat(other.hasPaddingBefore()).isFalse();
        assertThat(other.hasPaddingAfter()).isFalse();
        assertThat(other.tooltip()).isNull();
        assertThat(other.data()).isNull();
        assertThat(type.kind()).isSameAs(InlayHintKind.TYPE);
        assertThat(type.hasPaddingAfter()).isFalse();
        assertThat(parameter.kind()).isSameAs(InlayHintKind.PARAMETER);
        assertThat(parameter.hasPaddingBefore()).isFalse();
        assertThat(parameter.hasPaddingAfter()).isTrue();
    }

    @Test
    @DisplayName("a copy changes one part, keeps the others and leaves the original alone")
    void copies() {
        final InlayHint plain = InlayHint.type(4, ": int");
        final Markup tooltip = Markup.markdown("**int**");

        final InlayHint full = plain.withTooltip(tooltip).withData("4").withPadding(true, false);

        assertThat(full.offset()).isEqualTo(4);
        assertThat(full.label()).isEqualTo(": int");
        assertThat(full.kind()).isSameAs(InlayHintKind.TYPE);
        assertThat(full.hasPaddingBefore()).isTrue();
        assertThat(full.hasPaddingAfter()).isFalse();
        assertThat(full.tooltip()).isEqualTo(tooltip);
        assertThat(full.data()).isEqualTo("4");
        assertThat(full.withOffset(7)).isEqualTo(
                InlayHint.type(7, ": int").withTooltip(tooltip).withData("4").withPadding(true, false));
        assertThat(full.withPadding(false, true).data()).isEqualTo("4");
        assertThat(full.withPadding(false, true).tooltip()).isEqualTo(tooltip);
        assertThat(plain).isEqualTo(InlayHint.type(4, ": int"));
    }

    @Test
    @DisplayName("a label of 120 units stays, a longer one ends with an ellipsis and never with half an emoji")
    void shortensLabels() {
        assertThat(InlayHint.of(0, "x".repeat(120)).label()).isEqualTo("x".repeat(120));
        assertThat(InlayHint.of(0, "x".repeat(121)).label()).isEqualTo("x".repeat(119) + "\u2026");
        assertThat(InlayHint.type(0, "x".repeat(118) + "\uD83D\uDE00" + "y").label())
                .isEqualTo("x".repeat(118) + "\u2026");
        assertThat(InlayHint.type(0, "x".repeat(117) + "\uD83D\uDE00" + "yy").label())
                .isEqualTo("x".repeat(117) + "\uD83D\uDE00" + "\u2026");
        assertThat(InlayHint.parameter(0, "x".repeat(118) + "\uD83D\uDE00").label())
                .as("exactly 120 units").endsWith("\uD83D\uDE00");
    }

    @Test
    @DisplayName("line breaks and control characters in a label become one space, before the label is shortened")
    void joinsLines() {
        for (final String broken : List.of("a\nb", "a\rb", "a\r\nb", "a\n\n\tb", "a\u2028b", "a\u2029b", "a\u0085b",
                "a\tb")) {
            assertThat(InlayHint.parameter(0, broken).label()).isEqualTo("a b");
        }
        assertThat(InlayHint.type(0, ": {\n  a: int\n}\n").label()).isEqualTo(": {   a: int }");
        assertThat(InlayHint.of(0, "x".repeat(119) + "\r\n").label()).isEqualTo("x".repeat(119));
        assertThat(InlayHint.of(0, "x".repeat(118) + "\r\ny").label()).isEqualTo("x".repeat(118) + " y");
        assertThat(InlayHint.of(0, "x".repeat(200) + "\n").label()).isEqualTo("x".repeat(119) + "\u2026");
    }

    @Test
    @DisplayName("a negative offset, a label without text and long data are refused")
    void rejectsInvalidParts() {
        assertThatIllegalArgumentException().isThrownBy(() -> InlayHint.of(-1, "a"))
                .withMessage("the offset of an inlay hint is not negative, but it is -1");
        assertThatIllegalArgumentException().isThrownBy(() -> InlayHint.of(0, "a").withOffset(-1))
                .withMessage("the offset of an inlay hint is not negative, but it is -1");
        for (final String blank : List.of("", " ", "\t", "\r\n")) {
            assertThatIllegalArgumentException().isThrownBy(() -> InlayHint.type(0, blank))
                    .withMessage("the label of an inlay hint is not blank");
        }
        assertThat(InlayHint.of(0, "a").withData("d".repeat(4_096)).data()).hasSize(4_096);
        assertThatIllegalArgumentException().isThrownBy(() -> InlayHint.of(0, "a").withData("d".repeat(4_097)))
                .withMessage("the data of an inlay hint has 4097 units, more than 4096");
        assertThatNullPointerException().isThrownBy(() -> InlayHint.of(0, null)).withMessage("label");
        assertThatNullPointerException().isThrownBy(() -> InlayHint.type(0, null)).withMessage("label");
        assertThatNullPointerException().isThrownBy(() -> InlayHint.parameter(0, null)).withMessage("label");
        assertThatNullPointerException().isThrownBy(() -> InlayHint.of(0, "a").withData(null)).withMessage("value");
        assertThatNullPointerException().isThrownBy(() -> InlayHint.of(0, "a").withTooltip(null))
                .withMessage("markup");
    }

    @Test
    @DisplayName("two hints are equal only when every part is, and hints of one place still hash apart")
    void equality() {
        final InlayHint hint = InlayHint.of(1, "a").withTooltip(Markup.plaintext("t")).withData("d");
        final InlayHint same = InlayHint.of(1, "a").withTooltip(Markup.plaintext("t")).withData("d");

        assertThat(hint).isEqualTo(same).hasSameHashCodeAs(same).isNotEqualTo(null).isNotEqualTo("a");
        assertThat(List.of(
                InlayHint.of(2, "a").withTooltip(Markup.plaintext("t")).withData("d"),
                InlayHint.of(1, "b").withTooltip(Markup.plaintext("t")).withData("d"),
                InlayHint.type(1, "a").withTooltip(Markup.plaintext("t")).withData("d"),
                hint.withTooltip(Markup.markdown("t")),
                hint.withData("e"),
                hint.withPadding(true, false),
                hint.withPadding(false, true))).doesNotContain(hint).doesNotHaveDuplicates();
        final Set<Integer> hashes = new HashSet<>();
        for (int index = 0; index < 1_000; index++) {
            hashes.add(InlayHint.type(0, ": T" + index).hashCode());
            hashes.add(InlayHint.type(index + 1, ": int").hashCode());
            hashes.add(InlayHint.type(0, ": int").withData("d" + index).hashCode());
            hashes.add(InlayHint.type(0, ": int").withTooltip(Markup.plaintext("t" + index)).hashCode());
        }
        assertThat(hashes).hasSizeGreaterThan(3_900);
    }

    @Test
    @DisplayName("the description names kind and offset and no text")
    void describesWithoutTexts() {
        assertThat(InlayHint.type(9, ": secret").withTooltip(Markup.plaintext("secret")).withData("secret"))
                .hasToString("InlayHint[TYPE at 9]");
    }
}
