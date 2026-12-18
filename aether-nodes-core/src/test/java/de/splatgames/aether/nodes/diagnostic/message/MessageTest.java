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

package de.splatgames.aether.nodes.diagnostic.message;

import de.splatgames.aether.nodes.diagnostic.code.DiagnosticCode;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies structured message rendering, escaping, canonicalization and localization fallback.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class MessageTest {

    @Test
    @DisplayName("plain rendering backticks exactly the four code-like argument kinds")
    void rendersKindsInPlainText() {
        assertAll(
                () -> assertThat(render(Arg.text("x", "v"))).isEqualTo("v"),
                () -> assertThat(render(Arg.code("x", "v"))).isEqualTo("`v`"),
                () -> assertThat(render(Arg.symbol("x", "v"))).isEqualTo("`v`"),
                () -> assertThat(render(Arg.type("x", "v"))).isEqualTo("`v`"),
                () -> assertThat(render(Arg.keyword("x", "v"))).isEqualTo("`v`"),
                () -> assertThat(render(Arg.path("x", "v"))).isEqualTo("v"),
                () -> assertThat(render(Arg.number("x", 7))).isEqualTo("7"));
    }

    @Test
    @DisplayName("raw forms quote text and list formatted arguments in placeholder order")
    void rendersRawForms() {
        final Message formatted = MessageTemplate.of("{key} must be an integer, found {found}").bind(
                Arg.code("key", "port"), Arg.text("found", "80:tcp"));

        assertAll(
                () -> assertThat(Message.text("expected `)`").toRawString()).isEqualTo("\"expected `)`\""),
                () -> assertThat(formatted.toRawString()).isEqualTo("{key=\"port\",found=\"80:tcp\"}"),
                () -> assertThat(formatted.toPlainString())
                        .isEqualTo("`port` must be an integer, found 80:tcp"));
    }

    @Test
    @DisplayName("raw escaping covers controls quotes backslashes and unpaired surrogates")
    void escapesRawValuesWithoutChangingPlainText() {
        final String value = "a" + (char) 0 + '\r' + '\t' + '"' + '\\' + (char) 0x1b + (char) 0xd800;
        final String escaped = "\"a" + "\\u0000" + "\\r\\t\\\"\\\\" + "\\u001B" + "\\uD800\"";
        final Message text = Message.text(value);
        final Message formatted = MessageTemplate.of("{x}").bind(Arg.text("x", value));

        assertAll(
                () -> assertThat(text.toPlainString()).isEqualTo(value),
                () -> assertThat(text.toRawString()).isEqualTo(escaped),
                () -> assertThat(formatted.toRawString()).isEqualTo("{x=" + escaped + "}"));
    }

    @Test
    @DisplayName("direct formatted construction canonicalizes argument order")
    void canonicalizesArguments() {
        final MessageTemplate template = MessageTemplate.of("{a}:{b}");
        final Message bound = template.bind(Arg.text("a", "1"), Arg.text("b", "2"));
        final Message direct = new Message.Formatted(
                template, List.of(Arg.text("b", "2"), Arg.text("a", "1")));

        assertThat(direct).isEqualTo(bound).hasSameHashCodeAs(bound);
        assertThat(direct.toPlainString()).isEqualTo("1:2");
    }

    @Test
    @DisplayName("styling callbacks preserve empty leading and trailing literal segments")
    void streamsEverySegment() {
        final RecordingStyler styler = new RecordingStyler();
        MessageTemplate.of("{a}-{b}").bind(Arg.text("a", "1"), Arg.text("b", "2")).appendTo(styler);

        assertThat(styler.events).containsExactly("literal:", "argument:a=1", "literal:-", "argument:b=2",
                "literal:");
    }

    @Test
    @DisplayName("valid localized patterns may reorder placeholders")
    void streamsLocalizedPattern() {
        final Message message = MessageTemplate.of("{expected}, found {found}").bind(
                Arg.text("expected", "integer"), Arg.text("found", "port"));
        final RecordingStyler styler = new RecordingStyler();

        message.appendTo(styler, (final MessageTemplate template, final DiagnosticCode code,
                                  final Locale locale) -> "{found}: {expected}", Locale.GERMAN);

        assertThat(styler.events).containsExactly(
                "literal:", "argument:found=port", "literal:: ", "argument:expected=integer", "literal:");
    }

    @Test
    @DisplayName("null malformed and placeholder-changing localizations fall back to English")
    void fallsBackFromInvalidLocalizedPatterns() {
        final Message message = MessageTemplate.of("{x}!").bind(Arg.text("x", "value"));

        assertAll(
                () -> assertThat(streamLocalized(message, null)).containsExactly(
                        "literal:", "argument:x=value", "literal:!"),
                () -> assertThat(streamLocalized(message, "{x")).containsExactly(
                        "literal:", "argument:x=value", "literal:!"),
                () -> assertThat(streamLocalized(message, "{y}!")).containsExactly(
                        "literal:", "argument:x=value", "literal:!"));
    }

    @Test
    @DisplayName("localizer and styler exceptions propagate to the caller")
    void propagatesCollaboratorExceptions() {
        final Message message = MessageTemplate.of("{x}").bind(Arg.text("x", "value"));
        final RuntimeException localizerFailure = new RuntimeException("localizer failure");
        final RuntimeException stylerFailure = new RuntimeException("styler failure");
        final MessageStyler styler = new ThrowingStyler(stylerFailure);

        assertAll(
                () -> assertThatThrownBy(() -> message.appendTo(
                                new RecordingStyler(), (template, code, locale) -> {
                                    throw localizerFailure;
                                }, Locale.ROOT))
                        .isSameAs(localizerFailure),
                () -> assertThatThrownBy(() -> message.appendTo(styler)).isSameAs(stylerFailure));
    }

    @Test
    @DisplayName("message entry points reject null collaborators and values")
    void rejectsNulls() {
        final Message message = Message.text("x");

        assertAll(
                () -> assertThatNullPointerException().isThrownBy(() -> Message.text(null)).withMessage("text"),
                () -> assertThatNullPointerException().isThrownBy(() -> Message.format(null)).withMessage("template"),
                () -> assertThatNullPointerException().isThrownBy(() -> message.appendTo(null)).withMessage("styler"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> message.appendTo(new RecordingStyler(), null, Locale.ROOT))
                        .withMessage("localizer"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> message.appendTo(
                                new RecordingStyler(), (template, code, locale) -> null, null))
                        .withMessage("locale"));
    }

    /**
     * Renders one argument through a one-placeholder template.
     *
     * @param argument the argument to render
     * @return the plain output
     */
    @NotNull
    private static String render(@NotNull final Arg argument) {
        return MessageTemplate.of("{x}").bind(argument).toPlainString();
    }

    /**
     * Streams a caller-selected localized pattern into a fresh recorder.
     *
     * @param message the formatted message
     * @param pattern the localizer result
     * @return callback events in order
     */
    @NotNull
    private static List<String> streamLocalized(@NotNull final Message message, @Nullable final String pattern) {
        final RecordingStyler styler = new RecordingStyler();
        message.appendTo(styler, (final MessageTemplate template, final DiagnosticCode code,
                                  final Locale locale) -> pattern, Locale.ROOT);
        return List.copyOf(styler.events);
    }

    /**
     * Throws one prescribed exception from every callback.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class ThrowingStyler implements MessageStyler {

        /**
         * Exception that every callback propagates.
         */
        @NotNull
        private final RuntimeException failure;

        /**
         * Creates a styler that fails with one exception instance.
         *
         * @param failure the exception to throw
         */
        private ThrowingStyler(@NotNull final RuntimeException failure) {
            this.failure = failure;
        }

        /**
         * Propagates the prescribed callback failure.
         *
         * @param text the ignored literal segment
         */
        @Override
        public void literal(@NotNull final CharSequence text) {
            throw this.failure;
        }

        /**
         * Propagates the prescribed callback failure.
         *
         * @param argument the ignored bound argument
         */
        @Override
        public void argument(@NotNull final Arg argument) {
            throw this.failure;
        }
    }

    /**
     * Records literal and argument callbacks as compact deterministic strings.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class RecordingStyler implements MessageStyler {

        /**
         * Callback events in encounter order.
         */
        @NotNull
        private final List<String> events = new ArrayList<>();

        /**
         * Records one literal callback, including empty segments.
         *
         * @param text the literal segment
         */
        @Override
        public void literal(@NotNull final CharSequence text) {
            this.events.add("literal:" + text);
        }

        /**
         * Records one typed argument by name and value.
         *
         * @param argument the bound argument
         */
        @Override
        public void argument(@NotNull final Arg argument) {
            this.events.add("argument:" + argument.name() + "=" + argument.value());
        }
    }
}
