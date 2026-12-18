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

package de.splatgames.aether.nodes.examples.mote.part1;

import de.splatgames.aether.nodes.kind.EnumKinds;
import de.splatgames.aether.nodes.kind.KindDeclaration;
import de.splatgames.aether.nodes.kind.KindSpec;
import org.jetbrains.annotations.NotNull;

// @formatter:off
// @start region="motePart1Kinds"
/**
 * Declares the lexer-only Mote vocabulary at the end of tutorial part one.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SuppressWarnings("ImmutableEnumChecker")
enum MoteKind implements KindDeclaration {
    /**
     * ASCII identifier token.
     */
    IDENT(KindSpec.token().withDisplay("identifier")),
    /**
     * Decimal integer token.
     */
    INT(KindSpec.token().withDisplay("integer")),
    /**
     * Opening parenthesis.
     */
    L_PAREN(KindSpec.fixed("(")),
    /**
     * Closing parenthesis.
     */
    R_PAREN(KindSpec.fixed(")")),
    /**
     * Addition operator.
     */
    PLUS(KindSpec.fixed("+")),
    /**
     * Subtraction operator.
     */
    MINUS(KindSpec.fixed("-")),
    /**
     * Multiplication operator.
     */
    STAR(KindSpec.fixed("*")),
    /**
     * Division operator.
     */
    SLASH(KindSpec.fixed("/")),
    /**
     * Preserved whitespace trivia.
     */
    WHITESPACE(KindSpec.trivia()),
    /**
     * Preserved line comment.
     */
    COMMENT(KindSpec.comment()),
    /**
     * Token retaining an unrecognized source character.
     */
    UNKNOWN(KindSpec.errorToken()),
    /**
     * Required end-of-input token.
     */
    EOF(KindSpec.eof()),
    /**
     * Required parser recovery node even though this checkpoint only tokenizes.
     */
    ERROR(KindSpec.errorNode());

    /**
     * Enum-to-kind binding and complete vocabulary.
     */
    @NotNull
    static final EnumKinds<MoteKind> KINDS = EnumKinds.of(MoteKind.class);
    /**
     * Immutable declaration properties copied into the registry.
     */
    @NotNull
    private final KindSpec spec;

    /**
     * Creates one Mote kind declaration.
     *
     * @param spec the immutable kind properties
     */
    MoteKind(@NotNull final KindSpec spec) {
        this.spec = spec;
    }

    /**
     * Returns properties copied into the Mote registry.
     *
     * @return the immutable kind specification
     */
    @NotNull
    @Override
    public KindSpec spec() {
        return this.spec;
    }
}
// @end
// @formatter:on
