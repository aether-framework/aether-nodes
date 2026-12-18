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

package de.splatgames.aether.nodes.benchmarks.inputs;

import de.splatgames.aether.nodes.kind.KindDeclaration;
import de.splatgames.aether.nodes.kind.KindSpec;
import org.jetbrains.annotations.NotNull;

/**
 * Declares the token and node kinds of the shared configuration benchmark fixture.
 *
 * <p>The enum is immutable and thread-safe. Its declaration order is stable so every tree benchmark uses the same
 * vocabulary and kind identifiers.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SuppressWarnings("ImmutableEnumChecker")
public enum ConfigKind implements KindDeclaration {

    /**
     * Identifier token.
     */
    IDENT(KindSpec.token()),

    /**
     * Decimal-number token.
     */
    NUMBER(KindSpec.token()),

    /**
     * Quoted-string token.
     */
    STRING(KindSpec.token()),

    /**
     * Opening square bracket.
     */
    L_BRACKET(KindSpec.fixed("[")),

    /**
     * Closing square bracket.
     */
    R_BRACKET(KindSpec.fixed("]")),

    /**
     * Assignment token.
     */
    EQ(KindSpec.fixed("=")),

    /**
     * Horizontal-space trivia.
     */
    WHITESPACE(KindSpec.trivia()),

    /**
     * Line-terminator trivia.
     */
    NEWLINE(KindSpec.trivia()),

    /**
     * Line-comment trivia.
     */
    COMMENT(KindSpec.comment()),

    /**
     * Unrecognized source token.
     */
    ERROR_TOKEN(KindSpec.errorToken()),

    /**
     * End-of-file token.
     */
    EOF(KindSpec.eof()),

    /**
     * Complete configuration file node.
     */
    FILE(KindSpec.node()),

    /**
     * Section node.
     */
    SECTION(KindSpec.node()),

    /**
     * Section-header node.
     */
    HEADER(KindSpec.node()),

    /**
     * Configuration-entry node.
     */
    ENTRY(KindSpec.node()),

    /**
     * Entry-value node.
     */
    VALUE(KindSpec.node()),

    /**
     * Recovered malformed-input node.
     */
    ERROR_NODE(KindSpec.errorNode());

    /**
     * Immutable properties copied into the registered vocabulary.
     */
    @NotNull
    private final KindSpec spec;

    /**
     * Creates one declaration with immutable kind properties.
     *
     * @param spec the kind properties
     */
    ConfigKind(@NotNull final KindSpec spec) {
        this.spec = spec;
    }

    /**
     * Returns the properties copied into the registered syntax kind.
     *
     * @return the immutable kind specification
     */
    @NotNull
    @Override
    public KindSpec spec() {
        return this.spec;
    }
}
