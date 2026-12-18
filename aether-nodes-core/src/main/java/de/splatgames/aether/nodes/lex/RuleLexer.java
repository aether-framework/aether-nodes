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

package de.splatgames.aether.nodes.lex;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.kind.EnumKinds;
import de.splatgames.aether.nodes.kind.KindDeclaration;
import de.splatgames.aether.nodes.kind.SyntaxKind;
import de.splatgames.aether.nodes.kind.Vocabulary;
import org.jetbrains.annotations.CheckReturnValue;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;

/**
 * Builds a closed, table-dispatched lexer from common lexical rules.
 *
 * <p>A rule lexer supports vocabulary punctuation, identifiers with reserved-keyword resolution, whitespace,
 * line terminators, line and block comments, quoted literals, shaped numbers and explicit hand-written escape hatches.
 * It does not record a grammar, use regular expressions or manage lexer modes on behalf of a language. Modal or
 * language-specific scanning remains available through {@link Builder#custom(CharClass, Lexer)} or a hand-written
 * {@link Lexer}.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=ruleLexerBasics :
 * final Lexer lexer = RuleLexer.builder(KINDS.vocabulary())
 *         .whitespace(CharClass.HORIZONTAL_SPACE, KINDS.kind(TinyKind.WHITESPACE))
 *         .identifiers(CharClass.ASCII_IDENT_START, CharClass.ASCII_IDENT_PART,
 *                 KINDS.kind(TinyKind.IDENT))
 *         .number(NumberShape.decimalInteger(), KINDS.kind(TinyKind.NUMBER))
 *         .punctuation()
 *         .build();
 * final TokenBuffer tokens = Tokenizer.tokenize(unit, KINDS.vocabulary(), lexer);
 * return tokens.dump();
 * }
 * <!-- @formatter:on -->
 *
 * <p>An enum builder maps declaration constants through the supplied binding:
 *
 * <!-- @formatter:off -->
 * {@snippet lang=java id=ruleLexerEnum :
 * final Lexer lexer = RuleLexer.builder(KINDS)
 *         .whitespace(CharClass.HORIZONTAL_SPACE, TinyKind.WHITESPACE)
 *         .identifiers(CharClass.ASCII_IDENT_START, CharClass.ASCII_IDENT_PART, TinyKind.IDENT)
 *         .number(NumberShape.decimalInteger(), TinyKind.NUMBER)
 *         .punctuation()
 *         .build();
 * final TokenBuffer tokens = Tokenizer.tokenize(unit, KINDS.vocabulary(), lexer);
 * return tokens.dump();
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Matching</h2>
 * Built-in candidates compete by consumed UTF-16 length; the longest match wins and registration order breaks ties.
 * Punctuation uses a trie and therefore never scans the vocabulary's punctuation list per token. Reserved keywords are
 * resolved only after an identifier is consumed. A word-shaped fixed token should instead be declared with
 * {@link de.splatgames.aether.nodes.kind.KindSpec#keyword(String)} when identifier lookup must produce it. Contextual
 * keywords and keyword texts that are not identifier-shaped are never produced automatically.
 *
 * <p>Hand-written custom rules take precedence over every built-in candidate at the same first code point, in custom
 * registration order. Their side effects cannot be speculatively rolled back. Unknown consecutive code points are
 * combined into one error token with one {@code AN0100} diagnostic.
 *
 * <h2>Performance</h2>
 * Dispatch examines an immutable candidate array selected by the first code point. Each candidate scan is linear in
 * the extent it examines. Punctuation matching is proportional to the longest matching punctuation text and performs
 * a binary search over each trie node's outgoing edges. Scanning allocates only when a diagnostic is reported.
 *
 * <h2>Thread safety</h2>
 * A {@link Builder} or {@link EnumBuilder} is mutable, confined to one thread and single use. A built lexer is
 * immutable, thread-safe and reusable across source units and restarts.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Lexer
 * @see NumberShape
 */
public final class RuleLexer {

    /**
     * Sentinel returned by a rule that cannot start at the cursor.
     */
    private static final long NO_MATCH = -1L;

    /**
     * Packed status bit indicating a missing closing delimiter.
     */
    private static final int UNTERMINATED = 1;

    /**
     * Packed status bit indicating an invalid numeric extent.
     */
    private static final int MALFORMED = 1 << 1;

    /**
     * Mask for the exclusive source offset in a packed result.
     */
    private static final long END_MASK = 0x7FFF_FFFFL;

    /**
     * Maximum bounded length of a builder or built-lexer description.
     */
    private static final int DESCRIPTION_LIMIT = 512;

    /**
     * Prevents construction of the factory holder.
     */
    private RuleLexer() {
    }

    /**
     * Creates an empty single-use builder bound to a vocabulary snapshot.
     *
     * <p>The call runs no lexer callback or character-class predicate. The same vocabulary must be supplied when the
     * built lexer is run; a registry mismatch is a lexer contract violation handled by the driver.
     *
     * @param vocabulary the immutable vocabulary used for punctuation, keywords and the error-token kind
     * @return a fresh empty builder
     * @throws NullPointerException if {@code vocabulary} is {@code null}
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "_ -> new", pure = true)
    public static Builder builder(@NotNull final Vocabulary vocabulary) {
        return new Builder(Objects.requireNonNull(vocabulary, "vocabulary"));
    }

    /**
     * Creates an enum-facing single-use builder from one declaration mapping.
     *
     * <p>The mapping's cached vocabulary is derived once and bound to the delegated builder. The built lexer must run
     * with {@link EnumKinds#vocabulary()} from the same mapping, which returns that identical vocabulary instance.
     *
     * @param <E> the declaration enum type
     * @param kinds the enum-to-kind mapping used by every rule
     * @return a fresh empty enum builder
     * @throws NullPointerException if {@code kinds} is {@code null}
     * @throws IllegalStateException if required vocabulary roles are missing or duplicated
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "_ -> new", pure = true)
    public static <E extends Enum<E> & KindDeclaration> EnumBuilder<E> builder(@NotNull final EnumKinds<E> kinds) {
        Objects.requireNonNull(kinds, "kinds");
        final Vocabulary vocabulary = kinds.vocabulary();
        return new EnumBuilder<>(kinds, new Builder(vocabulary));
    }

    /**
     * Collects common rules before freezing them into one immutable lexer.
     *
     * <p>Configuration methods validate local arguments immediately. Kind ownership, interactions between rules and
     * vocabulary-dependent requirements are validated by {@link #build()}. The builder is confined to one thread and
     * becomes unusable after a successful build.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     * @see RuleLexer#builder(Vocabulary)
     */
    public static final class Builder {

        /**
         * Vocabulary snapshot supplying fixed text, keywords and required roles.
         */
        @NotNull
        private final Vocabulary vocabulary;

        /**
         * Rule registrations in deterministic tie-breaking order.
         */
        @NotNull
        private final List<Registration> registrations = new ArrayList<>();

        /**
         * Whether the single punctuation category was requested.
         */
        private boolean punctuation;

        /**
         * Whether the single identifier category was requested.
         */
        private boolean identifiers;

        /**
         * Whether the single whitespace category was requested.
         */
        private boolean whitespace;

        /**
         * Whether the single newline category was requested.
         */
        private boolean newlines;

        /**
         * Whether the single number category was requested.
         */
        private boolean number;

        /**
         * Whether a lexer has already been produced.
         */
        private boolean built;

        /**
         * Creates an empty builder for one validated vocabulary.
         *
         * @param vocabulary the bound vocabulary
         */
        private Builder(@NotNull final Vocabulary vocabulary) {
            this.vocabulary = vocabulary;
        }

        /**
         * Adds maximal-munch punctuation from {@link Vocabulary#punctuation()}.
         *
         * <p>Reserved and contextual keywords are excluded by the vocabulary. A word-shaped fixed token competes with
         * identifiers like ordinary punctuation; declare it as a reserved keyword when identifier lookup should win.
         *
         * @return the current builder
         * @throws IllegalStateException if punctuation was already added or the builder was already built
         */
        @NotNull
        @Contract(value = "-> this", mutates = "this")
        public Builder punctuation() {
            this.requireMutable();
            if (this.punctuation) {
                throw new IllegalStateException("punctuation rule was already added");
            }
            this.punctuation = true;
            this.registrations.add(Registration.punctuationRegistration());
            return this;
        }

        /**
         * Adds identifier scanning followed by reserved-keyword resolution.
         *
         * <p>The first code point must belong to {@code start}; following code points are consumed from {@code part}.
         * The complete lexeme is resolved through {@link LexContext#keywordOr(SyntaxKind)}, which excludes contextual
         * keywords. A keyword whose text is not accepted by these classes cannot be produced by the rule.
         *
         * @param start the code points accepted at the beginning
         * @param part the code points accepted after the beginning
         * @param kind the fallback identifier token kind
         * @return the current builder
         * @throws NullPointerException if an argument is {@code null}
         * @throws IllegalArgumentException if {@code start} or {@code part} is provably empty
         * @throws IllegalStateException if identifiers were already added or the builder was already built
         */
        @NotNull
        @Contract(value = "_, _, _ -> this", mutates = "this")
        public Builder identifiers(@NotNull final CharClass start, @NotNull final CharClass part,
                                   @NotNull final SyntaxKind kind) {
            this.requireMutable();
            Objects.requireNonNull(start, "start");
            Objects.requireNonNull(part, "part");
            Objects.requireNonNull(kind, "kind");
            requirePossiblyNonEmpty(start, "identifier start");
            requirePossiblyNonEmpty(part, "identifier part");
            if (this.identifiers) {
                throw new IllegalStateException("identifiers rule was already added");
            }
            this.identifiers = true;
            this.registrations.add(Registration.of("identifiers", kind, start,
                    new IdentifierRule(start, part, kind)));
            return this;
        }

        /**
         * Adds a maximal run of one whitespace class.
         *
         * <p>When a separate newline rule is also present, {@code chars} must exclude LF and CR. The conflict is
         * checked by {@link #build()} because it depends on both rules.
         *
         * @param chars the whitespace code points
         * @param kind the whitespace token kind
         * @return the current builder
         * @throws NullPointerException if an argument is {@code null}
         * @throws IllegalArgumentException if {@code chars} is provably empty
         * @throws IllegalStateException if whitespace was already added or the builder was already built
         */
        @NotNull
        @Contract(value = "_, _ -> this", mutates = "this")
        public Builder whitespace(@NotNull final CharClass chars, @NotNull final SyntaxKind kind) {
            this.requireMutable();
            Objects.requireNonNull(chars, "chars");
            Objects.requireNonNull(kind, "kind");
            requirePossiblyNonEmpty(chars, "whitespace");
            if (this.whitespace) {
                throw new IllegalStateException("whitespace rule was already added");
            }
            this.whitespace = true;
            this.registrations.add(Registration.of("whitespace", kind, chars, new WhitespaceRule(chars, kind)));
            return this;
        }

        /**
         * Adds one-token line terminators for LF, CR and CRLF.
         *
         * <p>CRLF is one two-unit token. A whitespace rule in the same builder must exclude LF and CR.
         *
         * @param kind the newline token kind
         * @return the current builder
         * @throws NullPointerException if {@code kind} is {@code null}
         * @throws IllegalStateException if newlines were already added or the builder was already built
         */
        @NotNull
        @Contract(value = "_ -> this", mutates = "this")
        public Builder newlines(@NotNull final SyntaxKind kind) {
            this.requireMutable();
            Objects.requireNonNull(kind, "kind");
            if (this.newlines) {
                throw new IllegalStateException("newlines rule was already added");
            }
            this.newlines = true;
            this.registrations.add(Registration.of("newlines", kind, CharClass.LINE_TERMINATOR,
                    new NewlineRule(kind)));
            return this;
        }

        /**
         * Adds a line comment ending immediately before LF, CR or the selected range end.
         *
         * <p>The non-empty prefix is consumed as part of the comment. Multiple distinct prefixes may be registered;
         * longest match wins against built-in rules and registration order breaks equal-length ties.
         *
         * @param prefix the exact non-empty comment prefix
         * @param kind the line-comment token kind
         * @return the current builder
         * @throws NullPointerException if an argument is {@code null}
         * @throws IllegalArgumentException if {@code prefix} is empty or contains LF or CR
         * @throws IllegalStateException if the builder was already built
         */
        @NotNull
        @Contract(value = "_, _ -> this", mutates = "this")
        public Builder lineComment(@NotNull final String prefix, @NotNull final SyntaxKind kind) {
            this.requireMutable();
            Objects.requireNonNull(prefix, "prefix");
            Objects.requireNonNull(kind, "kind");
            requireDelimiter(prefix, "prefix");
            this.registrations.add(Registration.of("lineComment", kind, firstCodePoint(prefix),
                    new LineCommentRule(prefix, kind)));
            return this;
        }

        /**
         * Adds a delimited block comment with optional iterative nesting.
         *
         * <p>The closing delimiter is tested before a nested opening delimiter. Missing closure retains the comment
         * through the selected range end, sets {@link TokenFlags#UNTERMINATED} and reports {@code AN0101}.
         *
         * <!-- @formatter:off -->
         * {@snippet lang=java id=ruleLexerComments :
         * final Lexer lexer = RuleLexer.builder(KINDS.vocabulary())
         *         .whitespace(CharClass.HORIZONTAL_SPACE, KINDS.kind(TinyKind.WHITESPACE))
         *         .lineComment("//", KINDS.kind(TinyKind.COMMENT))
         *         .blockComment("(*", "*)", true, KINDS.kind(TinyKind.COMMENT))
         *         .quoted('"', '\\', false, KINDS.kind(TinyKind.STRING))
         *         .build();
         * return Tokenizer.tokenize(unit, KINDS.vocabulary(), lexer).dump();
         * }
         * <!-- @formatter:on -->
         *
         * @param open the exact non-empty opening delimiter
         * @param close the exact non-empty closing delimiter
         * @param nests whether another opening delimiter increases nesting depth
         * @param kind the block-comment token kind
         * @return the current builder
         * @throws NullPointerException if a reference argument is {@code null}
         * @throws IllegalArgumentException if a delimiter is empty or contains LF or CR, or nesting is requested with
         *         equal opening and closing delimiters
         * @throws IllegalStateException if the builder was already built
         */
        @NotNull
        @Contract(value = "_, _, _, _ -> this", mutates = "this")
        public Builder blockComment(@NotNull final String open, @NotNull final String close, final boolean nests,
                                    @NotNull final SyntaxKind kind) {
            this.requireMutable();
            Objects.requireNonNull(open, "open");
            Objects.requireNonNull(close, "close");
            Objects.requireNonNull(kind, "kind");
            requireDelimiter(open, "open");
            requireDelimiter(close, "close");
            if (nests && open.equals(close)) {
                throw new IllegalArgumentException("nested block-comment delimiters must differ: " + open);
            }
            this.registrations.add(Registration.of("blockComment", kind, firstCodePoint(open),
                    new BlockCommentRule(open, close, nests, kind)));
            return this;
        }

        /**
         * Adds a quoted literal whose escapes affect extent finding but are not decoded.
         *
         * <p>An {@code escape} of {@code -1} disables escape handling. Otherwise an escape consumes itself and the next
         * UTF-16 unit, including LF or CR. A missing closing quote sets {@link TokenFlags#UNTERMINATED} and reports
         * {@code AN0101}. When {@code multiline} is false, an unescaped LF or CR ends the token before the terminator
         * so a newline rule can consume it.
         *
         * @param quote the non-line, non-surrogate delimiter
         * @param escape {@code -1} for no escape or one non-line, non-surrogate UTF-16 unit distinct from {@code quote}
         * @param multiline whether LF and CR may occur before the closing quote
         * @param kind the quoted-literal token kind
         * @return the current builder
         * @throws NullPointerException if {@code kind} is {@code null}
         * @throws IllegalArgumentException if {@code quote} is LF, CR or a surrogate, or {@code escape} is outside
         *         {@code -1..65535}, is LF, CR or a surrogate, or equals {@code quote}
         * @throws IllegalStateException if the builder was already built
         */
        @NotNull
        @Contract(value = "_, _, _, _ -> this", mutates = "this")
        public Builder quoted(final char quote, final int escape, final boolean multiline,
                              @NotNull final SyntaxKind kind) {
            this.requireMutable();
            Objects.requireNonNull(kind, "kind");
            if (quote == '\n' || quote == '\r' || Character.isSurrogate(quote)) {
                throw new IllegalArgumentException("invalid quote U+" + hex(quote));
            }
            if (escape < -1 || escape > Character.MAX_VALUE
                    || escape == '\n' || escape == '\r'
                    || (escape >= 0 && Character.isSurrogate((char) escape))
                    || escape == quote) {
                throw new IllegalArgumentException("invalid quoted-literal escape: " + escape);
            }
            this.registrations.add(Registration.of("quoted", kind, CharClass.of(Character.toString(quote)),
                    new QuotedRule(quote, escape, multiline, kind)));
            return this;
        }

        /**
         * Adds one shaped number rule beginning at an ASCII digit.
         *
         * <p>A sign and a leading decimal point are never part of the token. Invalid prefix digits, separator
         * placement, missing exponent digits and adjacent ASCII letter/digit tails remain in one token, set
         * {@link TokenFlags#MALFORMED} and report {@code AN0104}. In particular, {@code 0b12}, {@code 0xFFg} and
         * {@code 1else} are each one malformed number. A language that permits number-word concatenation can use
         * {@link #custom(CharClass, Lexer)} instead.
         *
         * @param shape the immutable lexical number shape
         * @param kind the number token kind
         * @return the current builder
         * @throws NullPointerException if an argument is {@code null}
         * @throws IllegalStateException if a number rule was already added or the builder was already built
         */
        @NotNull
        @Contract(value = "_, _ -> this", mutates = "this")
        public Builder number(@NotNull final NumberShape shape, @NotNull final SyntaxKind kind) {
            this.requireMutable();
            Objects.requireNonNull(shape, "shape");
            Objects.requireNonNull(kind, "kind");
            if (this.number) {
                throw new IllegalStateException("number rule was already added");
            }
            this.number = true;
            this.registrations.add(Registration.of("number", kind, CharClass.ASCII_DIGIT,
                    new NumberRule(shape, kind)));
            return this;
        }

        /**
         * Adds a hand-written scanner for selected first code points.
         *
         * <p>A matching custom rule takes precedence over every built-in rule, regardless of consumed length. Custom
         * rules are tried in registration order and the first matching first-character class wins. The callback runs
         * once for the selected token and may report diagnostics, set flags or update modes. The driver enforces its
         * progress and returned-kind contract and determines restartability from any mode changes.
         *
         * @param firstChars the code points on which the scanner takes control
         * @param scanner the hand-written callback invoked for a matching first code point
         * @return the current builder
         * @throws NullPointerException if an argument is {@code null}
         * @throws IllegalArgumentException if {@code firstChars} is provably empty
         * @throws IllegalStateException if the builder was already built
         */
        @NotNull
        @Contract(value = "_, _ -> this", mutates = "this")
        public Builder custom(@NotNull final CharClass firstChars, @NotNull final Lexer scanner) {
            this.requireMutable();
            Objects.requireNonNull(firstChars, "firstChars");
            Objects.requireNonNull(scanner, "scanner");
            requirePossiblyNonEmpty(firstChars, "custom firstChars");
            this.registrations.add(Registration.of("custom", null, firstChars,
                    new CustomRule(firstChars, scanner)));
            return this;
        }

        /**
         * Validates and freezes all registrations into an immutable lexer.
         *
         * <p>Every supplied kind must be a non-virtual, non-EOF token in the bound vocabulary registry. Punctuation
         * requires at least one fixed non-keyword kind. Quote characters, line-comment prefixes and block-comment
         * opening delimiters must be unique within their categories. An identifier start class containing an ASCII
         * digit conflicts with a number rule, and newline scanning conflicts with whitespace that contains LF or CR.
         * No lexer callback is invoked while building.
         *
         * @return a new immutable thread-safe lexer
         * @throws IllegalStateException if the builder was already built, has no rules, contains an invalid kind or
         *         duplicate delimiter, requests empty punctuation, or contains one of the described rule conflicts
         */
        @NotNull
        @CheckReturnValue
        @Contract(value = "-> new", mutates = "this")
        public Lexer build() {
            this.requireMutable();
            if (this.registrations.isEmpty()) {
                throw new IllegalStateException("no lexer rule was added");
            }
            for (final Registration registration : this.registrations) {
                final SyntaxKind kind = registration.kind();
                if (kind != null) {
                    this.validateKind(registration.name(), kind);
                }
            }
            if (this.punctuation && this.vocabulary.punctuation().isEmpty()) {
                throw new IllegalStateException("punctuation rule requires a vocabulary with a fixed non-keyword "
                        + "token kind; use KindSpec.fixed(text)");
            }
            this.validateDuplicateDelimiters();
            this.validateIdentifierNumberConflict();
            this.validateWhitespaceNewlineConflict();

            final Rule[] rules = new Rule[this.registrations.size()];
            final CharClass[] firstChars = new CharClass[this.registrations.size()];
            final String[] names = new String[this.registrations.size()];
            for (int index = 0; index < this.registrations.size(); index++) {
                final Registration registration = this.registrations.get(index);
                names[index] = registration.name();
                if (registration.punctuation()) {
                    final PunctuationRule rule = new PunctuationRule(this.vocabulary.punctuation());
                    rules[index] = rule;
                    firstChars[index] = rule.firstChars();
                } else {
                    rules[index] = Objects.requireNonNull(registration.rule(), "registration.rule");
                    firstChars[index] = Objects.requireNonNull(registration.firstChars(), "registration.firstChars");
                }
            }
            this.built = true;
            return new BuiltLexer(this.vocabulary, rules, firstChars, names);
        }

        /**
         * Returns a bounded lifecycle and rule-order summary.
         *
         * @return the registered rule names in order and whether build succeeded
         */
        @NotNull
        @Override
        public String toString() {
            return describe("RuleLexer.Builder", this.names(), this.built);
        }

        /**
         * Ensures configuration has not passed its successful build.
         *
         * @throws IllegalStateException if this builder was already built successfully
         */
        private void requireMutable() {
            if (this.built) {
                throw new IllegalStateException("rule lexer builder was already built");
            }
        }

        /**
         * Validates one rule kind against the vocabulary and real-token requirements.
         *
         * @param ruleName the owning rule name
         * @param kind the supplied kind
         * @throws IllegalStateException if the kind is not a real token from this builder's vocabulary
         */
        private void validateKind(@NotNull final String ruleName, @NotNull final SyntaxKind kind) {
            final String prefix = ruleName + " kind " + kind.qualifiedName();
            if (!kind.isToken()) {
                throw new IllegalStateException(prefix + " is not a token");
            }
            if (kind.registry() != this.vocabulary.registry()) {
                throw new IllegalStateException(prefix + " belongs to another registry");
            }
            if (kind.isEof()) {
                throw new IllegalStateException(prefix + " is EOF");
            }
            if (kind.isVirtual()) {
                throw new IllegalStateException(prefix + " is virtual");
            }
        }

        /**
         * Validates category-specific delimiter uniqueness in registration order.
         *
         * @throws IllegalStateException if a quote, line prefix or block opener is registered more than once
         */
        private void validateDuplicateDelimiters() {
            final Set<Character> quotes = new HashSet<>();
            final Set<String> linePrefixes = new HashSet<>();
            final Set<String> blockOpeners = new HashSet<>();
            for (final Registration registration : this.registrations) {
                final Rule rule = registration.rule();
                if (rule instanceof final QuotedRule quoted && !quotes.add(quoted.quote())) {
                    throw new IllegalStateException("duplicate quoted rule for U+" + hex(quoted.quote()));
                }
                if (rule instanceof final LineCommentRule line && !linePrefixes.add(line.prefix())) {
                    throw new IllegalStateException("duplicate line-comment prefix: " + line.prefix());
                }
                if (rule instanceof final BlockCommentRule block && !blockOpeners.add(block.open())) {
                    throw new IllegalStateException("duplicate block-comment opener: " + block.open());
                }
            }
        }

        /**
         * Rejects number dispatch that overlaps an identifier's starting ASCII digits.
         *
         * @throws IllegalStateException if the identifier start class overlaps number dispatch
         */
        private void validateIdentifierNumberConflict() {
            if (!this.number) {
                return;
            }
            for (final Registration registration : this.registrations) {
                if (registration.rule() instanceof final IdentifierRule identifiersRule) {
                    for (int digit = '0'; digit <= '9'; digit++) {
                        if (identifiersRule.start().contains(digit)) {
                            throw new IllegalStateException("identifiers start class contains ASCII digit "
                                    + (char) digit + " while a number rule exists");
                        }
                    }
                }
            }
        }

        /**
         * Rejects a separate newline rule shadowed by a whitespace class.
         *
         * @throws IllegalStateException if a whitespace rule contains LF or CR beside a newline rule
         */
        private void validateWhitespaceNewlineConflict() {
            if (!this.newlines) {
                return;
            }
            for (final Registration registration : this.registrations) {
                if (registration.rule() instanceof final WhitespaceRule whitespaceRule
                        && (whitespaceRule.chars().contains('\n') || whitespaceRule.chars().contains('\r'))) {
                    throw new IllegalStateException("newlines conflict with whitespace containing LF or CR; use "
                            + "CharClass.HORIZONTAL_SPACE or "
                            + "CharClass.PATTERN_WHITE_SPACE.minus(CharClass.LINE_TERMINATOR)");
                }
            }
        }

        /**
         * Copies registered rule names for a bounded description.
         *
         * @return the names in registration order
         */
        @NotNull
        private String[] names() {
            final String[] names = new String[this.registrations.size()];
            for (int index = 0; index < this.registrations.size(); index++) {
                names[index] = this.registrations.get(index).name();
            }
            return names;
        }
    }

    /**
     * Maps declaration constants into the syntax-kind {@link Builder} API.
     *
     * <p>Each method maps its declaration constants once and otherwise has the exact validation, conflict and matching
     * contract of its delegate. On a closed builder, lifecycle failure precedes argument validation. Instances are
     * mutable, single-use and confined to one thread.
     *
     * @param <E> the declaration enum type
     * @author Erik Pförtner
     * @since 0.1.0
     * @see RuleLexer#builder(EnumKinds)
     */
    public static final class EnumBuilder<E extends Enum<E> & KindDeclaration> {

        /**
         * Enum-to-kind mapping retained for every rule registration.
         */
        @NotNull
        private final EnumKinds<E> kinds;

        /**
         * Vocabulary-bound syntax-kind builder implementing validation and assembly.
         */
        @NotNull
        private final Builder delegate;

        /**
         * Creates one enum builder around an already vocabulary-bound delegate.
         *
         * @param kinds the non-null declaration mapping
         * @param delegate the non-null syntax-kind builder
         */
        private EnumBuilder(@NotNull final EnumKinds<E> kinds, @NotNull final Builder delegate) {
            this.kinds = kinds;
            this.delegate = delegate;
        }

        /**
         * Adds maximal-munch punctuation from the mapped vocabulary.
         *
         * @return this builder
         * @throws IllegalStateException if punctuation was already added or the builder was already built
         */
        @NotNull
        @Contract(value = "-> this", mutates = "this")
        public EnumBuilder<E> punctuation() {
            this.delegate.requireMutable();
            this.delegate.punctuation();
            return this;
        }

        /**
         * Adds identifier scanning followed by reserved-keyword resolution.
         *
         * @param start the code points accepted at the beginning
         * @param part the code points accepted after the beginning
         * @param kind the fallback identifier declaration
         * @return this builder
         * @throws NullPointerException if an argument is {@code null}
         * @throws IllegalArgumentException if {@code start} or {@code part} is provably empty
         * @throws IllegalStateException if identifiers were already added or the builder was already built
         */
        @NotNull
        @Contract(value = "_, _, _ -> this", mutates = "this")
        public EnumBuilder<E> identifiers(@NotNull final CharClass start, @NotNull final CharClass part,
                                          @NotNull final E kind) {
            this.delegate.requireMutable();
            Objects.requireNonNull(start, "start");
            Objects.requireNonNull(part, "part");
            Objects.requireNonNull(kind, "kind");
            this.delegate.identifiers(start, part, this.kinds.kind(kind));
            return this;
        }

        /**
         * Adds a maximal run of one whitespace class.
         *
         * @param chars the whitespace code points
         * @param kind the whitespace declaration
         * @return this builder
         * @throws NullPointerException if an argument is {@code null}
         * @throws IllegalArgumentException if {@code chars} is provably empty
         * @throws IllegalStateException if whitespace was already added or the builder was already built
         */
        @NotNull
        @Contract(value = "_, _ -> this", mutates = "this")
        public EnumBuilder<E> whitespace(@NotNull final CharClass chars, @NotNull final E kind) {
            this.delegate.requireMutable();
            Objects.requireNonNull(chars, "chars");
            Objects.requireNonNull(kind, "kind");
            this.delegate.whitespace(chars, this.kinds.kind(kind));
            return this;
        }

        /**
         * Adds one-token line terminators for LF, CR and CRLF.
         *
         * @param kind the newline declaration
         * @return this builder
         * @throws NullPointerException if {@code kind} is {@code null}
         * @throws IllegalStateException if newlines were already added or the builder was already built
         */
        @NotNull
        @Contract(value = "_ -> this", mutates = "this")
        public EnumBuilder<E> newlines(@NotNull final E kind) {
            this.delegate.requireMutable();
            Objects.requireNonNull(kind, "kind");
            this.delegate.newlines(this.kinds.kind(kind));
            return this;
        }

        /**
         * Adds a line comment ending immediately before LF, CR or the selected range end.
         *
         * @param prefix the exact non-empty comment prefix
         * @param kind the line-comment declaration
         * @return this builder
         * @throws NullPointerException if an argument is {@code null}
         * @throws IllegalArgumentException if {@code prefix} is empty or contains LF or CR
         * @throws IllegalStateException if the builder was already built
         */
        @NotNull
        @Contract(value = "_, _ -> this", mutates = "this")
        public EnumBuilder<E> lineComment(@NotNull final String prefix, @NotNull final E kind) {
            this.delegate.requireMutable();
            Objects.requireNonNull(prefix, "prefix");
            Objects.requireNonNull(kind, "kind");
            this.delegate.lineComment(prefix, this.kinds.kind(kind));
            return this;
        }

        /**
         * Adds a delimited block comment with optional iterative nesting.
         *
         * @param open the exact non-empty opening delimiter
         * @param close the exact non-empty closing delimiter
         * @param nests whether another opening delimiter increases nesting depth
         * @param kind the block-comment declaration
         * @return this builder
         * @throws NullPointerException if a reference argument is {@code null}
         * @throws IllegalArgumentException if a delimiter is empty or contains LF or CR, or nesting is requested with
         *         equal opening and closing delimiters
         * @throws IllegalStateException if the builder was already built
         */
        @NotNull
        @Contract(value = "_, _, _, _ -> this", mutates = "this")
        public EnumBuilder<E> blockComment(@NotNull final String open, @NotNull final String close,
                                          final boolean nests, @NotNull final E kind) {
            this.delegate.requireMutable();
            Objects.requireNonNull(open, "open");
            Objects.requireNonNull(close, "close");
            Objects.requireNonNull(kind, "kind");
            this.delegate.blockComment(open, close, nests, this.kinds.kind(kind));
            return this;
        }

        /**
         * Adds a quoted literal whose escapes affect extent finding but are not decoded.
         *
         * @param quote the non-line, non-surrogate delimiter
         * @param escape {@code -1} for no escape or one non-line, non-surrogate UTF-16 unit distinct from {@code quote}
         * @param multiline whether LF and CR may occur before the closing quote
         * @param kind the quoted-literal declaration
         * @return this builder
         * @throws NullPointerException if {@code kind} is {@code null}
         * @throws IllegalArgumentException if {@code quote} or {@code escape} violates the quoted-literal contract
         * @throws IllegalStateException if the builder was already built
         */
        @NotNull
        @Contract(value = "_, _, _, _ -> this", mutates = "this")
        public EnumBuilder<E> quoted(final char quote, final int escape, final boolean multiline,
                                     @NotNull final E kind) {
            this.delegate.requireMutable();
            Objects.requireNonNull(kind, "kind");
            this.delegate.quoted(quote, escape, multiline, this.kinds.kind(kind));
            return this;
        }

        /**
         * Adds one shaped number rule beginning at an ASCII digit.
         *
         * @param shape the immutable lexical number shape
         * @param kind the number declaration
         * @return this builder
         * @throws NullPointerException if an argument is {@code null}
         * @throws IllegalStateException if a number rule was already added or the builder was already built
         */
        @NotNull
        @Contract(value = "_, _ -> this", mutates = "this")
        public EnumBuilder<E> number(@NotNull final NumberShape shape, @NotNull final E kind) {
            this.delegate.requireMutable();
            Objects.requireNonNull(shape, "shape");
            Objects.requireNonNull(kind, "kind");
            this.delegate.number(shape, this.kinds.kind(kind));
            return this;
        }

        /**
         * Adds a hand-written scanner for selected first code points.
         *
         * @param firstChars the code points on which the scanner takes control
         * @param scanner the hand-written callback invoked for a matching first code point
         * @return this builder
         * @throws NullPointerException if an argument is {@code null}
         * @throws IllegalArgumentException if {@code firstChars} is provably empty
         * @throws IllegalStateException if the builder was already built
         */
        @NotNull
        @Contract(value = "_, _ -> this", mutates = "this")
        public EnumBuilder<E> custom(@NotNull final CharClass firstChars, @NotNull final Lexer scanner) {
            this.delegate.requireMutable();
            Objects.requireNonNull(firstChars, "firstChars");
            Objects.requireNonNull(scanner, "scanner");
            this.delegate.custom(firstChars, scanner);
            return this;
        }

        /**
         * Validates and freezes all delegated registrations into an immutable lexer.
         *
         * @return a new immutable thread-safe lexer
         * @throws IllegalStateException if the builder was already built, has no rules, contains an invalid kind or
         *         duplicate delimiter, requests empty punctuation, or contains a rule conflict
         */
        @NotNull
        @CheckReturnValue
        @Contract(value = "-> new", mutates = "this")
        public Lexer build() {
            return this.delegate.build();
        }

        /**
         * Returns a bounded lifecycle and rule-order summary.
         *
         * @return the registered rule names in order and whether build succeeded
         */
        @NotNull
        @Override
        public String toString() {
            return describe("RuleLexer.EnumBuilder", this.delegate.names(), this.delegate.built);
        }
    }

    /**
     * Scans one built-in candidate and applies the winning result without allocation.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private interface Rule {

        /**
         * Scans from the current cursor and returns a packed status, payload and exclusive end.
         *
         * @param cx the active context
         * @return a packed result or {@link RuleLexer#NO_MATCH}
         */
        long scan(@NotNull final LexContext cx);

        /**
         * Applies flags or diagnostics and returns the winning token kind.
         *
         * @param cx the context positioned at the packed extent end
         * @param packed the packed winning result
         * @return the real token kind
         */
        @NotNull
        SyntaxKind apply(@NotNull final LexContext cx, final long packed);

        /**
         * Reports whether dispatch must run this rule directly instead of speculatively.
         *
         * @return {@code true} only for a custom rule
         */
        default boolean isCustom() {
            return false;
        }
    }

    /**
     * Retains one builder registration without exposing rule implementation types.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Registration {

        /**
         * Rule name used in diagnostics and summaries.
         */
        @NotNull
        private final String name;

        /**
         * User-supplied kind, or {@code null} for punctuation and custom rules.
         */
        @Nullable
        private final SyntaxKind kind;

        /**
         * First-code-point class, or {@code null} until punctuation is materialized.
         */
        @Nullable
        private final CharClass firstChars;

        /**
         * Rule instance, or {@code null} for deferred punctuation.
         */
        @Nullable
        private final Rule rule;

        /**
         * Whether the registration is the deferred punctuation category.
         */
        private final boolean punctuation;

        /**
         * Creates one immutable registration.
         *
         * @param name the rule name
         * @param kind the optional supplied kind
         * @param firstChars the optional dispatch class
         * @param rule the optional rule instance
         * @param punctuation whether punctuation is deferred
         */
        private Registration(@NotNull final String name, @Nullable final SyntaxKind kind,
                             @Nullable final CharClass firstChars, @Nullable final Rule rule,
                             final boolean punctuation) {
            this.name = name;
            this.kind = kind;
            this.firstChars = firstChars;
            this.rule = rule;
            this.punctuation = punctuation;
        }

        /**
         * Creates a normal registration.
         *
         * @param name the rule name
         * @param kind the optional supplied kind
         * @param firstChars the dispatch class
         * @param rule the immutable rule
         * @return the registration
         */
        @NotNull
        private static Registration of(@NotNull final String name, @Nullable final SyntaxKind kind,
                                       @NotNull final CharClass firstChars, @NotNull final Rule rule) {
            return new Registration(name, kind, firstChars, rule, false);
        }

        /**
         * Creates the deferred punctuation registration.
         *
         * @return the punctuation marker
         */
        @NotNull
        private static Registration punctuationRegistration() {
            return new Registration("punctuation", null, null, null, true);
        }

        /**
         * Returns the stable rule name.
         *
         * @return the stable rule name
         */
        @NotNull
        private String name() {
            return this.name;
        }

        /**
         * Returns the optional supplied kind.
         *
         * @return the optional supplied kind
         */
        @Nullable
        private SyntaxKind kind() {
            return this.kind;
        }

        /**
         * Returns the optional dispatch class.
         *
         * @return the optional dispatch class
         */
        @Nullable
        private CharClass firstChars() {
            return this.firstChars;
        }

        /**
         * Returns the optional materialized rule.
         *
         * @return the optional materialized rule
         */
        @Nullable
        private Rule rule() {
            return this.rule;
        }

        /**
         * Reports whether punctuation must be materialized.
         *
         * @return whether punctuation must be materialized
         */
        private boolean punctuation() {
            return this.punctuation;
        }
    }

    /**
     * Matches vocabulary punctuation through a frozen UTF-16 trie.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class PunctuationRule implements Rule {

        /**
         * Frozen trie containing every punctuation spelling.
         */
        @NotNull
        private final PunctuationTrie trie;

        /**
         * Kinds addressed by packed unsigned 16-bit payloads.
         */
        @NotNull
        private final SyntaxKind[] kinds;

        /**
         * Exact class of first code points used by dispatch.
         */
        @NotNull
        private final CharClass firstChars;

        /**
         * Builds the trie from deterministic maximal-munch vocabulary order.
         *
         * @param punctuation the non-empty punctuation snapshot
         */
        private PunctuationRule(@NotNull final List<SyntaxKind> punctuation) {
            this.kinds = punctuation.toArray(SyntaxKind[]::new);
            this.trie = new PunctuationTrie(this.kinds);
            final StringBuilder starts = new StringBuilder(this.kinds.length);
            for (final SyntaxKind kind : this.kinds) {
                final String text = Objects.requireNonNull(kind.fixedText(), "punctuation fixedText");
                starts.appendCodePoint(text.codePointAt(0));
            }
            this.firstChars = CharClass.of(starts.toString());
        }

        /**
         * Returns the exact dispatch class derived from punctuation first code points.
         *
         * @return the immutable dispatch class
         */
        @NotNull
        private CharClass firstChars() {
            return this.firstChars;
        }

        /**
         * Walks the trie while retaining its last accepting node.
         *
         * @param cx the active context
         * @return the longest punctuation result or no match
         */
        @Override
        public long scan(@NotNull final LexContext cx) {
            return this.trie.match(cx);
        }

        /**
         * Resolves the packed trie payload to its syntax kind.
         *
         * @param cx the context at the punctuation end
         * @param packed the packed accepting node result
         * @return the matched punctuation kind
         */
        @NotNull
        @Override
        public SyntaxKind apply(@NotNull final LexContext cx, final long packed) {
            return this.kinds[payloadOf(packed)];
        }
    }

    /**
     * Scans identifier code points and resolves reserved keywords after maximal munch.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class IdentifierRule implements Rule {

        /**
         * Accepted first code points.
         */
        @NotNull
        private final CharClass start;

        /**
         * Accepted following code points.
         */
        @NotNull
        private final CharClass part;

        /**
         * Fallback identifier kind.
         */
        @NotNull
        private final SyntaxKind kind;

        /**
         * Creates one identifier rule.
         *
         * @param start the starting class
         * @param part the following class
         * @param kind the fallback kind
         */
        private IdentifierRule(@NotNull final CharClass start, @NotNull final CharClass part,
                               @NotNull final SyntaxKind kind) {
            this.start = start;
            this.part = part;
            this.kind = kind;
        }

        /**
         * Returns the starting class for cross-rule conflict validation.
         *
         * @return the configured first-code-point class
         */
        @NotNull
        private CharClass start() {
            return this.start;
        }

        /**
         * Consumes one start and a maximal run of following code points.
         *
         * @param cx the active context
         * @return the extent result or no match
         */
        @Override
        public long scan(@NotNull final LexContext cx) {
            if (!this.start.contains(cx.peekCodePoint())) {
                return NO_MATCH;
            }
            cx.advanceCodePoint();
            cx.eatWhile(this.part);
            return pack(cx.offset(), 0, 0);
        }

        /**
         * Resolves the completed lexeme as a reserved keyword or the fallback kind.
         *
         * @param cx the context at the identifier end
         * @param packed the unused packed extent
         * @return the reserved keyword or fallback identifier kind
         */
        @NotNull
        @Override
        public SyntaxKind apply(@NotNull final LexContext cx, final long packed) {
            return cx.keywordOr(this.kind);
        }
    }

    /**
     * Consumes maximal whitespace runs from one code-point class.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class WhitespaceRule implements Rule {

        /**
         * Accepted whitespace code points.
         */
        @NotNull
        private final CharClass chars;

        /**
         * Produced trivia kind.
         */
        @NotNull
        private final SyntaxKind kind;

        /**
         * Creates one whitespace rule.
         *
         * @param chars the whitespace class
         * @param kind the produced kind
         */
        private WhitespaceRule(@NotNull final CharClass chars, @NotNull final SyntaxKind kind) {
            this.chars = chars;
            this.kind = kind;
        }

        /**
         * Returns the class for newline-conflict validation.
         *
         * @return the configured whitespace class
         */
        @NotNull
        private CharClass chars() {
            return this.chars;
        }

        /**
         * Consumes a maximal run when the first code point belongs to the class.
         *
         * @param cx the active context
         * @return the extent result or no match
         */
        @Override
        public long scan(@NotNull final LexContext cx) {
            if (!this.chars.contains(cx.peekCodePoint())) {
                return NO_MATCH;
            }
            cx.eatWhile(this.chars);
            return pack(cx.offset(), 0, 0);
        }

        /**
         * Returns the configured whitespace kind without side effects.
         *
         * @param cx the context at the whitespace end
         * @param packed the unused packed extent
         * @return the whitespace kind
         */
        @NotNull
        @Override
        public SyntaxKind apply(@NotNull final LexContext cx, final long packed) {
            return this.kind;
        }
    }

    /**
     * Recognizes CRLF as one token and lone CR or LF as one token each.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class NewlineRule implements Rule {

        /**
         * Produced newline kind.
         */
        @NotNull
        private final SyntaxKind kind;

        /**
         * Creates one newline rule.
         *
         * @param kind the produced kind
         */
        private NewlineRule(@NotNull final SyntaxKind kind) {
            this.kind = kind;
        }

        /**
         * Consumes one bounded line terminator.
         *
         * @param cx the active context
         * @return the extent result or no match
         */
        @Override
        public long scan(@NotNull final LexContext cx) {
            final int first = cx.peek();
            if (first != '\r' && first != '\n') {
                return NO_MATCH;
            }
            cx.advance();
            if (first == '\r') {
                cx.eat('\n');
            }
            return pack(cx.offset(), 0, 0);
        }

        /**
         * Returns the configured newline kind without side effects.
         *
         * @param cx the context at the newline end
         * @param packed the unused packed extent
         * @return the newline kind
         */
        @NotNull
        @Override
        public SyntaxKind apply(@NotNull final LexContext cx, final long packed) {
            return this.kind;
        }
    }

    /**
     * Scans one exact prefix followed by all units before the next line terminator.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class LineCommentRule implements Rule {

        /**
         * Exact opening prefix.
         */
        @NotNull
        private final String prefix;

        /**
         * Produced comment kind.
         */
        @NotNull
        private final SyntaxKind kind;

        /**
         * Bulk skip class excluding LF and CR.
         */
        @NotNull
        private final CharClass skip;

        /**
         * Creates one line-comment rule and its precomputed skip class.
         *
         * @param prefix the validated prefix
         * @param kind the produced kind
         */
        private LineCommentRule(@NotNull final String prefix, @NotNull final SyntaxKind kind) {
            this.prefix = prefix;
            this.kind = kind;
            this.skip = CharClass.matching("line-comment body", codePoint -> codePoint != '\n' && codePoint != '\r');
        }

        /**
         * Returns the prefix for duplicate validation.
         *
         * @return the exact opening prefix
         */
        @NotNull
        private String prefix() {
            return this.prefix;
        }

        /**
         * Consumes the prefix and body while leaving a terminator unconsumed.
         *
         * @param cx the active context
         * @return the complete comment extent or no match
         */
        @Override
        public long scan(@NotNull final LexContext cx) {
            if (!cx.eat(this.prefix)) {
                return NO_MATCH;
            }
            cx.eatWhile(this.skip);
            return pack(cx.offset(), 0, 0);
        }

        /**
         * Returns the configured line-comment kind without side effects.
         *
         * @param cx the context at the comment end
         * @param packed the unused packed extent
         * @return the line-comment kind
         */
        @NotNull
        @Override
        public SyntaxKind apply(@NotNull final LexContext cx, final long packed) {
            return this.kind;
        }
    }

    /**
     * Scans block comments with a depth counter so nesting never consumes Java stack.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class BlockCommentRule implements Rule {

        /**
         * Exact opening delimiter.
         */
        @NotNull
        private final String open;

        /**
         * Exact closing delimiter.
         */
        @NotNull
        private final String close;

        /**
         * Whether nested opening delimiters increase depth.
         */
        private final boolean nests;

        /**
         * Produced comment kind.
         */
        @NotNull
        private final SyntaxKind kind;

        /**
         * Bulk body class excluding delimiter-leading code points.
         */
        @NotNull
        private final CharClass skip;

        /**
         * Creates one block-comment scanner.
         *
         * @param open the validated opening delimiter
         * @param close the validated closing delimiter
         * @param nests whether nesting is enabled
         * @param kind the produced kind
         */
        private BlockCommentRule(@NotNull final String open, @NotNull final String close, final boolean nests,
                                 @NotNull final SyntaxKind kind) {
            this.open = open;
            this.close = close;
            this.nests = nests;
            this.kind = kind;
            final int openFirst = open.codePointAt(0);
            final int closeFirst = close.codePointAt(0);
            this.skip = CharClass.matching("block-comment body",
                    codePoint -> codePoint != openFirst && codePoint != closeFirst);
        }

        /**
         * Returns the opening delimiter for duplicate validation.
         *
         * @return the exact opening delimiter
         */
        @NotNull
        private String open() {
            return this.open;
        }

        /**
         * Scans delimiters iteratively and marks range-end termination in the packed status.
         *
         * @param cx the active context
         * @return the comment extent or no match
         */
        @Override
        public long scan(@NotNull final LexContext cx) {
            if (!cx.eat(this.open)) {
                return NO_MATCH;
            }
            int depth = 1;
            int sinceCheck = this.open.length();
            while (true) {
                sinceCheck += cx.eatWhile(this.skip);
                sinceCheck = poll(cx, sinceCheck);
                if (cx.atEnd()) {
                    return pack(cx.offset(), 0, UNTERMINATED);
                }
                if (cx.eat(this.close)) {
                    sinceCheck += this.close.length();
                    depth--;
                    if (depth == 0) {
                        return pack(cx.offset(), 0, 0);
                    }
                } else if (this.nests && cx.eat(this.open)) {
                    sinceCheck += this.open.length();
                    depth++;
                } else {
                    cx.advance();
                    sinceCheck++;
                }
                sinceCheck = poll(cx, sinceCheck);
            }
        }

        /**
         * Flags and diagnoses an unterminated extent before returning the comment kind.
         *
         * @param cx the context at the comment end
         * @param packed the packed status and end
         * @return the block-comment kind
         */
        @NotNull
        @Override
        public SyntaxKind apply(@NotNull final LexContext cx, final long packed) {
            if ((statusOf(packed) & UNTERMINATED) != 0) {
                reportUnterminated(cx, "block comment", this.open.length());
            }
            return this.kind;
        }
    }

    /**
     * Finds a quoted extent while treating escapes only as paired UTF-16 units.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class QuotedRule implements Rule {

        /**
         * Opening and closing quote.
         */
        private final char quote;

        /**
         * Escape unit, or {@code -1} when disabled.
         */
        private final int escape;

        /**
         * Whether line terminators are ordinary body units.
         */
        private final boolean multiline;

        /**
         * Produced quoted-literal kind.
         */
        @NotNull
        private final SyntaxKind kind;

        /**
         * Bulk body class excluding every control point for the loop.
         */
        @NotNull
        private final CharClass skip;

        /**
         * Creates one quoted-literal scanner and precomputes its skip class.
         *
         * @param quote the validated delimiter
         * @param escape the validated escape or {@code -1}
         * @param multiline whether lines may be crossed
         * @param kind the produced kind
         */
        private QuotedRule(final char quote, final int escape, final boolean multiline,
                           @NotNull final SyntaxKind kind) {
            this.quote = quote;
            this.escape = escape;
            this.multiline = multiline;
            this.kind = kind;
            this.skip = CharClass.matching("quoted-literal body", codePoint -> codePoint != quote
                    && codePoint != escape && (multiline || (codePoint != '\n' && codePoint != '\r')));
        }

        /**
         * Returns the delimiter for duplicate validation.
         *
         * @return the configured quote
         */
        private char quote() {
            return this.quote;
        }

        /**
         * Scans until the closing quote, a forbidden line terminator or range end.
         *
         * @param cx the active context
         * @return the quoted extent or no match
         */
        @Override
        public long scan(@NotNull final LexContext cx) {
            if (!cx.eat(this.quote)) {
                return NO_MATCH;
            }
            int sinceCheck = 1;
            while (true) {
                sinceCheck += cx.eatWhile(this.skip);
                sinceCheck = poll(cx, sinceCheck);
                if (cx.atEnd()) {
                    return pack(cx.offset(), 0, UNTERMINATED);
                }
                final int current = cx.peek();
                if (current == this.escape) {
                    cx.advance();
                    sinceCheck++;
                    if (cx.atEnd()) {
                        return pack(cx.offset(), 0, UNTERMINATED);
                    }
                    cx.advance();
                    sinceCheck++;
                } else if (current == this.quote) {
                    cx.advance();
                    return pack(cx.offset(), 0, 0);
                } else if (!this.multiline && (current == '\n' || current == '\r')) {
                    return pack(cx.offset(), 0, UNTERMINATED);
                } else {
                    cx.advance();
                    sinceCheck++;
                }
                sinceCheck = poll(cx, sinceCheck);
            }
        }

        /**
         * Flags and diagnoses an unterminated extent before returning the quoted kind.
         *
         * @param cx the context at the quoted extent end
         * @param packed the packed status and end
         * @return the quoted-literal kind
         */
        @NotNull
        @Override
        public SyntaxKind apply(@NotNull final LexContext cx, final long packed) {
            if ((statusOf(packed) & UNTERMINATED) != 0) {
                reportUnterminated(cx, "string literal", 1);
            }
            return this.kind;
        }
    }

    /**
     * Finds shaped numeric extents without decoding their values.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class NumberRule implements Rule {

        /**
         * Bit in a digit-run result indicating invalid separator placement.
         */
        private static final long DIGIT_RUN_MALFORMED = 1L << 32;

        /**
         * Mask selecting a digit count from a digit-run result.
         */
        private static final long DIGIT_COUNT_MASK = 0xFFFF_FFFFL;

        /**
         * Immutable extent configuration.
         */
        @NotNull
        private final NumberShape shape;

        /**
         * Produced number kind.
         */
        @NotNull
        private final SyntaxKind kind;

        /**
         * Creates one number scanner.
         *
         * @param shape the immutable shape
         * @param kind the produced kind
         */
        private NumberRule(@NotNull final NumberShape shape, @NotNull final SyntaxKind kind) {
            this.shape = shape;
            this.kind = kind;
        }

        /**
         * Scans prefixes, digit runs, decimal additions, suffixes and a malformed adjacent tail.
         *
         * @param cx the active context
         * @return the number extent or no match
         */
        @Override
        public long scan(@NotNull final LexContext cx) {
            if (!CharClass.ASCII_DIGIT.contains(cx.peek())) {
                return NO_MATCH;
            }
            int radix = 10;
            boolean prefixed = false;
            if (this.shape.radixPrefixes() && cx.peek() == '0') {
                final int marker = cx.peek(1);
                if (marker == 'x' || marker == 'X') {
                    radix = 16;
                } else if (marker == 'o' || marker == 'O') {
                    radix = 8;
                } else if (marker == 'b' || marker == 'B') {
                    radix = 2;
                }
                if (radix != 10) {
                    prefixed = true;
                    cx.advance(2);
                }
            }

            int status = 0;
            final long integerRun = scanDigits(cx, digitClass(radix), this.shape.separator());
            if (digitRunMalformed(integerRun) || (prefixed && digitCount(integerRun) == 0)) {
                status |= MALFORMED;
            }

            if (radix == 10 && this.shape.fraction() && cx.peek() == '.'
                    && CharClass.ASCII_DIGIT.contains(cx.peek(1))) {
                cx.advance();
                final long fractionRun = scanDigits(cx, CharClass.ASCII_DIGIT, this.shape.separator());
                if (digitRunMalformed(fractionRun)) {
                    status |= MALFORMED;
                }
            }

            if (radix == 10 && this.shape.exponent() && (cx.peek() == 'e' || cx.peek() == 'E')) {
                cx.advance();
                if (cx.peek() == '+' || cx.peek() == '-') {
                    cx.advance();
                }
                final long exponentRun = scanDigits(cx, CharClass.ASCII_DIGIT, this.shape.separator());
                if (digitRunMalformed(exponentRun) || digitCount(exponentRun) == 0) {
                    status |= MALFORMED;
                }
            }

            final List<String> suffixes = this.shape.suffixes();
            for (int suffixIndex = 0; suffixIndex < suffixes.size(); suffixIndex++) {
                if (cx.eat(suffixes.get(suffixIndex))) {
                    break;
                }
            }

            int sinceCheck = 0;
            boolean tail = false;
            while (isMalformedTail(cx.peek(), this.shape.separator())) {
                tail = true;
                cx.advance();
                sinceCheck++;
                sinceCheck = poll(cx, sinceCheck);
            }
            if (tail) {
                status |= MALFORMED;
            }
            return pack(cx.offset(), 0, status);
        }

        /**
         * Flags and diagnoses a malformed extent before returning the number kind.
         *
         * @param cx the context at the number end
         * @param packed the packed status and end
         * @return the number kind
         */
        @NotNull
        @Override
        public SyntaxKind apply(@NotNull final LexContext cx, final long packed) {
            if ((statusOf(packed) & MALFORMED) != 0) {
                cx.flag(TokenFlags.MALFORMED);
                cx.error(LexCodes.MALFORMED_NUMBER, LexCodes.MALFORMED_NUMBER.template().bind());
            }
            return this.kind;
        }

        /**
         * Scans digits and separators while encoding digit count and separator validity.
         *
         * @param cx the active context
         * @param digits the radix-specific digit class
         * @param separator the separator unit or {@code -1}
         * @return the packed digit count and malformed-separator bit
         */
        private static long scanDigits(@NotNull final LexContext cx, @NotNull final CharClass digits,
                                       final int separator) {
            long digitCount = 0L;
            boolean malformed = false;
            boolean previousSeparator = false;
            int sinceCheck = 0;
            while (true) {
                final int consumed = cx.eatWhile(digits);
                if (consumed > 0) {
                    digitCount += consumed;
                    previousSeparator = false;
                    sinceCheck += consumed;
                    sinceCheck = poll(cx, sinceCheck);
                }
                if (separator < 0 || cx.peek() != separator) {
                    break;
                }
                if (digitCount == 0 || previousSeparator) {
                    malformed = true;
                }
                cx.advance();
                previousSeparator = true;
                sinceCheck++;
                sinceCheck = poll(cx, sinceCheck);
            }
            if (previousSeparator) {
                malformed = true;
            }
            return (malformed ? DIGIT_RUN_MALFORMED : 0L) | (digitCount & DIGIT_COUNT_MASK);
        }

        /**
         * Returns the exact ASCII digit class for a supported radix.
         *
         * @param radix one of 2, 8, 10 or 16
         * @return the corresponding shared character class
         */
        @NotNull
        private static CharClass digitClass(final int radix) {
            return switch (radix) {
                case 2 -> CharClass.ASCII_BIN_DIGIT;
                case 8 -> CharClass.ASCII_OCT_DIGIT;
                case 10 -> CharClass.ASCII_DIGIT;
                case 16 -> CharClass.ASCII_HEX_DIGIT;
                default -> throw new AssertionError("unsupported radix: " + radix);
            };
        }

        /**
         * Extracts the digit count from one packed run.
         *
         * @param result the packed run result
         * @return the number of consumed digit units
         */
        private static long digitCount(final long result) {
            return result & DIGIT_COUNT_MASK;
        }

        /**
         * Tests the malformed-separator bit of one packed run.
         *
         * @param result the packed run result
         * @return {@code true} when separator placement was invalid
         */
        private static boolean digitRunMalformed(final long result) {
            return (result & DIGIT_RUN_MALFORMED) != 0L;
        }

        /**
         * Tests whether one unit belongs to the greedy malformed tail.
         *
         * @param unit the next UTF-16 unit or {@code -1}
         * @param separator the configured separator or {@code -1}
         * @return {@code true} for an ASCII letter, ASCII digit or the separator
         */
        private static boolean isMalformedTail(final int unit, final int separator) {
            return CharClass.ASCII_LETTER.contains(unit) || CharClass.ASCII_DIGIT.contains(unit)
                    || (unit >= 0 && unit == separator);
        }
    }

    /**
     * Retains one direct scanner that dispatch invokes without speculative execution.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class CustomRule implements Rule {

        /**
         * First code points on which the scanner owns dispatch.
         */
        @NotNull
        private final CharClass firstChars;

        /**
         * User-supplied scanner invoked exactly once for a selected token.
         */
        @NotNull
        private final Lexer scanner;

        /**
         * Creates one custom registration.
         *
         * @param firstChars the dispatch class
         * @param scanner the direct scanner
         */
        private CustomRule(@NotNull final CharClass firstChars, @NotNull final Lexer scanner) {
            this.firstChars = firstChars;
            this.scanner = scanner;
        }

        /**
         * Rejects speculative scanning because custom effects cannot be rolled back.
         *
         * @param cx the active context
         * @return no value because the method always throws
         */
        @Override
        public long scan(@NotNull final LexContext cx) {
            throw new AssertionError("custom rules are dispatched directly");
        }

        /**
         * Rejects built-in result application because the direct scanner supplies the kind.
         *
         * @param cx the active context
         * @param packed the unused packed result
         * @return no value because the method always throws
         */
        @NotNull
        @Override
        public SyntaxKind apply(@NotNull final LexContext cx, final long packed) {
            throw new AssertionError("custom rules are dispatched directly");
        }

        /**
         * Marks the scanner for precedence dispatch.
         *
         * @return {@code true}
         */
        @Override
        public boolean isCustom() {
            return true;
        }

        /**
         * Reports whether this scanner owns one candidate code point.
         *
         * @param codePoint the current code point
         * @return membership in the configured first-character class
         */
        private boolean startsWith(final int codePoint) {
            return this.firstChars.contains(codePoint);
        }

        /**
         * Runs the user callback once on the live context.
         *
         * @param cx the active context
         * @return the callback's result unchanged
         */
        @NotNull
        private SyntaxKind next(@NotNull final LexContext cx) {
            return this.scanner.next(cx);
        }
    }

    /**
     * Dispatches frozen rules and owns no per-run mutable state.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class BuiltLexer implements Lexer {

        /**
         * Frozen rules in registration and tie-breaking order.
         */
        @NotNull
        private final Rule[] rules;

        /**
         * Candidate rule indices for each ASCII first code point.
         */
        @NotNull
        private final int[][] asciiCandidates;

        /**
         * Conservative candidate rule indices for every non-ASCII code point.
         */
        @NotNull
        private final int[] nonAsciiCandidates;

        /**
         * Code points with no possible candidate, used to bulk-scan unknown runs.
         */
        @NotNull
        private final CharClass unknown;

        /**
         * Error token returned for a maximal unknown run.
         */
        @NotNull
        private final SyntaxKind errorToken;

        /**
         * Rule names retained only for a bounded deterministic summary.
         */
        @NotNull
        private final String[] names;

        /**
         * Builds immutable first-code-point dispatch tables.
         *
         * @param vocabulary the bound vocabulary
         * @param rules the frozen rule array
         * @param firstChars dispatch classes parallel to {@code rules}
         * @param names rule names parallel to {@code rules}
         */
        private BuiltLexer(@NotNull final Vocabulary vocabulary, @NotNull final Rule[] rules,
                           @NotNull final CharClass[] firstChars, @NotNull final String[] names) {
            this.rules = rules;
            this.names = names;
            this.errorToken = vocabulary.errorToken();
            final int[] asciiCounts = new int[128];
            int nonAsciiCount = 0;
            for (final CharClass first : firstChars) {
                for (int codePoint = 0; codePoint < asciiCounts.length; codePoint++) {
                    if (first.contains(codePoint)) {
                        asciiCounts[codePoint]++;
                    }
                }
                if (!first.isAsciiOnly()) {
                    nonAsciiCount++;
                }
            }
            this.asciiCandidates = new int[128][];
            for (int codePoint = 0; codePoint < this.asciiCandidates.length; codePoint++) {
                this.asciiCandidates[codePoint] = new int[asciiCounts[codePoint]];
            }
            this.nonAsciiCandidates = new int[nonAsciiCount];
            final int[] asciiOffsets = new int[128];
            int nonAsciiOffset = 0;
            for (int ruleIndex = 0; ruleIndex < firstChars.length; ruleIndex++) {
                final CharClass first = firstChars[ruleIndex];
                for (int codePoint = 0; codePoint < this.asciiCandidates.length; codePoint++) {
                    if (first.contains(codePoint)) {
                        this.asciiCandidates[codePoint][asciiOffsets[codePoint]++] = ruleIndex;
                    }
                }
                if (!first.isAsciiOnly()) {
                    this.nonAsciiCandidates[nonAsciiOffset++] = ruleIndex;
                }
            }
            this.unknown = CharClass.matching("unrecognized", codePoint -> candidateArray(
                    codePoint, this.asciiCandidates, this.nonAsciiCandidates).length == 0);
        }

        /**
         * Selects custom precedence, longest built-in match or one maximal unknown run.
         *
         * @param cx the active context at a real source code point
         * @return the selected real token kind
         * @throws NullPointerException if {@code cx} is {@code null}
         * @throws LexerContractException if called directly at the selected range end
         */
        @NotNull
        @Override
        public SyntaxKind next(@NotNull final LexContext cx) {
            Objects.requireNonNull(cx, "cx");
            final int start = cx.offset();
            final int codePoint = cx.peekCodePoint();
            if (codePoint < 0) {
                throw cx.contractViolation("rule lexer was called at the range end");
            }
            final int[] candidates = this.candidates(codePoint);
            for (final int candidate : candidates) {
                final Rule rule = this.rules[candidate];
                if (rule instanceof final CustomRule custom && custom.startsWith(codePoint)) {
                    return custom.next(cx);
                }
            }

            long best = NO_MATCH;
            int bestEnd = start;
            int bestRule = -1;
            for (final int candidate : candidates) {
                final Rule rule = this.rules[candidate];
                if (rule.isCustom()) {
                    continue;
                }
                final long result = rule.scan(cx);
                cx.reset(start);
                if (result != NO_MATCH && endOf(result) > bestEnd) {
                    best = result;
                    bestEnd = endOf(result);
                    bestRule = candidate;
                }
            }
            if (bestRule >= 0) {
                cx.advance(bestEnd - start);
                return this.rules[bestRule].apply(cx, best);
            }
            return this.unknownRun(cx, codePoint);
        }

        /**
         * Returns the bounded registration-order description of the immutable lexer.
         *
         * @return a deterministic rule-name summary
         */
        @NotNull
        @Override
        public String toString() {
            return describe("RuleLexer", this.names, false);
        }

        /**
         * Selects the immutable candidate array for one valid code point.
         *
         * @param codePoint the current code point
         * @return the shared candidate array
         */
        @NotNull
        private int[] candidates(final int codePoint) {
            return candidateArray(codePoint, this.asciiCandidates, this.nonAsciiCandidates);
        }

        /**
         * Consumes consecutive text until a real rule can begin and reports one error.
         *
         * @param cx the active context
         * @param firstCodePoint the first unrecognized code point
         * @return the vocabulary error-token kind
         */
        @NotNull
        private SyntaxKind unknownRun(@NotNull final LexContext cx, final int firstCodePoint) {
            int sinceCheck = 0;
            while (true) {
                sinceCheck += cx.eatWhile(this.unknown);
                sinceCheck = poll(cx, sinceCheck);
                if (cx.atEnd()) {
                    break;
                }
                if (this.anyRuleMatchesAtCursor(cx)) {
                    break;
                }
                final int consumed = cx.advanceCodePoint();
                sinceCheck += Character.charCount(consumed);
                sinceCheck = poll(cx, sinceCheck);
            }
            final String rendered = renderCodePoint(firstCodePoint);
            cx.error(LexCodes.UNEXPECTED_CHARACTER,
                    LexCodes.UNEXPECTED_CHARACTER.template().bind(Arg.code("char", rendered)));
            return this.errorToken;
        }

        /**
         * Tests built-in candidates without retaining cursor movement and recognizes custom ownership by first class.
         *
         * @param cx the context at a prospective token boundary
         * @return {@code true} when dispatch can produce a token there
         */
        private boolean anyRuleMatchesAtCursor(@NotNull final LexContext cx) {
            final int start = cx.offset();
            final int codePoint = cx.peekCodePoint();
            for (final int candidate : this.candidates(codePoint)) {
                final Rule rule = this.rules[candidate];
                if (rule instanceof final CustomRule custom) {
                    if (custom.startsWith(codePoint)) {
                        return true;
                    }
                    continue;
                }
                final long result = rule.scan(cx);
                cx.reset(start);
                if (result != NO_MATCH && endOf(result) > start) {
                    return true;
                }
            }
            return false;
        }
    }

    /**
     * Stores punctuation edges in compact sorted arrays with an ASCII root fast path.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class PunctuationTrie {

        /**
         * Root transitions for ASCII first UTF-16 units, or {@code -1}.
         */
        @NotNull
        private final int[] rootAscii;

        /**
         * Sorted outgoing edge units for each node.
         */
        @NotNull
        private final char[][] edgeChars;

        /**
         * Child node indices parallel to {@link #edgeChars}.
         */
        @NotNull
        private final int[][] edgeNodes;

        /**
         * Accepted kind payload at each node, or {@code -1}.
         */
        @NotNull
        private final int[] accept;

        /**
         * Builds and freezes a trie from unique non-empty fixed texts.
         *
         * @param kinds punctuation kinds addressed by payload index
         */
        private PunctuationTrie(@NotNull final SyntaxKind[] kinds) {
            final List<MutableTrieNode> mutable = new ArrayList<>();
            mutable.add(new MutableTrieNode());
            for (int kindIndex = 0; kindIndex < kinds.length; kindIndex++) {
                final String text = Objects.requireNonNull(kinds[kindIndex].fixedText(), "punctuation fixedText");
                int node = 0;
                for (int offset = 0; offset < text.length(); offset++) {
                    node = child(mutable, node, text.charAt(offset));
                }
                mutable.get(node).accept(kindIndex);
            }

            this.rootAscii = new int[128];
            Arrays.fill(this.rootAscii, -1);
            this.edgeChars = new char[mutable.size()][];
            this.edgeNodes = new int[mutable.size()][];
            this.accept = new int[mutable.size()];
            for (int nodeIndex = 0; nodeIndex < mutable.size(); nodeIndex++) {
                final MutableTrieNode node = mutable.get(nodeIndex);
                this.accept[nodeIndex] = node.accept();
                int retained = node.edges().size();
                if (nodeIndex == 0) {
                    for (final Character edge : node.edges().keySet()) {
                        if (edge < 128) {
                            retained--;
                        }
                    }
                }
                final char[] chars = new char[retained];
                final int[] nodes = new int[retained];
                int index = 0;
                for (final java.util.Map.Entry<Character, Integer> edge : node.edges().entrySet()) {
                    if (nodeIndex == 0 && edge.getKey() < 128) {
                        this.rootAscii[edge.getKey()] = edge.getValue();
                    } else {
                        chars[index] = edge.getKey();
                        nodes[index] = edge.getValue();
                        index++;
                    }
                }
                this.edgeChars[nodeIndex] = chars;
                this.edgeNodes[nodeIndex] = nodes;
            }
        }

        /**
         * Walks source units and returns the last accepting prefix.
         *
         * @param cx the active context
         * @return the packed accepting end and kind payload, or no match
         */
        private long match(@NotNull final LexContext cx) {
            final int first = cx.peek();
            if (first < 0) {
                return NO_MATCH;
            }
            final int node;
            if (first < this.rootAscii.length) {
                node = this.rootAscii[first];
            } else {
                node = this.edge(0, (char) first);
            }
            if (node < 0) {
                return NO_MATCH;
            }
            cx.advance();
            int currentNode = node;
            int accepted = this.accept[currentNode];
            int acceptedEnd = accepted >= 0 ? cx.offset() : -1;
            while (this.edgeChars[currentNode].length != 0) {
                final int unit = cx.peek();
                if (unit < 0) {
                    break;
                }
                final int next = this.edge(currentNode, (char) unit);
                if (next < 0) {
                    break;
                }
                cx.advance();
                currentNode = next;
                if (this.accept[currentNode] >= 0) {
                    accepted = this.accept[currentNode];
                    acceptedEnd = cx.offset();
                }
            }
            return accepted < 0 ? NO_MATCH : pack(acceptedEnd, accepted, 0);
        }

        /**
         * Finds one sorted outgoing edge by binary search.
         *
         * @param node the source node index
         * @param unit the UTF-16 edge unit
         * @return the child node index, or {@code -1}
         */
        private int edge(final int node, final char unit) {
            final int index = Arrays.binarySearch(this.edgeChars[node], unit);
            return index < 0 ? -1 : this.edgeNodes[node][index];
        }

        /**
         * Finds or creates a mutable child while a trie is being assembled.
         *
         * @param nodes the mutable node list
         * @param parent the parent node index
         * @param unit the transition unit
         * @return the existing or new child index
         */
        private static int child(@NotNull final List<MutableTrieNode> nodes, final int parent, final char unit) {
            final Integer existing = nodes.get(parent).edges().get(unit);
            if (existing != null) {
                return existing;
            }
            final int created = nodes.size();
            nodes.add(new MutableTrieNode());
            nodes.get(parent).edges().put(unit, created);
            return created;
        }
    }

    /**
     * Holds sorted-map edges only during punctuation-trie construction.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class MutableTrieNode {

        /**
         * Outgoing units kept sorted for deterministic freezing.
         */
        @NotNull
        private final Map<Character, Integer> edges = new TreeMap<>();

        /**
         * Accepted kind payload, or {@code -1}.
         */
        private int accept = -1;

        /**
         * Creates an empty non-accepting node.
         */
        private MutableTrieNode() {
        }

        /**
         * Returns mutable build-time edges.
         *
         * @return the sorted edge map
         */
        @NotNull
        private Map<Character, Integer> edges() {
            return this.edges;
        }

        /**
         * Sets the unique accepting payload.
         *
         * @param payload the kind-array index
         */
        private void accept(final int payload) {
            if (this.accept >= 0) {
                throw new AssertionError("duplicate punctuation text");
            }
            this.accept = payload;
        }

        /**
         * Returns the accepting payload fixed during construction.
         *
         * @return the payload or {@code -1}
         */
        private int accept() {
            return this.accept;
        }
    }

    /**
     * Packs a source end, unsigned payload and two status bits into one allocation-free result.
     *
     * @param end the non-negative exclusive source offset
     * @param payload the unsigned 16-bit payload
     * @param status the two-bit status mask
     * @return the packed rule result
     */
    private static long pack(final int end, final int payload, final int status) {
        return (long) status << 48 | (long) payload << 32 | end;
    }

    /**
     * Extracts an exclusive source end from a packed rule result.
     *
     * @param packed the packed result
     * @return the non-negative exclusive source offset
     */
    private static int endOf(final long packed) {
        return (int) (packed & END_MASK);
    }

    /**
     * Extracts an unsigned 16-bit payload from a packed rule result.
     *
     * @param packed the packed result
     * @return a value from 0 through 65,535
     */
    private static int payloadOf(final long packed) {
        return (int) (packed >>> 32 & 0xFFFFL);
    }

    /**
     * Extracts the two status bits from a packed rule result.
     *
     * @param packed the packed result
     * @return the status mask
     */
    private static int statusOf(final long packed) {
        return (int) (packed >>> 48 & 0x3L);
    }

    /**
     * Polls cancellation after a bounded amount of direct scanning.
     *
     * @param cx the active context
     * @param units direct and bulk units accumulated by the caller
     * @return the remainder below the polling interval
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    private static int poll(@NotNull final LexContext cx, final int units) {
        if (units < LexContext.SCAN_CANCELLATION_INTERVAL) {
            return units;
        }
        cx.cancellation().checkCancelled();
        return units % LexContext.SCAN_CANCELLATION_INTERVAL;
    }

    /**
     * Reports one anchored unterminated-construct diagnostic and sets the matching token flag.
     *
     * @param cx the context at the final token extent
     * @param construct the fixed construct noun
     * @param openingLength the opening delimiter length in UTF-16 units
     */
    private static void reportUnterminated(@NotNull final LexContext cx, @NotNull final String construct,
                                           final int openingLength) {
        cx.flag(TokenFlags.UNTERMINATED);
        final Diagnostic diagnostic = Diagnostic.builder(LexCodes.UNTERMINATED,
                        LexCodes.UNTERMINATED.template().bind(Arg.text("construct", construct)))
                .primary(cx.unit().span(cx.tokenStart(), cx.tokenStart() + openingLength), null)
                .secondary(cx.unit().span(cx.offset(), cx.offset()), "reached end here")
                .build();
        cx.report(diagnostic);
    }

    /**
     * Renders a visible code point literally and an invisible category as a padded Unicode value.
     *
     * @param codePoint the valid source code point
     * @return the literal character or {@code U+XXXX} form
     */
    @NotNull
    private static String renderCodePoint(final int codePoint) {
        final int type = Character.getType(codePoint);
        if (type == Character.UNASSIGNED || type == Character.CONTROL || type == Character.FORMAT
                || type == Character.PRIVATE_USE || type == Character.SURROGATE
                || type == Character.LINE_SEPARATOR || type == Character.PARAGRAPH_SEPARATOR
                || type == Character.SPACE_SEPARATOR) {
            final String digits = Integer.toHexString(codePoint).toUpperCase(Locale.ROOT);
            return "U+" + "0".repeat(Math.max(0, 4 - digits.length())) + digits;
        }
        return new String(Character.toChars(codePoint));
    }

    /**
     * Selects an ASCII-specific or conservative non-ASCII candidate array.
     *
     * @param codePoint the code point to dispatch
     * @param ascii the 128 ASCII arrays
     * @param nonAscii the conservative non-ASCII array
     * @return one immutable candidate array
     */
    @NotNull
    private static int[] candidateArray(final int codePoint, @NotNull final int[][] ascii,
                                        @NotNull final int[] nonAscii) {
        return codePoint >= 0 && codePoint < 128 ? ascii[codePoint] : nonAscii;
    }

    /**
     * Creates an exact character class containing one string's first code point.
     *
     * @param text the non-empty validated string
     * @return an exact one-code-point class
     */
    @NotNull
    private static CharClass firstCodePoint(@NotNull final String text) {
        final int codePoint = text.codePointAt(0);
        return CharClass.of(new String(Character.toChars(codePoint)));
    }

    /**
     * Rejects an empty or line-spanning delimiter at its configuration call.
     *
     * @param text the delimiter text
     * @param name the argument name used in the exception
     * @throws IllegalArgumentException if the text is empty or contains LF or CR
     */
    private static void requireDelimiter(@NotNull final String text, @NotNull final String name) {
        if (text.isEmpty()) {
            throw new IllegalArgumentException(name + " must not be empty");
        }
        if (text.indexOf('\n') >= 0 || text.indexOf('\r') >= 0) {
            throw new IllegalArgumentException(name + " must not contain LF or CR");
        }
    }

    /**
     * Rejects a class proved empty by its ASCII representation.
     *
     * @param chars the character class
     * @param name the rule role used in the exception
     * @throws IllegalArgumentException if the class is ASCII-only and has no ASCII member
     */
    private static void requirePossiblyNonEmpty(@NotNull final CharClass chars, @NotNull final String name) {
        for (int codePoint = 0; codePoint < 128; codePoint++) {
            if (chars.contains(codePoint)) {
                return;
            }
        }
        if (chars.isAsciiOnly()) {
            throw new IllegalArgumentException(name + " character class is empty");
        }
    }

    /**
     * Formats one UTF-16 unit as four upper-case hexadecimal digits.
     *
     * @param value the unsigned unit
     * @return four hexadecimal digits
     */
    @NotNull
    private static String hex(final char value) {
        final String digits = Integer.toHexString(value).toUpperCase(Locale.ROOT);
        return "0".repeat(4 - digits.length()) + digits;
    }

    /**
     * Builds a capped deterministic list of rule names for diagnostics and debuggers.
     *
     * @param type the display type name
     * @param names rule names in registration order
     * @param built the builder lifecycle state, ignored for a built lexer
     * @return a description of at most 512 UTF-16 units
     */
    @NotNull
    private static String describe(@NotNull final String type, @NotNull final String[] names,
                                   final boolean built) {
        final boolean builder = type.equals("RuleLexer.Builder") || type.equals("RuleLexer.EnumBuilder");
        final StringBuilder result = new StringBuilder(Math.min(DESCRIPTION_LIMIT, 64 + names.length * 12));
        result.append(type).append("[rules=");
        for (int index = 0; index < names.length; index++) {
            final String separator = index == 0 ? "" : ", ";
            final int reserved = builder ? 16 : 2;
            if (result.length() + separator.length() + names[index].length() + reserved > DESCRIPTION_LIMIT) {
                result.append(index == 0 ? "…" : ", …");
                break;
            }
            result.append(separator).append(names[index]);
        }
        if (builder) {
            result.append(", built=").append(built);
        }
        return result.append(']').toString();
    }
}
