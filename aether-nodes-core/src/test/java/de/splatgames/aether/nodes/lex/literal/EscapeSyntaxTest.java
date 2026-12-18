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

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies immutable escape-syntax configuration, conflicts and bounded rendering.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class EscapeSyntaxTest {

    @Test
    @DisplayName("empty and Java-like presets are shared immutable instances")
    void returnsSharedPresets() {
        assertAll(
                () -> assertThat(EscapeSyntax.none()).isSameAs(EscapeSyntax.none()),
                () -> assertThat(EscapeSyntax.javaLike()).isSameAs(EscapeSyntax.javaLike()),
                () -> assertThat(EscapeSyntax.none()).isNotEqualTo(EscapeSyntax.javaLike()));
    }

    @Test
    @DisplayName("persistent changes return new instances and leave their receiver unchanged")
    void createsPersistentCopies() {
        final EscapeSyntax empty = EscapeSyntax.none();
        final EscapeSyntax octal = empty.withOctal();
        final EscapeSyntax changedEscape = EscapeSyntax.javaLike().withEscapeCharacter('`');

        assertAll(
                () -> assertThat(octal).isNotSameAs(empty),
                () -> assertThat(empty.hasOctal()).isFalse(),
                () -> assertThat(octal.hasOctal()).isTrue(),
                () -> assertThat(changedEscape.escapeCharacter()).isEqualTo('`'),
                () -> assertThat(changedEscape.replacementOf('\\')).isEqualTo('\\'),
                () -> assertThat(changedEscape.replacementOf('`')).isEqualTo(-1));
    }

    @Test
    @DisplayName("simple mappings are structural sorted and replaceable independent of call order")
    void configuresSimpleMappings() {
        final EscapeSyntax firstOrder = EscapeSyntax.none().withSimple('z', '1').withSimple('a', '2');
        final EscapeSyntax secondOrder = EscapeSyntax.none().withSimple('a', '2').withSimple('z', '1');
        final EscapeSyntax replaced = EscapeSyntax.none().withSimple('n', 'x').withSimple('n', '\n');
        final EscapeSyntax direct = EscapeSyntax.none().withSimple('n', '\n');

        assertAll(
                () -> assertThat(firstOrder).isEqualTo(secondOrder),
                () -> assertThat(firstOrder.hashCode()).isEqualTo(secondOrder.hashCode()),
                () -> assertThat(replaced).isEqualTo(direct),
                () -> assertThat(replaced.replacementOf('n')).isEqualTo('\n'),
                () -> assertThat(replaced.replacementOf('x')).isEqualTo(-1));
    }

    @Test
    @DisplayName("enabling a form twice returns a new equal syntax")
    void reenablesFormsIdempotently() {
        final EscapeSyntax once = EscapeSyntax.none().withOctal();
        final EscapeSyntax twice = once.withOctal();

        assertAll(
                () -> assertThat(twice).isEqualTo(once),
                () -> assertThat(twice).isNotSameAs(once));
    }

    @Test
    @DisplayName("preset renderings are exact locale-independent structural descriptions")
    void rendersPresets() {
        assertAll(
                () -> assertThat(EscapeSyntax.none().toString())
                        .isEqualTo("EscapeSyntax[escape=U+005C, simple=[], forms=[]]"),
                () -> assertThat(EscapeSyntax.javaLike().toString()).isEqualTo(
                        "EscapeSyntax[escape=U+005C, simple=[U+0022->U+0022, U+0027->U+0027, "
                                + "U+005C->U+005C, U+0062->U+0008, U+0066->U+000C, U+006E->U+000A, "
                                + "U+0072->U+000D, U+0073->U+0020, U+0074->U+0009], "
                                + "forms=[unicode4, octal]]"));
    }

    @Test
    @DisplayName("rendering lists no more than the first 64 sorted simple mappings")
    void boundsRendering() {
        EscapeSyntax syntax = EscapeSyntax.none();
        for (int index = 0; index < 70; index++) {
            final char key = (char) (0x0100 + index);
            syntax = syntax.withSimple(key, key);
        }

        final String rendered = syntax.toString();
        assertAll(
                () -> assertThat(rendered).startsWith(
                        "EscapeSyntax[escape=U+005C, simple=[U+0100->U+0100, U+0101->U+0101"),
                () -> assertThat(rendered).contains("U+013F->U+013F, ... (6 more)]"),
                () -> assertThat(rendered).doesNotContain("U+0140->U+0140"),
                () -> assertThat(rendered).endsWith(", forms=[]]"));
    }

    @Test
    @DisplayName("simple keys cannot claim selectors owned by enabled forms")
    void rejectsSimpleKeysClaimedByForms() {
        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> EscapeSyntax.javaLike().withSimple('u', 'u'))
                        .withMessage("simple escape U+0075 conflicts with an enabled escape form"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> EscapeSyntax.none().withHex2().withSimple('x', 'x'))
                        .withMessage("simple escape U+0078 conflicts with an enabled escape form"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> EscapeSyntax.none().withOctal().withSimple('7', 'x'))
                        .withMessage("simple escape U+0037 conflicts with an enabled escape form"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> EscapeSyntax.none().withLineContinuation().withSimple('\n', 'n'))
                        .withMessage("simple escape U+000A conflicts with an enabled escape form"));
    }

    @Test
    @DisplayName("forms cannot claim selectors already configured as simple keys")
    void rejectsFormsClaimedBySimpleKeys() {
        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> EscapeSyntax.none().withSimple('0', '\0').withOctal())
                        .withMessage("escape form conflicts with the simple escape U+0030"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> EscapeSyntax.none().withSimple('x', 'y').withHex2())
                        .withMessage("escape form conflicts with the simple escape U+0078"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> EscapeSyntax.none().withSimple('\r', 'r').withLineContinuation())
                        .withMessage("escape form conflicts with the simple escape U+000D"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> EscapeSyntax.none().withSimple('u', 'u').withUnicode4())
                        .withMessage("escape form conflicts with the simple escape U+0075"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> EscapeSyntax.none().withSimple('u', 'u').withUnicodeBraced())
                        .withMessage("escape form conflicts with the simple escape U+0075"));
    }

    @Test
    @DisplayName("surrogates cannot become simple keys replacements or escape characters")
    void rejectsSurrogateConfiguration() {
        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> EscapeSyntax.none().withSimple('\uD800', 'x'))
                        .withMessage("escape must not be a surrogate: U+D800"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> EscapeSyntax.none().withSimple('x', '\uDC00'))
                        .withMessage("replacement must not be a surrogate: U+DC00"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> EscapeSyntax.none().withEscapeCharacter('\uD800'))
                        .withMessage("escape must not be a surrogate: U+D800"));
    }

    @Test
    @DisplayName("all form enablers expose their selected immutable flags")
    void enablesEveryForm() {
        final EscapeSyntax syntax = EscapeSyntax.none()
                .withUnicode4()
                .withUnicodeBraced()
                .withHex2()
                .withOctal()
                .withLineContinuation();

        assertAll(
                () -> assertThat(syntax.hasUnicode4()).isTrue(),
                () -> assertThat(syntax.hasUnicodeBraced()).isTrue(),
                () -> assertThat(syntax.hasHex2()).isTrue(),
                () -> assertThat(syntax.hasOctal()).isTrue(),
                () -> assertThat(syntax.hasLineContinuation()).isTrue(),
                () -> assertThat(EscapeSyntax.javaLike().withSimple('8', '8').replacementOf('8')).isEqualTo('8'));
    }
}
