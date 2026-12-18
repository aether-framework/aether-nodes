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

import de.splatgames.aether.nodes.kind.EnumKinds;
import de.splatgames.aether.nodes.kind.KindDeclaration;
import de.splatgames.aether.nodes.kind.KindSpec;
import org.jetbrains.annotations.NotNull;

/**
 * Declares the complete token and node vocabulary of the line-oriented example.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SuppressWarnings("ImmutableEnumChecker")
enum LineKind implements KindDeclaration {

    /**
     * Opening section bracket.
     */
    L_BRACKET(KindSpec.fixed("[")),

    /**
     * Closing section bracket.
     */
    R_BRACKET(KindSpec.fixed("]")),

    /**
     * Entry assignment token.
     */
    EQ(KindSpec.fixed("=")),

    /**
     * Addition token.
     */
    PLUS(KindSpec.fixed("+")),

    /**
     * Subtraction and prefix-negation token.
     */
    MINUS(KindSpec.fixed("-")),

    /**
     * Multiplication token.
     */
    STAR(KindSpec.fixed("*")),

    /**
     * Single greater-than token used to form a glued shift.
     */
    GT(KindSpec.fixed(">")),

    /**
     * Opening expression parenthesis.
     */
    L_PAREN(KindSpec.fixed("(")),

    /**
     * Closing expression parenthesis.
     */
    R_PAREN(KindSpec.fixed(")")),

    /**
     * Interpolation opener.
     */
    DOLLAR_BRACE(KindSpec.fixed("${")),

    /**
     * Interpolation closer.
     */
    R_BRACE(KindSpec.fixed("}")),

    /**
     * Synthetic glued right-shift operator.
     */
    SHR(KindSpec.fixed(">>")),

    /**
     * ASCII key or expression identifier.
     */
    KEY(KindSpec.token().withDisplay("key")),

    /**
     * Decimal integer literal.
     */
    NUMBER(KindSpec.token().withDisplay("number")),

    /**
     * Free-form value text.
     */
    TEXT(KindSpec.token().withDisplay("text")),

    /**
     * Preserved CR, LF or CRLF trivia token.
     */
    NEWLINE(KindSpec.trivia()),

    /**
     * Preserved horizontal-space trivia token.
     */
    WHITESPACE(KindSpec.trivia()),

    /**
     * Preserved line comment.
     */
    COMMENT(KindSpec.comment()),

    /**
     * Token retaining malformed source text.
     */
    UNKNOWN(KindSpec.errorToken()),

    /**
     * Required end-of-input token.
     */
    EOF(KindSpec.eof()),

    /**
     * Complete file root.
     */
    FILE(KindSpec.node()),

    /**
     * Section and its following entries.
     */
    SECTION(KindSpec.node()),

    /**
     * Bracketed section header.
     */
    HEADER(KindSpec.node()),

    /**
     * Key/value entry.
     */
    ENTRY(KindSpec.node()),

    /**
     * Free-text entry value.
     */
    VALUE(KindSpec.node()),

    /**
     * Embedded expression.
     */
    INTERPOLATION(KindSpec.node()),

    /**
     * Binary expression reduction.
     */
    BINARY(KindSpec.node()),

    /**
     * Prefix expression reduction.
     */
    PREFIX(KindSpec.node()),

    /**
     * Number or key expression atom.
     */
    LITERAL(KindSpec.node()),

    /**
     * Parenthesized expression atom.
     */
    PAREN(KindSpec.node()),

    /**
     * Required parser recovery node.
     */
    ERROR(KindSpec.errorNode());

    /**
     * Enum-to-kind binding and complete vocabulary.
     */
    @NotNull
    static final EnumKinds<LineKind> KINDS = EnumKinds.of(LineKind.class);

    /**
     * Immutable declaration properties copied into the registry.
     */
    @NotNull
    private final KindSpec spec;

    /**
     * Creates one declaration.
     *
     * @param spec the immutable kind properties
     */
    LineKind(@NotNull final KindSpec spec) {
        this.spec = spec;
    }

    /**
     * Returns properties copied into the shared registry.
     *
     * @return the immutable kind specification
     */
    @NotNull
    @Override
    public KindSpec spec() {
        return this.spec;
    }
}
