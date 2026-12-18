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

package de.splatgames.aether.nodes.syntax.green;

import de.splatgames.aether.nodes.kind.KindRegistry;
import de.splatgames.aether.nodes.kind.KindSpec;
import de.splatgames.aether.nodes.kind.SyntaxKind;
import org.jetbrains.annotations.NotNull;

/**
 * Supplies one compact kind universe shared by green-tree tests.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class GreenFixtures {

    /**
     * Owns every shared fixture kind.
     */
    @NotNull
    static final KindRegistry REGISTRY = KindRegistry.create();

    /**
     * Ordinary numeric token kind.
     */
    @NotNull
    static final SyntaxKind NUMBER = REGISTRY.register("calc", "NUMBER", KindSpec.token());

    /**
     * Fixed addition-token kind.
     */
    @NotNull
    static final SyntaxKind PLUS = REGISTRY.register("calc", "PLUS", KindSpec.fixed("+"));

    /**
     * Plain whitespace-trivia kind.
     */
    @NotNull
    static final SyntaxKind WHITESPACE = REGISTRY.register("calc", "WHITESPACE", KindSpec.trivia());

    /**
     * Comment-trivia kind.
     */
    @NotNull
    static final SyntaxKind COMMENT = REGISTRY.register("calc", "COMMENT", KindSpec.comment());

    /**
     * Zero-width end-of-input token kind.
     */
    @NotNull
    static final SyntaxKind EOF = REGISTRY.register("calc", "EOF", KindSpec.eof());

    /**
     * Error-token kind.
     */
    @NotNull
    static final SyntaxKind BAD = REGISTRY.register("calc", "BAD", KindSpec.errorToken());

    /**
     * Binary-expression node kind.
     */
    @NotNull
    static final SyntaxKind BINARY = REGISTRY.register("calc", "BINARY", KindSpec.node());

    /**
     * Generic list node kind.
     */
    @NotNull
    static final SyntaxKind LIST = REGISTRY.register("calc", "LIST", KindSpec.node());

    /**
     * Error-node kind.
     */
    @NotNull
    static final SyntaxKind ERROR_NODE = REGISTRY.register("calc", "ERROR_NODE", KindSpec.errorNode());

    /**
     * Prevents fixture-container construction.
     */
    private GreenFixtures() {
    }

    /**
     * Creates one non-interned numeric token.
     *
     * @param text exact token text
     * @return a new numeric token
     */
    @NotNull
    static GreenToken token(@NotNull final String text) {
        return GreenToken.of(NUMBER, text);
    }
}
