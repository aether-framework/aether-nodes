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

import de.splatgames.aether.nodes.diagnostic.message.internal.TemplateParser;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.Debug;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

/**
 * Represents either literal diagnostic text or a template with typed arguments.
 *
 * <p>The permitted variants are frozen. Messages are immutable and thread-safe, retain argument text eagerly and do
 * not sanitize it. Renderers sanitize untrusted text for their output medium.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=messageTemplate :
 * private static final MessageTemplate EXPECTED = MessageTemplate.of("expected {expected}, found {found}");
 *
 * @NotNull
 * public static String messageTemplate() {
 *     final Message message = EXPECTED.bind(
 *             Arg.code("expected", "integer"),
 *             Arg.text("found", "80:tcp"));
 *     return message.toPlainString();
 * }
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Representations</h2>
 * {@link #toPlainString()} is human-readable and wraps code-like argument kinds in backticks. {@link #toRawString()}
 * is a deterministic, escaped debug form: text is a quoted Java-like string and formatted arguments use
 * {@code {name="value"}} notation.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see MessageTemplate
 * @see MessageStyler
 */
@Debug.Renderer(text = "toRawString()")
public sealed interface Message permits Message.Text, Message.Formatted {

    /**
     * Creates a literal text message.
     *
     * @param text the exact message text
     * @return a new literal message
     * @throws NullPointerException if {@code text} is {@code null}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    static Message text(@NotNull final String text) {
        return new Text(text);
    }

    /**
     * Binds a template with exactly one argument per distinct placeholder.
     *
     * @param template the validated template
     * @param args arguments in any order
     * @return a new formatted message with canonical argument order
     * @throws NullPointerException if {@code template}, {@code args} or an argument is {@code null}
     * @throws IllegalArgumentException if an argument is missing, duplicated or unused
     */
    @NotNull
    @Contract(value = "_, _ -> new", pure = true)
    static Message format(@NotNull final MessageTemplate template, @NotNull final Arg... args) {
        Objects.requireNonNull(template, "template");
        return template.bind(args);
    }

    /**
     * Renders the message as unsanitized human-readable text.
     *
     * @return literal text with code, symbol, type and keyword arguments wrapped in backticks
     */
    @NotNull
    @Contract(pure = true)
    default String toPlainString() {
        return switch (this) {
            case final Text text -> text.text();
            case final Formatted formatted -> renderPlain(formatted);
        };
    }

    /**
     * Renders a deterministic escaped form for bounded diagnostics and debugging.
     *
     * @return a quoted literal or a placeholder map in canonical order
     */
    @NotNull
    @Contract(pure = true)
    default String toRawString() {
        return switch (this) {
            case final Text text -> '"' + escape(text.text()) + '"';
            case final Formatted formatted -> renderRaw(formatted);
        };
    }

    /**
     * Streams English literal and argument pieces to a styler.
     *
     * @param styler the synchronous callback receiving every piece
     * @throws NullPointerException if {@code styler} is {@code null}
     */
    default void appendTo(@NotNull final MessageStyler styler) {
        Objects.requireNonNull(styler, "styler");
        switch (this) {
            case final Text text -> styler.literal(text.text());
            case final Formatted formatted -> appendFormatted(styler, formatted.template(), formatted.args());
        }
    }

    /**
     * Streams a valid localized pattern or falls back silently to the English template.
     *
     * <p>A localized pattern is used only when it parses and has exactly the English template's placeholder set. Text
     * messages do not call the localizer. Localizer and styler exceptions propagate.
     *
     * @param styler the synchronous callback receiving every piece
     * @param localizer the experimental pattern provider
     * @param locale the requested locale
     * @throws NullPointerException if {@code styler}, {@code localizer} or {@code locale} is {@code null}
     */
    @ApiStatus.Experimental
    default void appendTo(@NotNull final MessageStyler styler, @NotNull final MessageLocalizer localizer,
                          @NotNull final Locale locale) {
        Objects.requireNonNull(styler, "styler");
        Objects.requireNonNull(localizer, "localizer");
        Objects.requireNonNull(locale, "locale");
        switch (this) {
            case final Text text -> styler.literal(text.text());
            case final Formatted formatted -> {
                final String localized = localizer.localize(formatted.template(), null, locale);
                final TemplateParser.Parsed parsed = localized == null ? null : TemplateParser.tryParse(localized);
                if (parsed == null || !sameNames(formatted.template(), parsed.names())) {
                    appendFormatted(styler, formatted.template(), formatted.args());
                } else {
                    appendLocalized(styler, parsed, formatted.args());
                }
            }
        }
    }

    /**
     * Concatenates one formatted message and applies backticks to code-like values.
     *
     * @param formatted the validated formatted message
     * @return unsanitized plain text
     */
    @NotNull
    private static String renderPlain(@NotNull final Formatted formatted) {
        final StringBuilder result = new StringBuilder();
        final MessageTemplate template = formatted.template();
        for (int occurrence = 0; occurrence < template.occurrenceCount(); occurrence++) {
            result.append(template.literal(occurrence));
            final Arg argument = formatted.args().get(template.placeholderIndex(occurrence));
            if (isBackticked(argument.kind())) {
                result.append('`').append(argument.value()).append('`');
            } else {
                result.append(argument.value());
            }
        }
        result.append(template.literal(template.occurrenceCount()));
        return result.toString();
    }

    /**
     * Renders canonical arguments without repeating arguments used by repeated placeholders.
     *
     * @param formatted the validated formatted message
     * @return an escaped placeholder map
     */
    @NotNull
    private static String renderRaw(@NotNull final Formatted formatted) {
        final StringBuilder result = new StringBuilder("{");
        for (int index = 0; index < formatted.args().size(); index++) {
            if (index != 0) {
                result.append(',');
            }
            final Arg argument = formatted.args().get(index);
            result.append(argument.name()).append("=\"").append(escape(argument.value())).append('"');
        }
        return result.append('}').toString();
    }

    /**
     * Streams an English template while preserving empty edge segments.
     *
     * @param styler the destination callback
     * @param template the template supplying literal and occurrence order
     * @param args canonical arguments indexed by distinct placeholder position
     */
    private static void appendFormatted(@NotNull final MessageStyler styler, @NotNull final MessageTemplate template,
                                        @NotNull final List<Arg> args) {
        for (int occurrence = 0; occurrence < template.occurrenceCount(); occurrence++) {
            styler.literal(template.literal(occurrence));
            styler.argument(args.get(template.placeholderIndex(occurrence)));
        }
        styler.literal(template.literal(template.occurrenceCount()));
    }

    /**
     * Streams a parsed localized pattern by resolving each name against canonical English arguments.
     *
     * @param styler the destination callback
     * @param parsed the validated localized parse
     * @param args canonical arguments from the English template
     */
    private static void appendLocalized(@NotNull final MessageStyler styler,
                                        @NotNull final TemplateParser.Parsed parsed,
                                        @NotNull final List<Arg> args) {
        for (int occurrence = 0; occurrence < parsed.placeholderIndex().length; occurrence++) {
            styler.literal(parsed.literals()[occurrence]);
            final String name = parsed.names()[parsed.placeholderIndex()[occurrence]];
            styler.argument(findArgument(args, name));
        }
        styler.literal(parsed.literals()[parsed.literals().length - 1]);
    }

    /**
     * Finds a canonical argument after placeholder-set validation has established its presence.
     *
     * @param args canonical arguments
     * @param name the placeholder name
     * @return the matching argument
     * @throws IllegalStateException if internal validation and lookup disagree
     */
    @NotNull
    private static Arg findArgument(@NotNull final List<Arg> args, @NotNull final String name) {
        for (final Arg argument : args) {
            if (argument.name().equals(name)) {
                return argument;
            }
        }
        throw new IllegalStateException("localized placeholder disappeared: " + name);
    }

    /**
     * Compares a localized distinct-name array with an English template without depending on order.
     *
     * @param template the English template
     * @param localizedNames localized distinct names
     * @return {@code true} when both sets contain exactly the same names
     */
    @Contract(pure = true)
    private static boolean sameNames(@NotNull final MessageTemplate template,
                                     @NotNull final String[] localizedNames) {
        if (template.parameterNames().size() != localizedNames.length) {
            return false;
        }
        for (final String localizedName : localizedNames) {
            if (!template.parameterNames().contains(localizedName)) {
                return false;
            }
        }
        return true;
    }

    /**
     * Reports whether plain rendering encloses an argument value in backticks.
     *
     * @param kind the presentation kind
     * @return {@code true} for code, symbol, type and keyword values
     */
    @Contract(pure = true)
    private static boolean isBackticked(@NotNull final ArgKind kind) {
        return switch (kind) {
            case CODE, SYMBOL, TYPE, KEYWORD -> true;
            case TEXT, PATH, NUMBER -> false;
        };
    }

    /**
     * Escapes controls, quotes, backslashes and unpaired surrogates in a deterministic Java-like form.
     *
     * @param value the untrusted UTF-16 value
     * @return escaped text without surrounding quotes
     */
    @NotNull
    private static String escape(@NotNull final String value) {
        final StringBuilder escaped = new StringBuilder(value.length());
        for (int index = 0; index < value.length(); index++) {
            final char character = value.charAt(index);
            switch (character) {
                case '\\' -> escaped.append("\\\\");
                case '"' -> escaped.append("\\\"");
                case '\n' -> escaped.append("\\n");
                case '\r' -> escaped.append("\\r");
                case '\t' -> escaped.append("\\t");
                default -> {
                    final boolean unpairedHigh = Character.isHighSurrogate(character)
                            && (index + 1 == value.length() || !Character.isLowSurrogate(value.charAt(index + 1)));
                    final boolean unpairedLow = Character.isLowSurrogate(character)
                            && (index == 0 || !Character.isHighSurrogate(value.charAt(index - 1)));
                    if (character <= 0x1f || (character >= 0x7f && character <= 0x9f)
                            || unpairedHigh || unpairedLow) {
                        appendUnicodeEscape(escaped, character);
                    } else {
                        escaped.append(character);
                    }
                }
            }
        }
        return escaped.toString();
    }

    /**
     * Appends one four-digit upper-case Unicode escape without locale-sensitive formatting.
     *
     * @param target the escape destination
     * @param character the UTF-16 unit to encode
     */
    private static void appendUnicodeEscape(@NotNull final StringBuilder target, final char character) {
        final String hexadecimal = "0123456789ABCDEF";
        target.append("\\u")
                .append(hexadecimal.charAt(character >>> 12))
                .append(hexadecimal.charAt(character >>> 8 & 0xf))
                .append(hexadecimal.charAt(character >>> 4 & 0xf))
                .append(hexadecimal.charAt(character & 0xf));
    }

    /**
     * Stores an exact text message without parsing or styling metadata.
     *
     * @param text the exact message text
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Debug.Renderer(text = "toRawString()")
    record Text(@NotNull String text) implements Message {

        /**
         * Rejects a null text value.
         *
         * @throws NullPointerException if {@code text} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Text {
            Objects.requireNonNull(text, "text");
        }
    }

    /**
     * Stores a template and one argument per distinct placeholder in canonical placeholder order.
     *
     * <p>Direct construction performs the same exact binding validation as {@link MessageTemplate#bind(Arg...)}.
     * Incoming arguments are copied and reordered, so callers that provide different orders obtain equal messages.
     *
     * @param template the validated template
     * @param args exactly one argument per distinct placeholder, in any order
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Debug.Renderer(text = "toRawString()")
    record Formatted(@NotNull MessageTemplate template,
                     @NotNull @Unmodifiable List<Arg> args) implements Message {

        /**
         * Validates exact binding and stores an unmodifiable list in placeholder order.
         *
         * @param template the validated template
         * @param args exactly one non-null argument per distinct placeholder
         * @throws NullPointerException if {@code template}, {@code args} or an argument is {@code null}
         * @throws IllegalArgumentException if an argument is missing, duplicated or unused
         */
        public Formatted(@NotNull final MessageTemplate template, @NotNull final List<Arg> args) {
            this.template = Objects.requireNonNull(template, "template");
            Objects.requireNonNull(args, "args");
            final List<Arg> supplied = new ArrayList<>(args.size());
            for (int index = 0; index < args.size(); index++) {
                supplied.add(Objects.requireNonNull(args.get(index), "args[" + index + "]"));
            }
            final List<Arg> ordered = new ArrayList<>(template.parameterNames().size());
            for (final String name : template.parameterNames()) {
                Arg found = null;
                for (final Arg argument : supplied) {
                    if (argument.name().equals(name)) {
                        if (found != null) {
                            throw new IllegalArgumentException("duplicate message argument: " + name);
                        }
                        found = argument;
                    }
                }
                if (found == null) {
                    throw new IllegalArgumentException("missing message argument: " + name);
                }
                ordered.add(found);
            }
            for (final Arg argument : supplied) {
                if (!template.parameterNames().contains(argument.name())) {
                    throw new IllegalArgumentException("unused message argument: " + argument.name());
                }
            }
            this.args = List.copyOf(ordered);
        }
    }
}
