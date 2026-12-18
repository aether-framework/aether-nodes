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

import de.splatgames.aether.nodes.kind.EnumKinds;
import de.splatgames.aether.nodes.kind.KindDeclaration;
import de.splatgames.aether.nodes.kind.KindSpec;
import org.jetbrains.annotations.NotNull;

/**
 * Declares token and node kinds shared by lexer storage tests.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SuppressWarnings("ImmutableEnumChecker")
enum LexKind implements KindDeclaration {

    /**
     * Identifier token.
     */
    IDENT(KindSpec.token()),

    /**
     * Number token.
     */
    NUMBER(KindSpec.token()),

    /**
     * Addition operator token.
     */
    PLUS(KindSpec.fixed("+")),

    /**
     * String token.
     */
    STRING(KindSpec.token()),

    /**
     * Whitespace trivia.
     */
    WHITESPACE(KindSpec.trivia()),

    /**
     * Line-comment trivia.
     */
    LINE_COMMENT(KindSpec.comment()),

    /**
     * Newline trivia.
     */
    NEWLINE(KindSpec.trivia()),

    /**
     * Zero-width virtual indentation token.
     */
    INDENT(KindSpec.virtual()),

    /**
     * Error token.
     */
    ERROR_TOKEN(KindSpec.errorToken()),

    /**
     * End-of-input token.
     */
    EOF(KindSpec.eof()),

    /**
     * Ordinary syntax node used to prove T5 rejection.
     */
    FILE(KindSpec.node()),

    /**
     * Error syntax node required by the vocabulary contract.
     */
    ERROR_NODE(KindSpec.errorNode());

    /**
     * Enum-to-registry mapping and vocabulary.
     */
    static final EnumKinds<LexKind> KINDS = EnumKinds.of(LexKind.class);

    /**
     * Immutable kind properties copied during registration.
     */
    @NotNull
    private final KindSpec spec;

    /**
     * Creates one declaration constant.
     *
     * @param spec the immutable properties
     */
    LexKind(@NotNull final KindSpec spec) {
        this.spec = spec;
    }

    /**
     * Returns properties copied into the registered kind.
     *
     * @return the immutable specification
     */
    @NotNull
    @Override
    public KindSpec spec() {
        return this.spec;
    }
}
