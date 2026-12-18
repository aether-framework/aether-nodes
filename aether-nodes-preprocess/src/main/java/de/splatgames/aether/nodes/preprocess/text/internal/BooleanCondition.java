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

import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.diagnostic.report.ErrorReported;
import de.splatgames.aether.nodes.preprocess.PreprocessCodes;
import de.splatgames.aether.nodes.preprocess.directive.Condition;
import de.splatgames.aether.nodes.preprocess.directive.DirectiveLine;
import de.splatgames.aether.nodes.preprocess.text.ExpandedText;
import de.splatgames.aether.nodes.preprocess.text.ProceduralTextMacro;
import de.splatgames.aether.nodes.preprocess.text.TemplateTextMacro;
import de.splatgames.aether.nodes.preprocess.text.TextDirectiveContext;
import de.splatgames.aether.nodes.preprocess.text.TextMacro;
import de.splatgames.aether.nodes.source.Span;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;
import java.util.Set;

/**
 * Parses and evaluates the text kit's bounded boolean condition grammar.
 *
 * <p>Unary chains and binary precedence levels are iterative. Parenthesized expressions recurse at most 64 levels.
 * Parsing always visits short-circuited operands for syntax validation while suppressing macro lookup and expansion.
 * Tokenization polls cancellation at 65,536-UTF-16-unit thresholds.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class BooleanCondition {

    /**
     * Maximum recursive parenthesis depth.
     */
    private static final int MAX_PARENTHESES = 64;

    /**
     * Tokenization interval between cancellation checks.
     */
    private static final int POLL_INTERVAL = 65_536;

    /**
     * Maximum token or expanded-value excerpt length.
     */
    private static final int MAX_EXCERPT = 64;

    /**
     * Prevents construction of the parser namespace.
     */
    private BooleanCondition() {
    }

    /**
     * Expands, parses, and evaluates one directive condition.
     *
     * @param context the active text callback context
     * @param line the conditional directive line
     * @return true, false, or an invalid result carrying the first diagnostic proof
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public static Condition evaluate(@NotNull final TextDirectiveContext context,
            @NotNull final DirectiveLine line) {
        Objects.requireNonNull(context, "context");
        Objects.requireNonNull(line, "line");
        final ExpandedText expanded = context.expand(line.argument(), Set.of());
        if (isHorizontallyBlank(expanded.text())) {
            final ErrorReported proof = context.diagnostics().error(
                    PreprocessCodes.MISSING_CONDITION,
                    line.argument(),
                    Arg.keyword("keyword", line.name()));
            return new Condition.Invalid(proof);
        }
        final Parser parser = new Parser(context, line, expanded);
        final boolean value = parser.parseOr(true, 0);
        if (parser.proof != null) {
            return new Condition.Invalid(parser.proof);
        }
        if (parser.current.kind != Kind.END) {
            parser.failUnexpected(parser.current);
        }
        return parser.proof == null ? Condition.of(value) : new Condition.Invalid(parser.proof);
    }

    /**
     * Reports whether text contains only the grammar's horizontal spaces.
     *
     * @param text the expanded condition text
     * @return {@code true} when every character is space or tab
     */
    private static boolean isHorizontallyBlank(@NotNull final String text) {
        for (int index = 0; index < text.length(); index++) {
            if (!TextNames.isHorizontalSpace(text.charAt(index))) {
                return false;
            }
        }
        return true;
    }

    /**
     * Owns tokenization, recursive-descent state, evaluation, and first-error reporting.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Parser {

        /**
         * Stores the active callback context.
         */
        @NotNull
        private final TextDirectiveContext context;

        /**
         * Stores the original directive line.
         */
        @NotNull
        private final DirectiveLine line;

        /**
         * Stores the expanded condition text.
         */
        @NotNull
        private final String text;

        /**
         * Records whether expanded offsets map exactly to the original argument.
         */
        private final boolean exact;

        /**
         * Stores the exact expanded span when offset mapping is available.
         */
        @NotNull
        private final Span expandedSpan;

        /**
         * Stores the next unlexed UTF-16 offset.
         */
        private int position;

        /**
         * Stores the next cancellation threshold.
         */
        private int nextPoll = POLL_INTERVAL;

        /**
         * Stores the current token.
         */
        @NotNull
        private Token current;

        /**
         * Stores the first reported parse or value error.
         */
        @Nullable
        private ErrorReported proof;

        /**
         * Creates a parser positioned at its first token.
         *
         * @param context the active callback context
         * @param line the original directive line
         * @param expanded the expanded condition and provenance
         */
        private Parser(@NotNull final TextDirectiveContext context,
                @NotNull final DirectiveLine line,
                @NotNull final ExpandedText expanded) {
            this.context = context;
            this.line = line;
            this.text = expanded.text();
            this.expandedSpan = expanded.span();
            this.exact = expanded.span().equals(line.argument())
                    && expanded.text().equals(line.argumentText());
            this.current = this.nextToken();
        }

        /**
         * Parses left-associative disjunction.
         *
         * @param evaluate whether value-producing lookups are allowed
         * @param parentheses current parenthesis depth
         * @return the evaluated value when requested
         */
        private boolean parseOr(final boolean evaluate, final int parentheses) {
            boolean value = this.parseAnd(evaluate, parentheses);
            while (this.proof == null && this.current.kind == Kind.OR) {
                this.advance();
                final boolean evaluateRight = evaluate && !value;
                final boolean right = this.parseAnd(evaluateRight, parentheses);
                if (evaluate) {
                    value = value || right;
                }
            }
            return value;
        }

        /**
         * Parses left-associative conjunction.
         *
         * @param evaluate whether value-producing lookups are allowed
         * @param parentheses current parenthesis depth
         * @return the evaluated value when requested
         */
        private boolean parseAnd(final boolean evaluate, final int parentheses) {
            boolean value = this.parseUnary(evaluate, parentheses);
            while (this.proof == null && this.current.kind == Kind.AND) {
                this.advance();
                final boolean evaluateRight = evaluate && value;
                final boolean right = this.parseUnary(evaluateRight, parentheses);
                if (evaluate) {
                    value = value && right;
                }
            }
            return value;
        }

        /**
         * Consumes an arbitrary unary-not chain without recursion.
         *
         * @param evaluate whether value-producing lookups are allowed
         * @param parentheses current parenthesis depth
         * @return the evaluated value when requested
         */
        private boolean parseUnary(final boolean evaluate, final int parentheses) {
            boolean negate = false;
            while (this.proof == null && this.current.kind == Kind.NOT) {
                negate = !negate;
                this.advance();
            }
            final boolean value = this.parsePrimary(evaluate, parentheses);
            return evaluate && negate ? !value : value;
        }

        /**
         * Parses one literal, name, defined test, or parenthesized expression.
         *
         * @param evaluate whether value-producing lookups are allowed
         * @param parentheses current parenthesis depth
         * @return the evaluated value when requested
         */
        private boolean parsePrimary(final boolean evaluate, final int parentheses) {
            if (this.proof != null) {
                return false;
            }
            final Token token = this.current;
            return switch (token.kind) {
                case TRUE -> {
                    this.advance();
                    yield evaluate;
                }
                case FALSE -> {
                    this.advance();
                    yield false;
                }
                case DIGITS -> {
                    this.advance();
                    yield this.evaluateDigits(token, evaluate);
                }
                case WORD -> {
                    this.advance();
                    yield this.evaluateName(token, evaluate);
                }
                case DEFINED -> this.parseDefined(evaluate);
                case LEFT -> this.parseParenthesized(evaluate, parentheses, token);
                default -> {
                    this.failUnexpected(token);
                    yield false;
                }
            };
        }

        /**
         * Evaluates one numeric boolean literal.
         *
         * @param token the digit token
         * @param evaluate whether a value is requested
         * @return the numeric truth value
         */
        private boolean evaluateDigits(@NotNull final Token token, final boolean evaluate) {
            final String value = token.text(this.text);
            if (value.equals("0")) {
                return false;
            }
            if (value.equals("1")) {
                return evaluate;
            }
            this.fail(token, "expected true, false, 0 or 1, found `" + excerpt(value) + "`");
            return false;
        }

        /**
         * Evaluates one bare value-macro name.
         *
         * @param token the parsed name token
         * @param evaluate whether lookup and expansion are allowed
         * @return the macro's boolean value when requested
         */
        private boolean evaluateName(@NotNull final Token token, final boolean evaluate) {
            if (!evaluate) {
                return false;
            }
            final String name = token.text(this.text);
            final TextMacro macro = this.context.macros().find(name);
            if (macro == null) {
                this.fail(token, "`" + name + "` is not defined");
                return false;
            }
            if (macro instanceof ProceduralTextMacro
                    || macro instanceof TemplateTextMacro template && !template.parameters().isEmpty()) {
                this.fail(token, "`" + name + "` is not a value macro");
                return false;
            }
            final TemplateTextMacro template = (TemplateTextMacro) macro;
            final Span body = UsableSpans.body(this.context.sources(), template);
            final String expanded = body == null
                    ? template.body()
                    : this.context.expand(body, Set.of()).text();
            final String value = trimHorizontal(expanded);
            if (value.equals("true") || value.equals("1")) {
                return true;
            }
            if (value.equals("false") || value.equals("0")) {
                return false;
            }
            this.fail(token, "`" + name + "` expands to `" + excerpt(value)
                    + "`, expected true, false, 0 or 1");
            return false;
        }

        /**
         * Parses a defined-name test with optional parentheses.
         *
         * @param evaluate whether lookup is allowed
         * @return whether the named macro exists when requested
         */
        private boolean parseDefined(final boolean evaluate) {
            this.advance();
            boolean parenthesized = false;
            if (this.current.kind == Kind.LEFT) {
                parenthesized = true;
                this.advance();
            }
            if (this.current.kind != Kind.WORD) {
                this.failUnexpected(this.current);
                return false;
            }
            final String name = this.current.text(this.text);
            this.advance();
            if (parenthesized) {
                if (this.current.kind != Kind.RIGHT) {
                    this.fail(this.current, "expected `)`");
                    return false;
                }
                this.advance();
            }
            return evaluate && this.context.macros().find(name) != null;
        }

        /**
         * Parses one bounded parenthesized subexpression.
         *
         * @param evaluate whether value-producing lookups are allowed
         * @param parentheses current parenthesis depth
         * @param opener the opening token
         * @return the nested expression value when requested
         */
        private boolean parseParenthesized(final boolean evaluate,
                final int parentheses,
                @NotNull final Token opener) {
            if (parentheses >= MAX_PARENTHESES) {
                this.fail(opener, "parentheses nest deeper than 64");
                return false;
            }
            this.advance();
            final boolean value = this.parseOr(evaluate, parentheses + 1);
            if (this.proof != null) {
                return false;
            }
            if (this.current.kind != Kind.RIGHT) {
                this.fail(this.current, "expected `)`");
                return false;
            }
            this.advance();
            return value;
        }

        /**
         * Advances to the next token.
         */
        private void advance() {
            this.current = this.nextToken();
        }

        /**
         * Lexes one token and polls every crossed threshold.
         *
         * @return the next token
         */
        @NotNull
        private Token nextToken() {
            while (this.position < this.text.length()
                    && TextNames.isHorizontalSpace(this.text.charAt(this.position))) {
                this.position++;
                this.pollThrough(this.position);
            }
            if (this.position >= this.text.length()) {
                return new Token(Kind.END, this.text.length(), this.text.length());
            }
            final int start = this.position;
            final char currentChar = this.text.charAt(this.position);
            switch (currentChar) {
                case '(' -> {
                    this.position++;
                    this.pollThrough(this.position);
                    return new Token(Kind.LEFT, start, this.position);
                }
                case ')' -> {
                    this.position++;
                    this.pollThrough(this.position);
                    return new Token(Kind.RIGHT, start, this.position);
                }
                case '!' -> {
                    this.position++;
                    this.pollThrough(this.position);
                    return new Token(Kind.NOT, start, this.position);
                }
                case '&' -> {
                    if (this.position + 1 < this.text.length() && this.text.charAt(this.position + 1) == '&') {
                        this.position += 2;
                        this.pollThrough(this.position);
                        return new Token(Kind.AND, start, this.position);
                    }
                }
                case '|' -> {
                    if (this.position + 1 < this.text.length() && this.text.charAt(this.position + 1) == '|') {
                        this.position += 2;
                        this.pollThrough(this.position);
                        return new Token(Kind.OR, start, this.position);
                    }
                }
                default -> {
                    if (TextNames.isMacroNameStart(currentChar)) {
                        this.position++;
                        while (this.position < this.text.length()
                                && TextNames.isMacroNamePart(this.text.charAt(this.position))) {
                            this.position++;
                            this.pollThrough(this.position);
                        }
                        final String word = this.text.substring(start, this.position);
                        return new Token(wordKind(word), start, this.position);
                    }
                    if (currentChar >= '0' && currentChar <= '9') {
                        this.position++;
                        while (this.position < this.text.length()) {
                            final char digit = this.text.charAt(this.position);
                            if (digit < '0' || digit > '9') {
                                break;
                            }
                            this.position++;
                            this.pollThrough(this.position);
                        }
                        return new Token(Kind.DIGITS, start, this.position);
                    }
                }
            }
            this.position += Character.charCount(this.text.codePointAt(this.position));
            this.pollThrough(this.position);
            return new Token(Kind.INVALID, start, this.position);
        }

        /**
         * Polls cancellation for each crossed threshold.
         *
         * @param scannedThrough the exclusive scanned offset
         */
        private void pollThrough(final int scannedThrough) {
            while (scannedThrough >= this.nextPoll) {
                this.context.cancellation().checkCancelled();
                if (this.nextPoll > Integer.MAX_VALUE - POLL_INTERVAL) {
                    this.nextPoll = Integer.MAX_VALUE;
                    return;
                }
                this.nextPoll += POLL_INTERVAL;
            }
        }

        /**
         * Reports the standard unexpected-token detail.
         *
         * @param token the offending token or end marker
         */
        private void failUnexpected(@NotNull final Token token) {
            if (token.kind == Kind.END) {
                this.fail(token, "unexpected end of condition");
                return;
            }
            this.fail(token, "unexpected `" + excerpt(token.text(this.text)) + "`");
        }

        /**
         * Reports the first invalid-condition diagnostic.
         *
         * @param token the token that anchors an exact diagnostic
         * @param detail the exact error detail
         */
        private void fail(@NotNull final Token token, @NotNull final String detail) {
            if (this.proof != null) {
                return;
            }
            final Span anchor;
            if (this.exact) {
                final int start = this.expandedSpan.start() + token.start;
                final int end = this.expandedSpan.start() + token.end;
                anchor = this.line.unit().span(start, end);
            } else {
                anchor = this.line.argument();
            }
            this.proof = this.context.diagnostics().error(
                    PreprocessCodes.INVALID_CONDITION,
                    anchor,
                    Arg.text("detail", detail));
        }
    }

    /**
     * Classifies one reserved or ordinary macro-name word.
     *
     * @param word the exact parsed word
     * @return its token kind
     */
    @NotNull
    private static Kind wordKind(@NotNull final String word) {
        return switch (word) {
            case "defined" -> Kind.DEFINED;
            case "true" -> Kind.TRUE;
            case "false" -> Kind.FALSE;
            case "and" -> Kind.AND;
            case "or" -> Kind.OR;
            case "not" -> Kind.NOT;
            default -> Kind.WORD;
        };
    }

    /**
     * Removes leading and trailing horizontal space from a macro value.
     *
     * @param text the expanded macro body
     * @return the horizontally trimmed value
     */
    @NotNull
    private static String trimHorizontal(@NotNull final String text) {
        int start = 0;
        while (start < text.length() && TextNames.isHorizontalSpace(text.charAt(start))) {
            start++;
        }
        int end = text.length();
        while (end > start && TextNames.isHorizontalSpace(text.charAt(end - 1))) {
            end--;
        }
        return text.substring(start, end);
    }

    /**
     * Truncates one diagnostic excerpt at a code-point boundary.
     *
     * @param text the complete token or value
     * @return at most 64 UTF-16 units
     */
    @NotNull
    private static String excerpt(@NotNull final String text) {
        if (text.length() <= MAX_EXCERPT) {
            return text;
        }
        int end = MAX_EXCERPT;
        if (Character.isLowSurrogate(text.charAt(end)) && Character.isHighSurrogate(text.charAt(end - 1))) {
            end--;
        }
        return text.substring(0, end);
    }

    /**
     * Enumerates condition token categories.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private enum Kind {

        /**
         * Opening parenthesis.
         */
        LEFT,

        /**
         * Closing parenthesis.
         */
        RIGHT,

        /**
         * Unary negation.
         */
        NOT,

        /**
         * Conjunction.
         */
        AND,

        /**
         * Disjunction.
         */
        OR,

        /**
         * Reserved defined test.
         */
        DEFINED,

        /**
         * Reserved true literal.
         */
        TRUE,

        /**
         * Reserved false literal.
         */
        FALSE,

        /**
         * Ordinary macro name.
         */
        WORD,

        /**
         * Decimal digit run.
         */
        DIGITS,

        /**
         * Unrecognized code point.
         */
        INVALID,

        /**
         * End of condition.
         */
        END
    }

    /**
     * Stores one token's kind and expanded-text bounds.
     *
     * @param kind the token category
     * @param start the inclusive offset
     * @param end the exclusive offset
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Token(@NotNull Kind kind, int start, int end) {

        /**
         * Validates the token category and ordered bounds.
         *
         * @throws NullPointerException if {@code kind} is {@code null}
         * @throws IllegalArgumentException if the bounds are not ordered
         */
        @SuppressWarnings("RequireJavadocComplete")
        private Token {
            Objects.requireNonNull(kind, "kind");
            if (start < 0 || start > end) {
                throw new IllegalArgumentException("invalid token bounds " + start + ".." + end);
            }
        }

        /**
         * Slices this token from its containing text.
         *
         * @param text the complete expanded condition
         * @return the exact token spelling
         */
        @NotNull
        private String text(@NotNull final String text) {
            return text.substring(this.start, this.end);
        }
    }
}
