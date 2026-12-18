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

package de.splatgames.aether.nodes.examples.lines;

import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.lex.Token;
import de.splatgames.aether.nodes.lex.TokenFlags;
import de.splatgames.aether.nodes.parse.CompletedMarker;
import de.splatgames.aether.nodes.parse.Marker;
import de.splatgames.aether.nodes.parse.Parser;
import de.splatgames.aether.nodes.parse.RecoveryScope;
import de.splatgames.aether.nodes.parse.grammar.OperatorTable;
import de.splatgames.aether.nodes.parse.grammar.ParserBase;
import de.splatgames.aether.nodes.parse.grammar.Pratt;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.HashSet;
import java.util.Set;

/**
 * Records a resilient concrete-syntax event stream for the line-oriented language.
 *
 * <p>Section-local recovery stops at the next header, so malformed entries do not swallow later sections. Every
 * recursive expression descent passes through the Pratt driver's nesting scope. Breakpoints in the ordinary rule
 * methods observe the actual parse because no grammar recording or generated code is involved.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class LineGrammar extends ParserBase<LineKind> {

    /**
     * Expression precedence including a left-associative glued right-shift operator.
     */
    @NotNull
    static final OperatorTable OPERATORS = OperatorTable.builder(LineKind.KINDS)
            .infixGlued(
                    1,
                    OperatorTable.Associativity.LEFT,
                    LineKind.BINARY,
                    LineKind.SHR,
                    LineKind.GT,
                    LineKind.GT)
            .infixLeft(2, LineKind.BINARY, LineKind.PLUS, LineKind.MINUS)
            .infixLeft(3, LineKind.BINARY, LineKind.STAR)
            .prefix(4, LineKind.PREFIX, LineKind.MINUS)
            .operandLabel("expression")
            .build();

    /**
     * Exact key spellings already declared in the active top-level or section scope.
     */
    @NotNull
    private final Set<String> keys = new HashSet<>();

    /**
     * Binds the grammar helpers to one parser cursor.
     *
     * @param parser the single-use parser cursor
     */
    LineGrammar(@NotNull final Parser parser) {
        super(parser, LineKind.KINDS);
    }

    // @formatter:off
    // @start region="lineGrammarFile"
    /**
     * Consumes the contents wrapped by the facade-owned file root.
     *
     * <p>Only a header or a key at a line start begins an item. Other significant tokens are retained in individual
     * error nodes, including unmatched closing brackets, so they cannot stop recovery before later lines.
     */
    void file() {
        while (!this.atEof()) {
            final int mark = this.parser().position();
            if (this.at(LineKind.L_BRACKET)) {
                this.section();
            } else if (this.isEntryAtLineStart()) {
                this.entry();
            } else {
                this.bumpError("expected a section or an entry");
            }
            this.parser().requireAdvanced(mark);
        }
    }
    // @end
    // @formatter:on

    /**
     * Parses one header and the entries up to the next section.
     *
     * <p>The key-membership set is reset at every header. An inline key immediately after a valid header remains an
     * entry and reports {@code LN0003}; later recovery resumes only at a key beginning a line. Other significant
     * tokens are retained in error nodes until the next header or end of input.
     */
    private void section() {
        final Marker section = this.open();
        final Marker header = this.open();
        this.expect(LineKind.L_BRACKET);
        this.expect(LineKind.KEY);
        final boolean headerClosed = this.expect(LineKind.R_BRACKET);
        this.complete(header, LineKind.HEADER);
        this.keys.clear();
        boolean mayHaveInlineEntry = headerClosed;
        while (!this.atEof() && !this.at(LineKind.L_BRACKET)) {
            final int mark = this.parser().position();
            if (this.isEntryAtLineStart() || (mayHaveInlineEntry && this.at(LineKind.KEY))) {
                this.entry();
            } else {
                this.bumpError("expected an entry");
            }
            mayHaveInlineEntry = false;
            this.parser().requireAdvanced(mark);
        }
        this.complete(section, LineKind.SECTION);
    }

    /**
     * Reports whether the current significant token starts an entry line.
     *
     * @return {@code true} when the current token is a line-start key
     */
    private boolean isEntryAtLineStart() {
        return this.at(LineKind.KEY) && this.atLineStart();
    }

    /**
     * Reports whether the current significant token begins a physical source line.
     *
     * @return {@code true} when the current token has the line-start flag
     */
    private boolean atLineStart() {
        return (this.parser().currentFlags() & TokenFlags.AT_LINE_START) != 0;
    }

    // @formatter:off
    // @start region="lineGrammarEntry"
    /**
     * Parses one key, equals sign and optional value while reporting language-specific key rules.
     *
     * <p>Exact key text is compared case-sensitively. A duplicate warning does not prevent the entry from being
     * recorded.
     */
    private void entry() {
        final Marker entry = this.open();
        if (this.at(LineKind.KEY)) {
            final boolean lineStart = (this.parser().currentFlags() & TokenFlags.AT_LINE_START) != 0;
            final Token keyToken = this.take(LineKind.KEY);
            final String key = this.parser().tokens().text(keyToken.index());
            if (!lineStart) {
                this.reportAt(
                        LineCodes.ENTRY_NOT_AT_LINE_START,
                        LineCodes.ENTRY_NOT_AT_LINE_START.message(Arg.code("key", key)),
                        keyToken);
            }
            if (!this.keys.add(key)) {
                this.reportAt(
                        LineCodes.DUPLICATE_KEY,
                        LineCodes.DUPLICATE_KEY.message(Arg.code("key", key)),
                        keyToken);
            }
        } else {
            this.expect(LineKind.KEY);
        }
        if (this.expect(LineKind.EQ)) {
            this.value();
        }
        this.complete(entry, LineKind.ENTRY);
    }
    // @end
    // @formatter:on

    /**
     * Parses free text and any embedded interpolations into one value node.
     */
    private void value() {
        final Marker value = this.open();
        while (this.at(LineKind.TEXT) || this.at(LineKind.DOLLAR_BRACE)) {
            if (this.at(LineKind.TEXT)) {
                this.bump();
            } else {
                this.interpolation();
            }
        }
        this.complete(value, LineKind.VALUE);
    }

    /**
     * Parses one interpolation with a brace recovery boundary.
     *
     * <p>An empty interpolation receives {@code LN0001}. Other missing atoms and delimiters use the framework's
     * expected-token diagnostics.
     */
    private void interpolation() {
        final Marker interpolation = this.open();
        final Token open = this.take(LineKind.DOLLAR_BRACE);
        if (this.at(LineKind.R_BRACE)) {
            this.report(
                    LineCodes.EMPTY_INTERPOLATION,
                    LineCodes.EMPTY_INTERPOLATION.message(),
                    this.span(open).cover(this.currentSpan()));
        } else {
            try (final RecoveryScope _ = this.recoverAt(this.set(LineKind.R_BRACE))) {
                if (Pratt.expression(this.parser(), OPERATORS, this::atom) == null) {
                    this.parser().errorExpected();
                }
            }
        }
        this.expect(LineKind.R_BRACE);
        this.complete(interpolation, LineKind.INTERPOLATION);
    }

    /**
     * Parses a literal or nested parenthesized expression.
     *
     * <p>A key that starts a new source line cannot continue an interpolation because the lexer has already restored
     * line mode after reporting its unterminated delimiter.
     *
     * @param parser the active cursor supplied by the Pratt driver
     * @return the completed atom marker, or {@code null} when no atom starts here
     */
    @Nullable
    private CompletedMarker atom(@NotNull final Parser parser) {
        if (this.at(LineKind.NUMBER) || (this.at(LineKind.KEY) && !this.atLineStart())) {
            final Marker literal = this.open();
            this.bump();
            return this.complete(literal, LineKind.LITERAL);
        }
        if (!this.at(LineKind.L_PAREN)) {
            return null;
        }
        final Marker parenthesized = this.open();
        this.bump();
        if (Pratt.expression(parser, OPERATORS, this::atom) == null) {
            this.parser().errorExpected();
        }
        this.expect(LineKind.R_PAREN);
        return this.complete(parenthesized, LineKind.PAREN);
    }
}
