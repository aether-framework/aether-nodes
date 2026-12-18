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

import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.code.CodeSpace;
import de.splatgames.aether.nodes.diagnostic.code.DiagnosticCode;
import de.splatgames.aether.nodes.diagnostic.message.MessageTemplate;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

/**
 * Declares framework diagnostics for lexical input and lexer-driver failures.
 *
 * <p>Every constant carries a reusable structured message template. Language lexers bind the declared parameter names
 * instead of formatting text themselves. Error and warning constants have class-path explanations available through
 * {@link CodeSpace#explanation(DiagnosticCode)}; the contract-violation bug is exempt from explanation coverage.
 *
 * <h2>Thread safety</h2>
 * Constants and their templates are immutable and safe to share across lexer runs and threads.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see LexContext
 * @see Tokenizer
 */
@SuppressWarnings("ImmutableEnumChecker")
public enum LexCodes implements DiagnosticCode {

    /**
     * Reports source text for which no lexical rule exists.
     */
    UNEXPECTED_CHARACTER("AN0100", Severity.ERROR, "unexpected character",
            "unexpected character {char}"),

    /**
     * Reports a construct whose closing delimiter is absent.
     */
    UNTERMINATED("AN0101", Severity.ERROR, "unterminated construct",
            "unterminated {construct}"),

    /**
     * Reports an escape sequence that the language does not recognize.
     */
    INVALID_ESCAPE("AN0102", Severity.ERROR, "invalid escape sequence",
            "invalid escape sequence {escape}"),

    /**
     * Reports an integer literal outside the selected target type.
     */
    INTEGER_TOO_LARGE("AN0103", Severity.ERROR, "integer literal out of range",
            "integer literal is too large for {type}"),

    /**
     * Reports a number token that violates the language's numeric shape.
     */
    MALFORMED_NUMBER("AN0104", Severity.ERROR, "malformed number literal",
            "malformed number literal"),

    /**
     * Reports an explicit bidirectional embedding, override or isolate control.
     */
    TEXT_FLOW_CONTROL("AN0105", Severity.WARNING, "text-flow control character",
            "text-flow control character {codepoint} in {construct}"),

    /**
     * Reports that a lexer run exhausted its absolute token budget.
     */
    TOO_MANY_TOKENS("AN0106", Severity.ERROR, "too many tokens",
            "too many tokens (limit {limit})"),

    /**
     * Reports that a lexer attempted to exceed the configured mode-stack depth.
     */
    MODE_DEPTH_EXCEEDED("AN0107", Severity.ERROR, "lexer modes nested too deeply",
            "lexer modes nested too deeply (limit {limit})"),

    /**
     * Reports a lexer implementation that violated the driver contract.
     */
    LEXER_CONTRACT_VIOLATED("AN0108", Severity.BUG, "lexer contract violated",
            "lexer contract violated: {detail}"),

    /**
     * Reports a source character that is invisible inside identifiers or similar text.
     */
    INVISIBLE_CHARACTER("AN0109", Severity.WARNING, "invisible character",
            "invisible character {codepoint} in source"),

    /**
     * Reports a floating-point literal outside the supported representable range.
     */
    FLOAT_OUT_OF_RANGE("AN0110", Severity.ERROR, "floating-point literal out of range",
            "floating-point literal is out of range"),

    /**
     * Reports a digit that is not valid in the selected radix.
     */
    INVALID_DIGIT("AN0111", Severity.ERROR, "invalid digit for the base",
            "invalid digit {digit} for base {radix}"),

    /**
     * Reports a digit separator in a position not accepted by the literal grammar.
     */
    MISPLACED_SEPARATOR("AN0112", Severity.ERROR, "misplaced digit separator",
            "misplaced digit separator");

    /**
     * Stable wire id in the framework code space.
     */
    @NotNull
    private final String id;

    /**
     * Default severity before caller policy is applied.
     */
    @NotNull
    private final Severity severity;

    /**
     * Short stable English description.
     */
    @NotNull
    private final String summary;

    /**
     * Reusable structured message pattern.
     */
    @NotNull
    private final MessageTemplate template;

    /**
     * Creates one immutable lexical code declaration.
     *
     * @param id the stable framework wire id
     * @param severity the default severity
     * @param summary the short stable description
     * @param pattern the structured message pattern
     */
    LexCodes(@NotNull final String id, @NotNull final Severity severity,
             @NotNull final String summary, @NotNull final String pattern) {
        this.id = id;
        this.severity = severity;
        this.summary = summary;
        this.template = MessageTemplate.of(pattern);
    }

    /**
     * Returns the stable framework wire id.
     *
     * @return the {@code AN} id assigned to the constant
     */
    @NotNull
    @Override
    @Contract(pure = true)
    public String id() {
        return this.id;
    }

    /**
     * Returns the framework code space that owns every lexical code.
     *
     * @return {@link CodeSpace#FRAMEWORK}
     */
    @NotNull
    @Override
    @Contract(pure = true)
    public CodeSpace space() {
        return CodeSpace.FRAMEWORK;
    }

    /**
     * Returns the severity used before policy overrides.
     *
     * @return the constant's declared severity
     */
    @NotNull
    @Override
    @Contract(pure = true)
    public Severity defaultSeverity() {
        return this.severity;
    }

    /**
     * Returns the stable short English description.
     *
     * @return a lower-case summary without a trailing period
     */
    @NotNull
    @Override
    @Contract(pure = true)
    public String summary() {
        return this.summary;
    }

    /**
     * Returns the structured template that producers must bind completely.
     *
     * @return the non-null message template
     */
    @NotNull
    @Override
    @Contract(pure = true)
    public MessageTemplate template() {
        return this.template;
    }

    /**
     * Returns the stable wire id for logs and compact displays.
     *
     * @return the same value as {@link #id()}
     */
    @NotNull
    @Override
    @Contract(pure = true)
    public String toString() {
        return this.id;
    }
}
