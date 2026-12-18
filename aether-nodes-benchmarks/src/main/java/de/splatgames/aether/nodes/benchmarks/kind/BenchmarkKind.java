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

package de.splatgames.aether.nodes.benchmarks.kind;

import de.splatgames.aether.nodes.kind.EnumKinds;
import de.splatgames.aether.nodes.kind.KindDeclaration;
import de.splatgames.aether.nodes.kind.KindSpec;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

/**
 * Declares a compact language-like kind set used by kind lookup benchmarks.
 *
 * <p>The declaration contains keyword hits, fixed punctuation, a generic token and every role required to derive a
 * vocabulary. Enum constants and the derived binding are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see KindLookupBenchmark
 */
enum BenchmarkKind implements KindDeclaration {

    /**
     * Declares the {@code if} keyword.
     */
    IF(KindSpec.keyword("if")),

    /**
     * Declares the {@code else} keyword.
     */
    ELSE(KindSpec.keyword("else")),

    /**
     * Declares the {@code while} keyword.
     */
    WHILE(KindSpec.keyword("while")),

    /**
     * Declares the {@code return} keyword.
     */
    RETURN(KindSpec.keyword("return")),

    /**
     * Declares the {@code true} keyword.
     */
    TRUE(KindSpec.keyword("true")),

    /**
     * Declares the {@code false} keyword.
     */
    FALSE(KindSpec.keyword("false")),

    /**
     * Declares the {@code null} keyword.
     */
    NULL(KindSpec.keyword("null")),

    /**
     * Declares the {@code import} keyword.
     */
    IMPORT(KindSpec.keyword("import")),

    /**
     * Declares an opening parenthesis token.
     */
    L_PAREN(KindSpec.fixed("(")),

    /**
     * Declares a closing parenthesis token.
     */
    R_PAREN(KindSpec.fixed(")")),

    /**
     * Declares an opening brace token.
     */
    L_BRACE(KindSpec.fixed("{")),

    /**
     * Declares a closing brace token.
     */
    R_BRACE(KindSpec.fixed("}")),

    /**
     * Declares a generic identifier token.
     */
    IDENT(KindSpec.token()),

    /**
     * Declares the unique end-of-input token.
     */
    EOF(KindSpec.eof()),

    /**
     * Declares the unique malformed-token kind.
     */
    ERROR_TOKEN(KindSpec.errorToken()),

    /**
     * Declares the unique malformed-node kind.
     */
    ERROR_NODE(KindSpec.errorNode());

    /**
     * Holds the single registry and enum binding used by benchmark state.
     */
    @NotNull
    static final EnumKinds<BenchmarkKind> KINDS = EnumKinds.of(BenchmarkKind.class);

    /**
     * Holds the immutable properties copied into the registry.
     */
    @NotNull
    private final KindSpec spec;

    /**
     * Associates one declaration constant with its immutable specification.
     *
     * @param spec the properties copied into the registered kind
     */
    BenchmarkKind(@NotNull final KindSpec spec) {
        this.spec = spec;
    }

    /**
     * Returns the immutable properties for registration.
     *
     * @return the specification associated with the enum constant
     */
    @NotNull
    @Override
    @Contract(pure = true)
    public KindSpec spec() {
        return this.spec;
    }
}
