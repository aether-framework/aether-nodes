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

package de.splatgames.aether.nodes.preprocess.text;

import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.diagnostic.report.ErrorReported;
import de.splatgames.aether.nodes.preprocess.PreprocessCodes;
import de.splatgames.aether.nodes.preprocess.directive.Directive;
import de.splatgames.aether.nodes.preprocess.directive.DirectiveLine;
import de.splatgames.aether.nodes.preprocess.directive.DirectiveOutcome;
import de.splatgames.aether.nodes.preprocess.directive.TextualInclude;
import de.splatgames.aether.nodes.preprocess.text.internal.TextNames;
import de.splatgames.aether.nodes.source.Span;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Provides reusable handlers for common text-preprocessor directives.
 *
 * <p>The handlers implement macro definition and removal, textual or structural inclusion, once marking, explicit
 * diagnostics, and line remapping. They are stateless; all mutable behavior goes through the callback context.
 * Malformed arguments produce diagnostics rather than exceptions. Handler names remain language-defined and are
 * supplied by the enclosing {@link DirectiveLine} in every diagnostic.
 *
 * <h2>Thread safety</h2>
 * Every accessor returns a shared stateless handler that is safe to register with multiple processors and use from
 * concurrent runs.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see TextPreprocessor.Builder#directive(String, Directive)
 */
public final class TextDirectives {

    /**
     * Maximum explicit diagnostic message length before the omission marker.
     */
    private static final int MAX_MESSAGE_LENGTH = 4_096;

    /**
     * Maximum invalid line-number excerpt length.
     */
    private static final int MAX_TOKEN_LENGTH = 64;

    /**
     * Stores the shared define handler.
     */
    @NotNull
    private static final Directive<TextDirectiveContext> DEFINE = TextDirectives::handleDefine;

    /**
     * Stores the shared undefine handler.
     */
    @NotNull
    private static final Directive<TextDirectiveContext> UNDEFINE = TextDirectives::handleUndefine;

    /**
     * Stores the shared include handler.
     */
    @NotNull
    private static final Directive<TextDirectiveContext> INCLUDE = TextDirectives::handleInclude;

    /**
     * Stores the shared once handler.
     */
    @NotNull
    private static final Directive<TextDirectiveContext> ONCE = TextDirectives::handleOnce;

    /**
     * Stores the shared explicit error handler.
     */
    @NotNull
    private static final Directive<TextDirectiveContext> ERROR = TextDirectives::handleError;

    /**
     * Stores the shared explicit warning handler.
     */
    @NotNull
    private static final Directive<TextDirectiveContext> WARNING = TextDirectives::handleWarning;

    /**
     * Stores the shared line-remapping handler.
     */
    @NotNull
    private static final Directive<TextDirectiveContext> LINE = TextDirectives::handleLine;

    /**
     * Prevents construction of the kit namespace.
     */
    private TextDirectives() {
    }

    /**
     * Returns the shared template-macro definition handler.
     *
     * <p>The argument grammar is a macro name, an optional immediately adjacent parameter list of distinct macro names,
     * optional horizontal space, and the remaining body. A successful definition silently replaces an existing name.
     *
     * @return the stateless define handler
     */
    @NotNull
    @Contract(pure = true)
    public static Directive<TextDirectiveContext> define() {
        return DEFINE;
    }

    /**
     * Returns the shared macro-removal handler.
     *
     * <p>The first macro name is removed. Missing or malformed names report {@code AN0430}; extra non-blank text
     * reports {@code AN0431} after removal.
     *
     * @return the stateless undefine handler
     */
    @NotNull
    @Contract(pure = true)
    public static Directive<TextDirectiveContext> undefine() {
        return UNDEFINE;
    }

    /**
     * Returns the shared include handler.
     *
     * <p>The complete argument is expanded, horizontally trimmed, and accepted either raw or inside one pair of double
     * quotes. The handler enters a resolved unit, silently completes a skipped include, or carries the include
     * service's reported failure.
     *
     * @return the stateless include handler
     */
    @NotNull
    @Contract(pure = true)
    public static Directive<TextDirectiveContext> include() {
        return INCLUDE;
    }

    /**
     * Returns the shared once-mark handler.
     *
     * @return the stateless once handler
     */
    @NotNull
    @Contract(pure = true)
    public static Directive<TextDirectiveContext> once() {
        return ONCE;
    }

    /**
     * Returns the shared explicit-error handler.
     *
     * <p>The argument becomes the {@code AN0434} message. An empty argument uses the directive name. Messages longer
     * than 4,096 UTF-16 units are cut at a code-point boundary and suffixed with {@code ...}.
     *
     * @return the stateless explicit-error handler
     */
    @NotNull
    @Contract(pure = true)
    public static Directive<TextDirectiveContext> error() {
        return ERROR;
    }

    /**
     * Returns the shared explicit-warning handler.
     *
     * <p>The message rule matches {@link #error()}. A policy that promotes {@code AN0435} to an error makes the handler
     * return a failed outcome carrying the emitted proof.
     *
     * @return the stateless explicit-warning handler
     */
    @NotNull
    @Contract(pure = true)
    public static Directive<TextDirectiveContext> warning() {
        return WARNING;
    }

    /**
     * Returns the shared line-remapping handler.
     *
     * <p>The grammar is one positive decimal line number, optionally followed by horizontal space and a non-empty
     * quoted presented name. No escapes are recognized inside the name. Extra text after a complete quoted name reports
     * {@code AN0431} while retaining the remap.
     *
     * @return the stateless line-remapping handler
     */
    @NotNull
    @Contract(pure = true)
    public static Directive<TextDirectiveContext> line() {
        return LINE;
    }

    /**
     * Parses and installs one template definition.
     *
     * @param context the active text context
     * @param line the recognized line
     * @return a done or failed outcome
     */
    @NotNull
    private static DirectiveOutcome handleDefine(@NotNull final TextDirectiveContext context,
            @NotNull final DirectiveLine line) {
        final String argument = line.argumentText();
        if (argument.isEmpty() || !TextNames.isMacroNameStart(argument.charAt(0))) {
            return expects(context, line, "a macro name");
        }
        int position = macroNameEnd(argument, 0);
        final String name = argument.substring(0, position);
        List<String> parameters = List.of();
        if (position < argument.length() && argument.charAt(position) == '(') {
            final ParameterParse parsed = parseParameters(argument, position);
            if (parsed == null) {
                return expects(context, line, "a parameter list of distinct macro names");
            }
            parameters = parsed.parameters;
            position = parsed.end;
        }
        while (position < argument.length() && TextNames.isHorizontalSpace(argument.charAt(position))) {
            position++;
        }
        final String body = argument.substring(position);
        final Span bodySpan = line.unit().span(line.argument().start() + position, line.argument().end());
        context.macros().define(new TemplateTextMacro(name, parameters, body, bodySpan, line.line()));
        return DirectiveOutcome.done();
    }

    /**
     * Parses and removes one macro name.
     *
     * @param context the active text context
     * @param line the recognized line
     * @return a done or failed outcome
     */
    @NotNull
    private static DirectiveOutcome handleUndefine(@NotNull final TextDirectiveContext context,
            @NotNull final DirectiveLine line) {
        final String argument = line.argumentText();
        if (argument.isEmpty() || !TextNames.isMacroNameStart(argument.charAt(0))) {
            return expects(context, line, "a macro name");
        }
        final int nameEnd = macroNameEnd(argument, 0);
        context.macros().undefine(argument.substring(0, nameEnd));
        final int extra = skipHorizontal(argument, nameEnd);
        if (extra < argument.length()) {
            return extraText(context, line, extra);
        }
        return DirectiveOutcome.done();
    }

    /**
     * Expands and resolves one include request.
     *
     * @param context the active text context
     * @param line the recognized line
     * @return entry, completion, or failure
     */
    @NotNull
    private static DirectiveOutcome handleInclude(@NotNull final TextDirectiveContext context,
            @NotNull final DirectiveLine line) {
        final ExpandedText expanded = context.expand(line.argument(), Set.of());
        String request = trimHorizontal(expanded.text());
        if (request.startsWith("\"")) {
            if (request.length() < 2 || !request.endsWith("\"")) {
                return expects(context, line, "a resource name");
            }
            request = request.substring(1, request.length() - 1);
        }
        if (request.isEmpty()) {
            return expects(context, line, "a resource name");
        }
        return switch (context.includes().include(line, request, null)) {
            case TextualInclude.Enter enter -> new DirectiveOutcome.Enter(enter.unit());
            case TextualInclude.Skipped ignored -> DirectiveOutcome.done();
            case TextualInclude.Failed failed -> new DirectiveOutcome.Failed(failed.proof());
        };
    }

    /**
     * Marks the current resource and reports extra arguments.
     *
     * @param context the active text context
     * @param line the recognized line
     * @return a done or promoted-warning failure outcome
     */
    @NotNull
    private static DirectiveOutcome handleOnce(@NotNull final TextDirectiveContext context,
            @NotNull final DirectiveLine line) {
        context.includes().markOnce();
        if (!line.argumentText().isEmpty()) {
            return extraText(context, line, 0);
        }
        return DirectiveOutcome.done();
    }

    /**
     * Reports one explicit error.
     *
     * @param context the active text context
     * @param line the recognized line
     * @return the failed outcome
     */
    @NotNull
    private static DirectiveOutcome handleError(@NotNull final TextDirectiveContext context,
            @NotNull final DirectiveLine line) {
        final String raw = line.argumentText().isEmpty() ? line.name() : line.argumentText();
        final ErrorReported proof = context.diagnostics().error(
                PreprocessCodes.ERROR_DIRECTIVE,
                line.line(),
                Arg.text("message", truncateMessage(raw)));
        return new DirectiveOutcome.Failed(proof);
    }

    /**
     * Reports one explicit warning.
     *
     * @param context the active text context
     * @param line the recognized line
     * @return done, or failed when policy promotes the warning
     */
    @NotNull
    private static DirectiveOutcome handleWarning(@NotNull final TextDirectiveContext context,
            @NotNull final DirectiveLine line) {
        final String raw = line.argumentText().isEmpty() ? line.name() : line.argumentText();
        final ErrorReported proof = context.diagnostics().report(
                PreprocessCodes.WARNING_DIRECTIVE,
                line.line(),
                Arg.text("message", truncateMessage(raw)));
        return proof == null ? DirectiveOutcome.done() : new DirectiveOutcome.Failed(proof);
    }

    /**
     * Parses and records one line remap.
     *
     * @param context the active text context
     * @param line the recognized line
     * @return done or a reported failure
     */
    @NotNull
    private static DirectiveOutcome handleLine(@NotNull final TextDirectiveContext context,
            @NotNull final DirectiveLine line) {
        final String argument = line.argumentText();
        if (argument.isEmpty()) {
            return expects(context, line, "a line number");
        }
        int tokenEnd = 0;
        while (tokenEnd < argument.length() && !TextNames.isHorizontalSpace(argument.charAt(tokenEnd))) {
            tokenEnd++;
        }
        final String token = argument.substring(0, tokenEnd);
        final int nextLine = parsePositiveLine(token);
        if (nextLine < 1) {
            final Span tokenSpan = line.unit().span(line.argument().start(), line.argument().start() + tokenEnd);
            final ErrorReported proof = context.diagnostics().error(
                    PreprocessCodes.INVALID_LINE_NUMBER,
                    tokenSpan,
                    Arg.code("text", truncateToken(token)));
            return new DirectiveOutcome.Failed(proof);
        }
        if (tokenEnd == argument.length()) {
            context.remapLines(line, nextLine, null);
            return DirectiveOutcome.done();
        }
        int position = skipHorizontal(argument, tokenEnd);
        if (position == tokenEnd || position >= argument.length() || argument.charAt(position) != '"') {
            return expects(context, line, "a line number and an optional quoted name");
        }
        final int nameStart = ++position;
        final int quote = argument.indexOf('"', position);
        if (quote < 0 || quote == nameStart) {
            return expects(context, line, "a line number and an optional quoted name");
        }
        final String presentedName = argument.substring(nameStart, quote);
        position = skipHorizontal(argument, quote + 1);
        context.remapLines(line, nextLine, presentedName);
        if (position < argument.length()) {
            return extraText(context, line, position);
        }
        return DirectiveOutcome.done();
    }

    /**
     * Reports the standard malformed-argument diagnostic.
     *
     * @param context the active text context
     * @param line the malformed line
     * @param expected the expected grammar phrase
     * @return the failed outcome
     */
    @NotNull
    private static DirectiveOutcome expects(@NotNull final TextDirectiveContext context,
            @NotNull final DirectiveLine line,
            @NotNull final String expected) {
        final Span anchor = line.argument().length() == 0 ? line.nameSpan() : line.argument();
        final ErrorReported proof = context.diagnostics().error(
                PreprocessCodes.DIRECTIVE_EXPECTS,
                anchor,
                Arg.keyword("directive", line.name()),
                Arg.text("expected", expected));
        return new DirectiveOutcome.Failed(proof);
    }

    /**
     * Reports extra text at one argument-relative offset.
     *
     * @param context the active text context
     * @param line the line containing extra text
     * @param relativeStart the first non-blank extra offset
     * @return done, or failed when policy promotes the warning
     */
    @NotNull
    private static DirectiveOutcome extraText(@NotNull final TextDirectiveContext context,
            @NotNull final DirectiveLine line,
            final int relativeStart) {
        final Span anchor = line.unit().span(line.argument().start() + relativeStart, line.argument().end());
        final ErrorReported proof = context.diagnostics().report(
                PreprocessCodes.EXTRA_DIRECTIVE_TEXT,
                anchor,
                Arg.keyword("directive", line.name()));
        return proof == null ? DirectiveOutcome.done() : new DirectiveOutcome.Failed(proof);
    }

    /**
     * Parses one immediately adjacent template parameter list.
     *
     * @param text the complete directive argument
     * @param open the opening-parenthesis offset
     * @return parsed distinct names and the offset after {@code )}, or {@code null}
     */
    @Nullable
    private static ParameterParse parseParameters(@NotNull final String text, final int open) {
        int position = open + 1;
        position = skipHorizontal(text, position);
        if (position < text.length() && text.charAt(position) == ')') {
            return new ParameterParse(List.of(), position + 1);
        }
        final ArrayList<String> parameters = new ArrayList<>();
        final HashSet<String> unique = new HashSet<>();
        while (position < text.length()) {
            if (!TextNames.isMacroNameStart(text.charAt(position))) {
                return null;
            }
            final int end = macroNameEnd(text, position);
            final String parameter = text.substring(position, end);
            if (!unique.add(parameter)) {
                return null;
            }
            parameters.add(parameter);
            position = skipHorizontal(text, end);
            if (position >= text.length()) {
                return null;
            }
            final char delimiter = text.charAt(position);
            if (delimiter == ')') {
                return new ParameterParse(List.copyOf(parameters), position + 1);
            }
            if (delimiter != ',') {
                return null;
            }
            position = skipHorizontal(text, position + 1);
        }
        return null;
    }

    /**
     * Finds the end of one macro name.
     *
     * @param text the containing text
     * @param start the known name-start offset
     * @return the first offset after the name
     */
    private static int macroNameEnd(@NotNull final String text, final int start) {
        int end = start + 1;
        while (end < text.length() && TextNames.isMacroNamePart(text.charAt(end))) {
            end++;
        }
        return end;
    }

    /**
     * Skips the grammar's two horizontal-space characters.
     *
     * @param text the containing text
     * @param start the first candidate offset
     * @return the first non-horizontal-space offset
     */
    private static int skipHorizontal(@NotNull final String text, final int start) {
        int position = start;
        while (position < text.length() && TextNames.isHorizontalSpace(text.charAt(position))) {
            position++;
        }
        return position;
    }

    /**
     * Removes leading and trailing horizontal space.
     *
     * @param text the expanded request text
     * @return the bounded horizontal trim
     */
    @NotNull
    private static String trimHorizontal(@NotNull final String text) {
        final int start = skipHorizontal(text, 0);
        int end = text.length();
        while (end > start && TextNames.isHorizontalSpace(text.charAt(end - 1))) {
            end--;
        }
        return text.substring(start, end);
    }

    /**
     * Parses a positive decimal line number without overflowing.
     *
     * @param token the first non-blank token
     * @return the positive value, or {@code -1} when invalid
     */
    private static int parsePositiveLine(@NotNull final String token) {
        if (token.isEmpty()) {
            return -1;
        }
        int value = 0;
        for (int index = 0; index < token.length(); index++) {
            final char current = token.charAt(index);
            if (current < '0' || current > '9') {
                return -1;
            }
            final int digit = current - '0';
            if (value > (Integer.MAX_VALUE - digit) / 10) {
                return -1;
            }
            value = value * 10 + digit;
        }
        return value == 0 ? -1 : value;
    }

    /**
     * Truncates an explicit diagnostic message at a code-point boundary.
     *
     * @param text the raw message
     * @return the original or bounded message
     */
    @NotNull
    private static String truncateMessage(@NotNull final String text) {
        if (text.length() <= MAX_MESSAGE_LENGTH) {
            return text;
        }
        int end = MAX_MESSAGE_LENGTH;
        if (Character.isLowSurrogate(text.charAt(end)) && Character.isHighSurrogate(text.charAt(end - 1))) {
            end--;
        }
        return text.substring(0, end) + "...";
    }

    /**
     * Truncates one invalid line-number token at a code-point boundary.
     *
     * @param text the invalid token
     * @return at most 64 UTF-16 units
     */
    @NotNull
    private static String truncateToken(@NotNull final String text) {
        if (text.length() <= MAX_TOKEN_LENGTH) {
            return text;
        }
        int end = MAX_TOKEN_LENGTH;
        if (Character.isLowSurrogate(text.charAt(end)) && Character.isHighSurrogate(text.charAt(end - 1))) {
            end--;
        }
        return text.substring(0, end);
    }

    /**
     * Stores parsed parameter names and the first body offset.
     *
     * @param parameters the immutable distinct parameter names
     * @param end the offset after the closing parenthesis
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record ParameterParse(@NotNull List<String> parameters, int end) {
    }
}
