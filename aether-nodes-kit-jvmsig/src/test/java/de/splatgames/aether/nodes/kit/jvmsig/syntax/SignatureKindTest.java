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

package de.splatgames.aether.nodes.kit.jvmsig.syntax;

import de.splatgames.aether.nodes.kind.EnumKinds;
import de.splatgames.aether.nodes.kind.Vocabulary;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies signature kind registration, roles, order, and bracket metadata.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class SignatureKindTest {

    @Test
    @DisplayName("registration uses the jvmsig namespace and ordinal order")
    void registersStableQualifiedNames() {
        final EnumKinds<SignatureKind> kinds = SignatureKind.kinds();
        assertThat(List.of(SignatureKind.values()).stream().map(Enum::name)).containsExactly(
                "IDENT", "AT", "LT", "GT", "L_BRACKET", "R_BRACKET", "L_PAREN", "R_PAREN",
                "COMMA", "DOT", "ELLIPSIS", "QUESTION", "AMP", "SEMI", "VOID", "BOOLEAN", "BYTE",
                "CHAR", "SHORT", "INT", "LONG", "FLOAT", "DOUBLE", "EXTENDS", "SUPER", "THROWS",
                "FINAL", "CLASS", "INTERFACE", "IMPLEMENTS", "THIS", "MODIFIER", "RESERVED", "STRING",
                "CHAR_LITERAL", "NUMBER", "PUNCT", "WHITESPACE", "ERROR_TOKEN", "EOF", "METHOD_SIG",
                "CONSTRUCTOR_SIG", "FIELD_SIG", "CLASS_HEADER", "TYPE_PARAMS", "TYPE_PARAM", "PARAMS",
                "PARAM", "TYPE", "CLASS_TYPE", "SEGMENT", "TYPE_ARGS", "TYPE_ARG", "WILDCARD", "DIMS",
                "THROWS_CLAUSE", "ANNOTATION", "MODIFIERS", "ERROR");
        for (final SignatureKind declaration : SignatureKind.values()) {
            assertThat(kinds.kind(declaration).qualifiedName()).isEqualTo("jvmsig:" + declaration.name());
        }
    }

    @Test
    @DisplayName("token trivia error EOF and node roles are registered")
    void registersRoles() {
        final EnumKinds<SignatureKind> kinds = SignatureKind.kinds();
        assertThat(kinds.kind(SignatureKind.IDENT).isToken()).isTrue();
        assertThat(kinds.kind(SignatureKind.WHITESPACE).isTrivia()).isTrue();
        assertThat(kinds.kind(SignatureKind.ERROR_TOKEN).isError()).isTrue();
        assertThat(kinds.kind(SignatureKind.EOF).isEof()).isTrue();
        assertThat(kinds.kind(SignatureKind.METHOD_SIG).isNode()).isTrue();
        assertThat(kinds.kind(SignatureKind.ERROR).isError()).isTrue();
    }

    @Test
    @DisplayName("the vocabulary balances conventional and angle brackets")
    void registersBracketPairsAndKeywords() {
        final EnumKinds<SignatureKind> kinds = SignatureKind.kinds();
        final Vocabulary vocabulary = SignatureKind.vocabulary();
        assertThat(vocabulary.closerOf(kinds.kind(SignatureKind.L_PAREN)))
                .isSameAs(kinds.kind(SignatureKind.R_PAREN));
        assertThat(vocabulary.closerOf(kinds.kind(SignatureKind.L_BRACKET)))
                .isSameAs(kinds.kind(SignatureKind.R_BRACKET));
        assertThat(vocabulary.closerOf(kinds.kind(SignatureKind.LT)))
                .isSameAs(kinds.kind(SignatureKind.GT));
        assertThat(vocabulary.keyword("void", 0, 4)).isSameAs(kinds.kind(SignatureKind.VOID));
        assertThat(vocabulary.keyword("public", 0, 6)).isNull();
    }

    @Test
    @DisplayName("the shared binding and vocabulary retain identity")
    void sharesRegisteredObjects() {
        final EnumKinds<SignatureKind> kinds = SignatureKind.kinds();
        final Vocabulary vocabulary = SignatureKind.vocabulary();
        assertThat(SignatureKind.kinds()).isSameAs(kinds);
        assertThat(SignatureKind.vocabulary()).isSameAs(vocabulary);
    }
}
