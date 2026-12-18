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

package de.splatgames.aether.nodes.parse;

import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.code.CodeSpace;
import de.splatgames.aether.nodes.diagnostic.code.DiagnosticCode;
import de.splatgames.aether.nodes.diagnostic.message.MessageTemplate;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

/**
 * Declares framework diagnostics for malformed parser input, parser limits and grammar contract failures.
 *
 * <p>Error constants have class-path explanations available through
 * {@link CodeSpace#explanation(DiagnosticCode)}. Bug constants describe grammar implementation defects and are exempt
 * from explanation coverage. Producers bind every declared template argument instead of formatting messages directly.
 *
 * <h2>Thread safety</h2>
 * Constants and their templates are immutable and safe to share between parser runs and threads.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Parser
 * @see GrammarException
 */
@SuppressWarnings("ImmutableEnumChecker")
public enum ParseCodes implements DiagnosticCode {

    /**
     * Reports a required token missing at the parser's zero-width insertion point.
     */
    EXPECTED_TOKEN("AN0200", Severity.ERROR, "expected a different token",
            "expected {expected}, found {found}"),

    /**
     * Reports unusable input at the current token or over a skipped recovery region.
     */
    UNEXPECTED_TOKEN("AN0201", Severity.ERROR, "unexpected token", "{message}"),

    /**
     * Reports a group whose nesting exceeds the configured limit, anchored on the skipped group.
     */
    NESTING_TOO_DEEP("AN0202", Severity.ERROR, "nesting too deep",
            "nesting too deep (limit {limit})"),

    /**
     * Reports significant input left after the grammar completed its root.
     */
    UNEXPECTED_TRAILING_INPUT("AN0203", Severity.ERROR, "unexpected input after the end",
            "unexpected {found} after the end of the input"),

    /**
     * Reports a second non-associative operator of one level in an unparenthesized chain.
     */
    OPERATOR_NOT_CHAINABLE("AN0204", Severity.ERROR, "operator cannot be chained",
            "operator {operator} cannot be chained"),

    /**
     * Reports a parse whose compact event count would exceed the configured limit.
     */
    INPUT_TOO_LARGE("AN0206", Severity.ERROR, "input is too large to parse",
            "input is too large to parse (limit {limit} events)"),

    /**
     * Reports a grammar branch or loop that was required to consume but did not.
     */
    NO_PROGRESS("AN0290", Severity.BUG, "grammar made no progress",
            "grammar made no progress at {token}: {detail}"),

    /**
     * Reports excessive classification work without consuming a significant token.
     */
    OUT_OF_FUEL("AN0291", Severity.BUG, "grammar ran out of fuel",
            "grammar ran out of fuel at {token} after {fuel} non-consuming lookups"),

    /**
     * Reports misuse of markers, syntax kinds or glued-token operations by a grammar.
     */
    GRAMMAR_CONTRACT_VIOLATED("AN0292", Severity.BUG, "grammar contract violated",
            "grammar contract violated: {detail}"),

    /**
     * Reports one more error than the configured threshold at one significant-token position without reaching a lower
     * grammar-nesting depth.
     */
    REPEATED_ERRORS("AN0293", Severity.BUG, "repeated errors at one position",
            "grammar reported {count} errors at the same position");

    /**
     * Stable wire id in the framework code space.
     */
    @NotNull
    private final String id;

    /**
     * Default severity before collector policy is applied.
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
     * Creates one immutable parser code declaration.
     *
     * @param id the stable framework wire id
     * @param severity the default severity
     * @param summary the short stable description
     * @param pattern the structured message pattern
     */
    ParseCodes(@NotNull final String id, @NotNull final Severity severity,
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
     * Returns the framework code space that owns every parser code.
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
     * Returns the severity used before reporting policy overrides.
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
