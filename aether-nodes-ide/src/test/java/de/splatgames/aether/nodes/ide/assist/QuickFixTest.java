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

package de.splatgames.aether.nodes.ide.assist;

import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.diagnostic.message.Message;
import de.splatgames.aether.nodes.diagnostic.message.MessageTemplate;
import de.splatgames.aether.nodes.diagnostic.suggest.Applicability;
import de.splatgames.aether.nodes.diagnostic.suggest.Suggestion;
import de.splatgames.aether.nodes.diagnostic.suggest.TextEdit;
import de.splatgames.aether.nodes.source.SourceId;
import de.splatgames.aether.nodes.source.Span;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

/**
 * Verifies the default presentation of a fix and its copies.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class QuickFixTest {

    @Test
    @DisplayName("the default takes the message of an insertion as title and marks nothing, even when it is safe")
    void hasDefaults() {
        final QuickFix fix = QuickFix.of(suggestion(
                MessageTemplate.of("replace with {value}").bind(Arg.code("value", "80"))));

        assertThat(fix.title()).isEqualTo("replace with `80`");
        assertThat(fix.kind()).isEqualTo(CodeActionKind.QUICK_FIX);
        assertThat(fix.isPreferred()).isFalse();
        assertThat(fix.isFixAll()).isFalse();
    }

    @Test
    @DisplayName("a fix that replaces one short text keeps a message that names the new text in backquotes")
    void keepsMessageThatNamesText() {
        assertThat(QuickFix.of(replacement("Convert it with `.to<long>()`", ".to<long>()")).title())
                .isEqualTo("Convert it with `.to<long>()`");
        assertThat(QuickFix.of(replacement("did you\r\n\tmean `port`?\n", "port")).title())
                .isEqualTo("did you mean `port`?");
    }

    @Test
    @DisplayName("a fix that replaces one short text adds the new text to a message that does not name it")
    void addsTextToMessage() {
        assertThat(QuickFix.of(replacement("a key with a similar name exists", "host")).title())
                .isEqualTo("a key with a similar name exists: `host`");
        assertThat(QuickFix.of(replacement("use host", "host")).title()).isEqualTo("use host: `host`");
        assertThat(QuickFix.of(replacement("not `hosts`", "host")).title()).isEqualTo("not `hosts`: `host`");
        assertThat(QuickFix.of(replacement("first\r\n\tsecond\n", "x".repeat(80))).title())
                .isEqualTo("first second: `" + "x".repeat(80) + "`");
    }

    @Test
    @DisplayName("two fixes with the same message and different new texts have different titles")
    void tellsEqualMessagesApart() {
        final String message = "a key with a similar name exists";

        assertThat(List.of(QuickFix.of(replacement(message, "host")).title(),
                QuickFix.of(replacement(message, "port")).title()))
                .containsExactly("a key with a similar name exists: `host`",
                        "a key with a similar name exists: `port`");
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "  ", "\n\t", "\u2028"})
    @DisplayName("a fix that replaces one text and has a message without visible text says what the new text is")
    void namesReplacement(@NotNull final String message) {
        assertThat(QuickFix.of(replacement(message, "port")).title()).isEqualTo("Change to `port`");
        assertThat(QuickFix.of(replacement(message, "x".repeat(80))).title())
                .isEqualTo("Change to `" + "x".repeat(80) + "`");
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "  ", "a\nb", "a`b"})
    @DisplayName("a fix whose new text does not fit into a title has the message, or a general title without one")
    void doesNotNameUnfitText(@NotNull final String text) {
        final String message = "a key with a similar name exists";

        assertThat(QuickFix.of(replacement(message, text)).title()).isEqualTo(message);
        assertThat(QuickFix.of(replacement(message, "x".repeat(81))).title()).isEqualTo(message);
        assertThat(QuickFix.of(replacement("", text)).title()).isEqualTo("Apply the suggested fix");
        assertThat(QuickFix.of(replacement("", "x".repeat(81))).title()).isEqualTo("Apply the suggested fix");
    }

    @Test
    @DisplayName("a fix with two edits keeps the message, because no single text names it")
    void keepsMessageOfTwoEdits() {
        final Span first = Span.of(SourceId.of(0), 0, 1);
        final Span second = Span.of(SourceId.of(0), 2, 3);

        assertThat(QuickFix.of(Suggestion.of(Message.text("swap them"), Applicability.MACHINE_APPLICABLE,
                List.of(TextEdit.replace(first, "b"), TextEdit.replace(second, "a")))).title()).isEqualTo("swap them");
    }

    @Test
    @DisplayName("a message with several lines or without text still gives a title of one line")
    void flattensMessages() {
        assertThat(QuickFix.of(suggestion(Message.text("first\r\n\tsecond\u2028third  x\n"))).title())
                .isEqualTo("first second third  x");
        assertThat(QuickFix.of(suggestion(Message.text(" \n "))).title()).isEqualTo("Apply the suggested fix");
        assertThat(QuickFix.of(suggestion(Message.text(""))).title()).isEqualTo("Apply the suggested fix");
    }

    @Test
    @DisplayName("copies change one part and keep the others")
    void copies() {
        final CodeActionKind kind = CodeActionKind.of("quickfix.imports.add");
        final QuickFix fix = QuickFix.of(suggestion(Message.text("secret")))
                .withTitle("Add import").withKind(kind).withPreferred(true).withFixAll(true);

        assertThat(fix.title()).isEqualTo("Add import");
        assertThat(fix.kind()).isEqualTo(kind);
        assertThat(fix.isPreferred()).isTrue();
        assertThat(fix.isFixAll()).isTrue();
        assertThat(fix.withPreferred(false).isFixAll()).isTrue();
        assertThat(fix.withFixAll(false).isPreferred()).isTrue();
        assertThat(fix).hasToString("QuickFix[quickfix.imports.add, preferred, fix-all]");
        assertThat(QuickFix.of(suggestion(Message.text("secret")))).hasToString("QuickFix[quickfix]");
    }

    @Test
    @DisplayName("every part decides about equality")
    void comparesValues() {
        final QuickFix fix = QuickFix.of(suggestion(Message.text("a")));

        assertThat(fix).isEqualTo(QuickFix.of(suggestion(Message.text("a"))))
                .hasSameHashCodeAs(QuickFix.of(suggestion(Message.text("a"))))
                .isNotEqualTo(fix.withTitle("b"))
                .isNotEqualTo(fix.withKind(CodeActionKind.of("quickfix.b")))
                .isNotEqualTo(fix.withPreferred(true))
                .isNotEqualTo(fix.withFixAll(true))
                .isNotEqualTo("a");
        assertThat(fix.withPreferred(true)).isNotEqualTo(fix.withFixAll(true));
    }

    @Test
    @DisplayName("rejects a kind outside quickfix, a title of two lines and null arguments")
    void rejectsInvalidParts() {
        final QuickFix fix = QuickFix.of(suggestion(Message.text("a")));

        assertThatIllegalArgumentException().isThrownBy(() -> fix.withKind(CodeActionKind.REFACTOR))
                .withMessage("the kind of a quick fix is `quickfix` or starts with `quickfix.`, but it is `refactor`");
        assertThatIllegalArgumentException().isThrownBy(() -> fix.withKind(CodeActionKind.of("quickfixes")));
        assertThatIllegalArgumentException().isThrownBy(() -> fix.withTitle("a\nb"));
        assertThatIllegalArgumentException().isThrownBy(() -> fix.withTitle(" "));
        assertThatNullPointerException().isThrownBy(() -> QuickFix.of(null)).withMessage("suggestion");
        assertThatNullPointerException().isThrownBy(() -> fix.withTitle(null)).withMessage("value");
        assertThatNullPointerException().isThrownBy(() -> fix.withKind(null)).withMessage("value");
    }

    /**
     * Creates a suggestion that replaces one text.
     *
     * @param message the message of the suggestion
     * @param text the new text
     * @return the suggestion
     */
    @NotNull
    private static Suggestion replacement(@NotNull final String message, @NotNull final String text) {
        return Suggestion.of(Message.text(message), Applicability.MAYBE_INCORRECT,
                List.of(TextEdit.replace(Span.of(SourceId.of(0), 0, 3), text)));
    }

    /**
     * Creates a machine-applicable suggestion with one insertion.
     *
     * @param message the message of the suggestion
     * @return the suggestion
     */
    @NotNull
    private static Suggestion suggestion(@NotNull final Message message) {
        return Suggestion.of(message, Applicability.MACHINE_APPLICABLE,
                List.of(TextEdit.insert(SourceId.of(0), 0, "x")));
    }
}
