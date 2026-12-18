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

package de.splatgames.aether.nodes.examples.conf;

import de.splatgames.aether.nodes.kind.EnumKinds;
import de.splatgames.aether.nodes.kind.KindDeclaration;
import de.splatgames.aether.nodes.kind.KindSpec;
import org.jetbrains.annotations.NotNull;

/**
 * Declares the complete token and node vocabulary of the configuration example language.
 *
 * <p>The declaration is immutable and shared by parsing, formatting, typed views and editor operations. Token kinds
 * retain every source character, including comments, horizontal whitespace and all supported line terminators.
 *
 * <h2>Thread safety</h2>
 * Enum constants and {@link #KINDS} are immutable and safe for concurrent use.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SuppressWarnings("ImmutableEnumChecker")
public enum ConfKind implements KindDeclaration {

    // @formatter:off
    // @start region="confKinds"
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
     * ASCII section or entry name.
     */
    KEY(KindSpec.token().withDisplay("key")),

    /**
     * Free-form entry value with surrounding horizontal blanks excluded.
     */
    VALUE_TEXT(KindSpec.token().withDisplay("value")),

    /**
     * Physical directive line text beginning with {@code @}.
     */
    DIRECTIVE(KindSpec.token().withDisplay("directive")),

    /**
     * Preserved horizontal-space trivia.
     */
    WHITESPACE(KindSpec.trivia()),

    /**
     * Preserved CR, LF or CRLF trivia.
     */
    NEWLINE(KindSpec.trivia()),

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
     * Bracketed section header.
     */
    HEADER(KindSpec.node()),

    /**
     * Key/value entry.
     */
    ENTRY(KindSpec.node()),

    /**
     * Physical directive item.
     */
    DIRECTIVE_LINE(KindSpec.node()),

    /**
     * Required parser recovery node.
     */
    ERROR(KindSpec.errorNode());

    /**
     * Enum-to-kind binding and complete vocabulary.
     */
    @NotNull
    public static final EnumKinds<ConfKind> KINDS = EnumKinds.of(ConfKind.class);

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
    ConfKind(@NotNull final KindSpec spec) {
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
    // @end
    // @formatter:on
}
