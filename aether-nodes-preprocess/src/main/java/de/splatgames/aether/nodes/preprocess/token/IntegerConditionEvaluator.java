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

import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.diagnostic.report.ErrorReported;
import de.splatgames.aether.nodes.kind.KindRegistry;
import de.splatgames.aether.nodes.kind.KindSet;
import de.splatgames.aether.nodes.kind.SyntaxKind;
import de.splatgames.aether.nodes.lex.TokenInput;
import de.splatgames.aether.nodes.lex.literal.EscapeSyntax;
import de.splatgames.aether.nodes.lex.literal.Escapes;
import de.splatgames.aether.nodes.lex.literal.IntegerLiterals;
import de.splatgames.aether.nodes.lex.literal.IntegerResult;
import de.splatgames.aether.nodes.preprocess.PreprocessCodes;
import de.splatgames.aether.nodes.preprocess.directive.Condition;
import de.splatgames.aether.nodes.preprocess.directive.ConditionEvaluator;
import de.splatgames.aether.nodes.preprocess.directive.DirectiveLine;
import de.splatgames.aether.nodes.preprocess.token.internal.IntegerExpression;
import de.splatgames.aether.nodes.source.Span;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;

/**
 * Evaluates C-style 64-bit integer expressions for token conditional directives.
 *
 * <h2>Grammar and values</h2>
 * The accepted grammar contains integer and character literals, identifiers, the configured defined operator,
 * parentheses, prefix {@code + - ! ~}, multiplicative through logical binary operators, and right-associative
 * {@code ?:}. Values use the C preprocessor model of signed {@code intmax_t} and unsigned {@code uintmax_t}: each value
 * stores 64 bits and an unsigned flag, and mixed arithmetic uses the unsigned interpretation. Evaluation is iterative
 * and linear in the significant token count after macro expansion.
 *
 * <p>Logical operators and {@code ?:} suppress evaluation diagnostics in operands whose values cannot affect the
 * result. Token and grammar errors are still reported before evaluation. Division by zero reports {@code AN0427}; a
 * live signed
 * overflow or integer magnitude above the unsigned range reports {@code AN0428}; strict undefined identifiers report
 * {@code AN0429}. A warning promoted by diagnostic policy makes the condition invalid.
 *
 * <h2>Character constants</h2>
 * A character constant contains exactly one Unicode code point after decoding simple, octal, and exactly two-digit
 * hexadecimal escapes. Its value is that code point. Multi-character constants and variable-length hexadecimal escapes
 * are rejected; this deliberately differs from implementation-defined C compiler extensions. Unsuffixed decimal
 * magnitudes above {@link Long#MAX_VALUE} become unsigned without a compatibility warning, and comma expressions are
 * rejected.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=integerConditionEvaluator :
 * final Map<String, SyntaxKind> operators = Map.ofEntries(
 *         Map.entry("(", KINDS.kind(Kind.L_PAREN)),
 *         Map.entry(")", KINDS.kind(Kind.R_PAREN)),
 *         Map.entry("!", KINDS.kind(Kind.BANG)),
 *         Map.entry("~", KINDS.kind(Kind.TILDE)),
 *         Map.entry("+", KINDS.kind(Kind.PLUS)),
 *         Map.entry("-", KINDS.kind(Kind.MINUS)),
 *         Map.entry("*", KINDS.kind(Kind.STAR)),
 *         Map.entry("/", KINDS.kind(Kind.SLASH)),
 *         Map.entry("%", KINDS.kind(Kind.PERCENT)),
 *         Map.entry("<<", KINDS.kind(Kind.SHIFT_LEFT)),
 *         Map.entry(">>", KINDS.kind(Kind.SHIFT_RIGHT)),
 *         Map.entry("<", KINDS.kind(Kind.LESS)),
 *         Map.entry(">", KINDS.kind(Kind.GREATER)),
 *         Map.entry("<=", KINDS.kind(Kind.LESS_EQUAL)),
 *         Map.entry(">=", KINDS.kind(Kind.GREATER_EQUAL)),
 *         Map.entry("==", KINDS.kind(Kind.EQUAL_EQUAL)),
 *         Map.entry("!=", KINDS.kind(Kind.NOT_EQUAL)),
 *         Map.entry("&", KINDS.kind(Kind.AMP)),
 *         Map.entry("^", KINDS.kind(Kind.CARET)),
 *         Map.entry("|", KINDS.kind(Kind.PIPE)),
 *         Map.entry("&&", KINDS.kind(Kind.AND_AND)),
 *         Map.entry("||", KINDS.kind(Kind.OR_OR)),
 *         Map.entry("?", KINDS.kind(Kind.QUESTION)),
 *         Map.entry(":", KINDS.kind(Kind.COLON)));
 * final IntegerConditionEvaluator.OperatorKinds kinds =
 *         new IntegerConditionEvaluator.OperatorKinds(
 *                 operators,
 *                 KindSet.of(KINDS.kind(Kind.NUMBER)),
 *                 KindSet.of(KINDS.kind(Kind.CHAR)));
 * return IntegerConditionEvaluator.of(
 *         IntegerConditionEvaluator.IdentifierPolicy.ZERO, kinds);
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Thread safety</h2>
 * Instances are immutable, thread-safe, and reusable by concurrent preprocessing runs. Equality remains identity-based.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see TokenPreprocessor.Builder#conditionals
 */
public final class IntegerConditionEvaluator implements ConditionEvaluator<TokenDirectiveContext> {

    /**
     * Fixed operator spellings in validation order.
     */
    private static final List<String> OPERATOR_SPELLINGS = List.of(
            "(", ")", "!", "~", "+", "-", "*", "/", "%", "<<", ">>", "<", ">", "<=", ">=", "==",
            "!=", "&", "^", "|", "&&", "||", "?", ":");

    /**
     * Accepted character-constant escape syntax.
     */
    private static final EscapeSyntax CHARACTER_ESCAPES = EscapeSyntax.none()
            .withSimple('\'', '\'')
            .withSimple('"', '"')
            .withSimple('?', '?')
            .withSimple('\\', '\\')
            .withSimple('a', (char) 7)
            .withSimple('b', '\b')
            .withSimple('f', '\f')
            .withSimple('n', '\n')
            .withSimple('r', '\r')
            .withSimple('t', '\t')
            .withSimple('v', (char) 11)
            .withOctal()
            .withHex2();

    /**
     * Handling of ordinary identifiers.
     */
    @NotNull private final IdentifierPolicy policy;
    /**
     * Immutable operator and literal kinds.
     */
    @NotNull private final OperatorKinds kinds;
    /**
     * Reverse operator lookup by kind identity.
     */
    @NotNull private final Map<SyntaxKind, String> operatorsByKind;

    /**
     * Selects how an ordinary identifier contributes to a condition.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public enum IdentifierPolicy {
        /**
         * Evaluates every ordinary identifier as signed zero without a diagnostic.
         */
        ZERO,
        /**
         * Reports {@code AN0429} for every live ordinary identifier and evaluates it as signed zero.
         */
        ERROR
    }

    /**
     * Binds condition operators and literal categories to one kind registry.
     *
     * <p>The map may omit operators; a token for an omitted construct is not valid in a condition. Its iteration order
     * is unspecified. Operator values are pairwise distinct significant non-EOF token kinds. Parentheses are either
     * both present or both absent. Integer, character, and operator sets are disjoint and use one registry.
     *
     * @param operators operator spellings to their token kinds
     * @param integerLiterals token kinds decoded as integer constants
     * @param charLiterals token kinds decoded as character constants
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record OperatorKinds(@NotNull Map<String, SyntaxKind> operators,
            @NotNull KindSet integerLiterals,
            @NotNull KindSet charLiterals) {

        /**
         * Copies and validates all classifications.
         *
         * @throws NullPointerException if a component, key, or value is {@code null}
         * @throws IllegalArgumentException if an operator, token category, uniqueness, or registry rule is violated
         */
        @SuppressWarnings("RequireJavadocComplete")
        public OperatorKinds {
            Objects.requireNonNull(operators, "operators");
            Objects.requireNonNull(integerLiterals, "integerLiterals");
            Objects.requireNonNull(charLiterals, "charLiterals");
            final Map<String, SyntaxKind> copied = Map.copyOf(operators);
            final TreeSet<String> unknown = new TreeSet<>(copied.keySet());
            unknown.removeAll(OPERATOR_SPELLINGS);
            if (!unknown.isEmpty()) {
                throw new IllegalArgumentException("unknown condition operators: " + unknown);
            }
            if (copied.containsKey("(") != copied.containsKey(")")) {
                throw new IllegalArgumentException("condition parentheses must be configured together");
            }
            final Set<SyntaxKind> seen = new HashSet<>();
            final KindRegistry registry = integerLiterals.registry();
            if (charLiterals.registry() != registry) {
                throw new IllegalArgumentException("condition kinds belong to different registries");
            }
            for (final String spelling : OPERATOR_SPELLINGS) {
                final SyntaxKind kind = copied.get(spelling);
                if (kind == null) {
                    continue;
                }
                requireSignificant(kind, spelling);
                if (kind.registry() != registry) {
                    throw new IllegalArgumentException("condition kinds belong to different registries");
                }
                if (!seen.add(kind)) {
                    throw new IllegalArgumentException("two condition operators use kind " + kind);
                }
                if (integerLiterals.contains(kind) || charLiterals.contains(kind)) {
                    throw new IllegalArgumentException("condition literal and operator kinds overlap at " + kind);
                }
            }
            for (final SyntaxKind kind : integerLiterals.toList()) {
                requireSignificant(kind, "integer literal");
                if (charLiterals.contains(kind)) {
                    throw new IllegalArgumentException("integer and character literal kinds overlap at " + kind);
                }
            }
            for (final SyntaxKind kind : charLiterals.toList()) {
                requireSignificant(kind, "character literal");
            }
            operators = copied;
        }

        /**
         * Returns a bounded deterministic classification summary.
         *
         * @return operator count and literal kind sets
         */
        @NotNull
        @Override
        public String toString() {
            return "OperatorKinds[operators=" + this.operators.size()
                    + ", integerLiterals=" + this.integerLiterals
                    + ", charLiterals=" + this.charLiterals + ']';
        }

        /**
         * Rejects trivia, EOF, node, and error-only classifications.
         *
         * @param kind candidate token kind
         * @param use configuration use for the message
         * @throws NullPointerException if {@code kind} is {@code null}
         * @throws IllegalArgumentException if the kind is not a significant non-EOF token
         */
        private static void requireSignificant(@NotNull final SyntaxKind kind,
                @NotNull final String use) {
            Objects.requireNonNull(kind, "kind");
            if (!kind.isToken() || kind.isTrivia() || kind.isEof()) {
                throw new IllegalArgumentException(use + " kind must be a significant non-EOF token: " + kind);
            }
        }
    }

    /**
     * Creates one immutable evaluator.
     *
     * @param policy ordinary-identifier policy
     * @param kinds operator and literal classifications
     * @return a new evaluator
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Contract(value = "_, _ -> new", pure = true)
    public static IntegerConditionEvaluator of(@NotNull final IdentifierPolicy policy,
            @NotNull final OperatorKinds kinds) {
        return new IntegerConditionEvaluator(policy, kinds);
    }

    /**
     * Copies reverse lookup data from validated kinds.
     *
     * @param policy identifier policy
     * @param kinds validated classifications
     * @throws NullPointerException if an argument is {@code null}
     */
    private IntegerConditionEvaluator(@NotNull final IdentifierPolicy policy,
            @NotNull final OperatorKinds kinds) {
        this.policy = Objects.requireNonNull(policy, "policy");
        this.kinds = Objects.requireNonNull(kinds, "kinds");
        final HashMap<SyntaxKind, String> reverse = new HashMap<>();
        for (final String spelling : OPERATOR_SPELLINGS) {
            final SyntaxKind kind = kinds.operators().get(spelling);
            if (kind != null) {
                reverse.put(kind, spelling);
            }
        }
        this.operatorsByKind = Map.copyOf(reverse);
    }

    /**
     * Expands, parses, and evaluates one conditional directive argument.
     *
     * @param context active token directive context
     * @param line exact directive being evaluated
     * @return true, false, or an already-diagnosed invalid result
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if configured kinds belong to another registry
     */
    @NotNull
    @Override
    public Condition evaluate(@NotNull final TokenDirectiveContext context,
            @NotNull final DirectiveLine line) {
        Objects.requireNonNull(context, "context");
        Objects.requireNonNull(line, "line");
        if (this.kinds.integerLiterals().registry() != context.vocabulary().registry()) {
            throw new IllegalArgumentException("condition kinds belong to another vocabulary");
        }
        final TokenSlice expanded = context.expand(context.argumentTokens(line), true);
        final int[] significant = expanded.significant();
        if (significant.length == 0) {
            final ErrorReported proof = context.diagnostics().error(
                    PreprocessCodes.MISSING_CONDITION, line.nameSpan(),
                    Arg.keyword("keyword", line.name()));
            return new Condition.Invalid(proof);
        }

        final TokenInput tokens = expanded.tokens();
        final ArrayList<IntegerExpression.Input> classified = new ArrayList<>(significant.length);
        for (int ordinal = 0; ordinal < significant.length; ordinal++) {
            if ((ordinal & 1023) == 0) {
                context.cancellation().checkCancelled();
            }
            final int index = significant[ordinal];
            final SyntaxKind kind = tokens.kind(index);
            final Span span = span(tokens, index);
            if (kind == context.vocabulary().errorToken()) {
                final ErrorReported proof = context.diagnostics().findErrorProof();
                if (proof != null) {
                    return new Condition.Invalid(proof);
                }
                return invalid(context, span,
                        "token " + tokens.text(index) + " is not valid in conditions");
            }
            if (this.kinds.integerLiterals().contains(kind)) {
                final LiteralResult literal = integer(tokens.text(index));
                if (literal.error != null) {
                    return invalid(context, span, literal.error);
                }
                classified.add(IntegerExpression.Input.value(
                        Objects.requireNonNull(literal.value, "literal value"),
                        tokens.text(index), span, literal.overflow));
                continue;
            }
            if (this.kinds.charLiterals().contains(kind)) {
                final LiteralResult literal = character(tokens.text(index));
                if (literal.error != null) {
                    return invalid(context, span, literal.error);
                }
                classified.add(IntegerExpression.Input.value(
                        Objects.requireNonNull(literal.value, "literal value"),
                        tokens.text(index), span, false));
                continue;
            }
            final String operator = this.operatorsByKind.get(kind);
            if (operator != null) {
                classified.add(IntegerExpression.Input.operator(operator, span));
                continue;
            }
            if (context.identifiers().contains(kind)) {
                final String name = tokens.text(index);
                if (context.definedOperator() != null && context.definedOperator().equals(name)) {
                    final DefinedResult defined = defined(context, tokens, significant, ordinal);
                    if (defined.error != null) {
                        return invalid(context, span, defined.error);
                    }
                    classified.add(IntegerExpression.Input.value(
                            new IntegerExpression.Value(defined.value ? 1 : 0, false),
                            name, span, false));
                    ordinal = defined.lastOrdinal;
                } else {
                    classified.add(IntegerExpression.Input.identifier(name, span));
                }
                continue;
            }
            return invalid(context, span,
                    "token " + tokens.text(index) + " is not valid in conditions");
        }

        final IntegerExpression.ParseResult parsed = IntegerExpression.parse(
                classified, context.cancellation());
        if (parsed.error() != null) {
            return invalid(context, parsed.error().anchor(), parsed.error().detail());
        }
        final EvaluationProblems problems = new EvaluationProblems(context, this.policy);
        final IntegerExpression.Value value = Objects.requireNonNull(parsed.expression(), "expression")
                .evaluate(problems, context.cancellation());
        return problems.first == null
                ? Condition.of(value.truth()) : new Condition.Invalid(problems.first);
    }

    /**
     * Returns the ordinary-identifier policy.
     *
     * @return immutable configured policy
     */
    @NotNull
    @Contract(pure = true)
    public IdentifierPolicy policy() {
        return this.policy;
    }

    /**
     * Returns operator and literal classifications.
     *
     * @return immutable configured kinds
     */
    @NotNull
    @Contract(pure = true)
    public OperatorKinds kinds() {
        return this.kinds;
    }

    /**
     * Returns a bounded deterministic evaluator summary.
     *
     * @return policy and configured operator count
     */
    @NotNull
    @Override
    public String toString() {
        return "IntegerConditionEvaluator[policy=" + this.policy
                + ", operators=" + this.kinds.operators().size() + ']';
    }

    /**
     * Parses the protected defined operator and its identifier operand.
     *
     * @param context active callback context
     * @param tokens expanded token input
     * @param significant significant token indices
     * @param ordinal defined token ordinal
     * @return parsed truth value and final consumed ordinal, or an error detail
     */
    @NotNull
    private DefinedResult defined(@NotNull final TokenDirectiveContext context,
            @NotNull final TokenInput tokens,
            @NotNull final int[] significant,
            final int ordinal) {
        int nameOrdinal = ordinal + 1;
        boolean parenthesized = false;
        if (nameOrdinal < significant.length
                && "(".equals(this.operatorsByKind.get(tokens.kind(significant[nameOrdinal])))) {
            parenthesized = true;
            nameOrdinal++;
        }
        if (nameOrdinal >= significant.length
                || !context.identifiers().contains(tokens.kind(significant[nameOrdinal]))) {
            return new DefinedResult(false, ordinal,
                    "operator " + context.definedOperator() + " requires an identifier");
        }
        int last = nameOrdinal;
        if (parenthesized) {
            final int closeOrdinal = nameOrdinal + 1;
            if (closeOrdinal >= significant.length
                    || !")".equals(this.operatorsByKind.get(tokens.kind(significant[closeOrdinal])))) {
                return new DefinedResult(false, ordinal,
                        "operator " + context.definedOperator() + " requires an identifier");
            }
            last = closeOrdinal;
        }
        final String name = tokens.text(significant[nameOrdinal]);
        return new DefinedResult(context.isDefined(name), last, null);
    }

    /**
     * Parses one integer constant into wrapped 64-bit bits and signedness.
     *
     * @param text exact token spelling
     * @return decoded value, overflow marker, or syntax detail
     */
    @NotNull
    private static LiteralResult integer(@NotNull final String text) {
        int suffixStart = text.length();
        while (suffixStart > 0) {
            final char character = text.charAt(suffixStart - 1);
            if (character != 'u' && character != 'U' && character != 'l' && character != 'L') {
                break;
            }
            suffixStart--;
        }
        final String suffix = text.substring(suffixStart);
        if (!validSuffix(suffix)) {
            return LiteralResult.error("invalid integer constant " + text);
        }
        final int radix;
        final int digitsStart;
        if (suffixStart >= 2 && text.charAt(0) == '0'
                && (text.charAt(1) == 'x' || text.charAt(1) == 'X')) {
            radix = 16;
            digitsStart = 2;
        } else if (suffixStart >= 2 && text.charAt(0) == '0'
                && (text.charAt(1) == 'b' || text.charAt(1) == 'B')) {
            radix = 2;
            digitsStart = 2;
        } else if (suffixStart > 1 && text.charAt(0) == '0') {
            radix = 8;
            digitsStart = 0;
        } else {
            radix = 10;
            digitsStart = 0;
        }
        final String digits = text.substring(digitsStart, suffixStart);
        if (floating(digits, radix)) {
            return LiteralResult.error("floating constant " + text + " is not allowed");
        }
        final IntegerResult result = IntegerLiterals.parseLong(
                text, digitsStart, suffixStart, radix, -1, true);
        if (result instanceof IntegerResult.Malformed) {
            return LiteralResult.error("invalid integer constant " + text);
        }
        final boolean suffixUnsigned = suffix.indexOf('u') >= 0 || suffix.indexOf('U') >= 0;
        if (result instanceof final IntegerResult.Value value) {
            return LiteralResult.value(
                    new IntegerExpression.Value(value.bits(), suffixUnsigned || value.bits() < 0), false);
        }
        long wrapped = 0;
        for (int index = digitsStart; index < suffixStart; index++) {
            final int digit = digit(text.charAt(index));
            if (digit < 0 || digit >= radix) {
                return LiteralResult.error("invalid integer constant " + text);
            }
            wrapped = wrapped * radix + digit;
        }
        return LiteralResult.value(new IntegerExpression.Value(wrapped, true), true);
    }

    /**
     * Parses one single-code-point character constant.
     *
     * @param text exact token spelling
     * @return decoded signed value or syntax detail
     */
    @NotNull
    private static LiteralResult character(@NotNull final String text) {
        final int quote = text.indexOf('\'');
        if (quote < 0 || quote > 2 || !validCharacterPrefix(text.substring(0, quote))
                || text.length() <= quote + 1 || text.charAt(text.length() - 1) != '\'') {
            return LiteralResult.error("invalid character constant " + text);
        }
        final boolean[] malformed = new boolean[1];
        final String decoded = Escapes.decode(
                text, quote + 1, text.length() - 1, CHARACTER_ESCAPES,
                (start, end, problem) -> malformed[0] = true);
        if (malformed[0] || decoded.codePointCount(0, decoded.length()) != 1) {
            return LiteralResult.error("invalid character constant " + text);
        }
        return LiteralResult.value(new IntegerExpression.Value(decoded.codePointAt(0), false), false);
    }

    /**
     * Reports whether a character-literal prefix is supported.
     *
     * @param prefix text preceding the opening quote
     * @return whether the prefix is empty, {@code L}, {@code u}, {@code U}, or {@code u8}
     */
    private static boolean validCharacterPrefix(@NotNull final String prefix) {
        return prefix.isEmpty() || "L".equals(prefix) || "u".equals(prefix)
                || "U".equals(prefix) || "u8".equals(prefix);
    }

    /**
     * Reports whether a case-insensitive C integer suffix is accepted.
     *
     * @param suffix suffix after the digit sequence
     * @return whether it is empty or a valid combination of unsigned and long markers
     */
    private static boolean validSuffix(@NotNull final String suffix) {
        if (suffix.contains("lL") || suffix.contains("Ll")) {
            return false;
        }
        final String lower = suffix.toLowerCase(java.util.Locale.ROOT);
        return lower.isEmpty() || "u".equals(lower) || "l".equals(lower) || "ll".equals(lower)
                || "ul".equals(lower) || "lu".equals(lower)
                || "ull".equals(lower) || "llu".equals(lower);
    }

    /**
     * Reports a floating marker in the digit body.
     *
     * @param digits prefix-free digit body
     * @param radix selected integer radix, possibly tentatively octal for a leading-zero spelling
     * @return whether the spelling has a decimal or hexadecimal floating marker
     */
    private static boolean floating(@NotNull final String digits, final int radix) {
        if (digits.indexOf('.') >= 0) {
            return true;
        }
        return radix == 16
                ? digits.indexOf('p') >= 0 || digits.indexOf('P') >= 0
                : radix != 2 && (digits.indexOf('e') >= 0 || digits.indexOf('E') >= 0);
    }

    /**
     * Returns one ASCII digit value.
     *
     * @param character candidate digit
     * @return value from zero through fifteen, or {@code -1}
     */
    private static int digit(final char character) {
        if (character >= '0' && character <= '9') {
            return character - '0';
        }
        if (character >= 'a' && character <= 'f') {
            return character - 'a' + 10;
        }
        if (character >= 'A' && character <= 'F') {
            return character - 'A' + 10;
        }
        return -1;
    }

    /**
     * Returns one token's live source span.
     *
     * @param tokens token input
     * @param index token index
     * @return token location
     */
    @NotNull
    private static Span span(@NotNull final TokenInput tokens, final int index) {
        return Span.of(tokens.unitId(index), tokens.start(index), tokens.end(index));
    }

    /**
     * Reports one syntax error and constructs an invalid result.
     *
     * @param context active callback context
     * @param anchor diagnostic anchor
     * @param detail syntax detail
     * @return invalid condition carrying the new proof
     */
    @NotNull
    private static Condition invalid(@NotNull final TokenDirectiveContext context,
            @NotNull final Span anchor,
            @NotNull final String detail) {
        final ErrorReported proof = context.diagnostics().error(
                PreprocessCodes.INVALID_CONDITION, anchor, Arg.text("detail", detail));
        return new Condition.Invalid(proof);
    }

    /**
     * Stores one decoded literal or its syntax detail.
     *
     * @param value decoded value, or {@code null}
     * @param overflow whether the value wrapped beyond 64 unsigned bits
     * @param error syntax detail, or {@code null}
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record LiteralResult(@Nullable IntegerExpression.Value value,
            boolean overflow,
            @Nullable String error) {

        /**
         * Creates one successful literal result.
         *
         * @param value decoded value
         * @param overflow whether the value wrapped beyond 64 unsigned bits
         * @return successful result
         */
        @NotNull
        private static LiteralResult value(@NotNull final IntegerExpression.Value value,
                final boolean overflow) {
            return new LiteralResult(value, overflow, null);
        }

        /**
         * Creates one failed literal result.
         *
         * @param error syntax detail
         * @return failed result
         */
        @NotNull
        private static LiteralResult error(@NotNull final String error) {
            return new LiteralResult(null, false, error);
        }
    }

    /**
     * Stores one parsed defined operation.
     *
     * @param value whether the named macro exists
     * @param lastOrdinal final consumed significant ordinal
     * @param error syntax detail, or {@code null}
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record DefinedResult(boolean value,
            int lastOrdinal,
            @Nullable String error) {
    }

    /**
     * Translates live evaluation problems into diagnostics and retains the first effective error proof.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class EvaluationProblems implements IntegerExpression.ProblemSink {

        /**
         * Active callback context.
         */
        @NotNull private final TokenDirectiveContext context;
        /**
         * Ordinary identifier policy.
         */
        @NotNull private final IdentifierPolicy policy;
        /**
         * First error or promoted warning proof.
         */
        @Nullable private ErrorReported first;

        /**
         * Creates one evaluation-local receiver.
         *
         * @param context active callback context
         * @param policy ordinary identifier policy
         */
        private EvaluationProblems(@NotNull final TokenDirectiveContext context,
                @NotNull final IdentifierPolicy policy) {
            this.context = context;
            this.policy = policy;
        }

        /**
         * Reports {@code AN0427}.
         *
         * @param operator division or remainder operator span
         */
        @Override
        public void divisionByZero(@NotNull final Span operator) {
            this.accept(this.context.diagnostics().error(
                    PreprocessCodes.DIVISION_BY_ZERO_IN_CONDITION, operator));
        }

        /**
         * Reports {@code AN0428}, retaining a proof only when policy promotes it.
         *
         * @param location literal or operator span
         */
        @Override
        public void overflow(@NotNull final Span location) {
            this.accept(this.context.diagnostics().report(
                    PreprocessCodes.OVERFLOW_IN_CONDITION, location));
        }

        /**
         * Reports {@code AN0429} only under the strict identifier policy.
         *
         * @param location identifier span
         * @param name exact identifier spelling
         */
        @Override
        public void undefined(@NotNull final Span location,
                @NotNull final String name) {
            if (this.policy == IdentifierPolicy.ERROR) {
                this.accept(this.context.diagnostics().error(
                        PreprocessCodes.UNDEFINED_IDENTIFIER_IN_CONDITION,
                        location, Arg.code("name", name)));
            }
        }

        /**
         * Retains the first effective error proof.
         *
         * @param proof emitted proof, or {@code null} for an unpromoted warning
         */
        private void accept(@Nullable final ErrorReported proof) {
            if (this.first == null && proof != null) {
                this.first = proof;
            }
        }
    }
}
