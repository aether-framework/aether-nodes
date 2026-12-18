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

package de.splatgames.aether.nodes.examples.signatures;

import de.splatgames.aether.nodes.kind.BracketPair;
import de.splatgames.aether.nodes.kind.SyntaxKind;
import de.splatgames.aether.nodes.lex.Token;
import de.splatgames.aether.nodes.lex.TokenBuffer;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Objects;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Tests the shared Java-like signature vocabulary and lexer.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class SigKindTest {

    @Test
    @DisplayName("declares parentheses, square brackets and angle brackets in order")
    void declaresBracketPairsInOrder() {
        final List<BracketPair> brackets = SigKind.VOCABULARY.brackets();
        final List<SyntaxKind> opens = brackets.stream().map(BracketPair::open).toList();
        final List<SyntaxKind> closes = brackets.stream().map(BracketPair::close).toList();

        assertEquals(List.of(SigKind.KINDS.kind(SigKind.L_PAREN), SigKind.KINDS.kind(SigKind.L_BRACKET),
                SigKind.KINDS.kind(SigKind.LT)), opens);
        assertEquals(List.of(SigKind.KINDS.kind(SigKind.R_PAREN), SigKind.KINDS.kind(SigKind.R_BRACKET),
                SigKind.KINDS.kind(SigKind.GT)), closes);
    }

    @Test
    @DisplayName("tokenizes qualified generic array types with the expected kinds")
    void tokenizesSignaturePunctuation() {
        final TokenBuffer tokens = SigKind.tokenize("a.b<c>[]");
        final List<SyntaxKind> kinds = tokens.asList().stream().map(Token::kind).toList();

        assertEquals(List.of(SigKind.KINDS.kind(SigKind.IDENT), SigKind.KINDS.kind(SigKind.DOT),
                SigKind.KINDS.kind(SigKind.IDENT), SigKind.KINDS.kind(SigKind.LT),
                SigKind.KINDS.kind(SigKind.IDENT), SigKind.KINDS.kind(SigKind.GT),
                SigKind.KINDS.kind(SigKind.L_BRACKET), SigKind.KINDS.kind(SigKind.R_BRACKET),
                SigKind.KINDS.kind(SigKind.EOF)), kinds);
    }

    @Test
    @DisplayName("creates a fresh standalone signature unit and accepts dollar signs in identifiers")
    void createsStandaloneUnitAndAcceptsDollarIdentifiers() {
        final TokenBuffer first = SigKind.tokenize("$a$b");
        final TokenBuffer second = SigKind.tokenize("$a$b");

        assertEquals(SigKind.UNIT_NAME, first.unit().name());
        assertEquals(SigKind.KINDS.kind(SigKind.IDENT), first.kind(0));
        assertEquals("$a$b", first.text(0));
        assertEquals(SigKind.UNIT_NAME, second.unit().name());
        assertNotSame(first.unit(), second.unit());
    }

    @Test
    @DisplayName("reports non-ASCII letters, non-breaking spaces and byte-order marks as lexical errors")
    void reportsCharactersOutsideTheIdentifierAndWhitespaceClasses() {
        final List<String> inputs = List.of("é", "𝔸", " ", "﻿");
        final List<Integer> ends = List.of(1, 2, 1, 1);

        for (int index = 0; index < inputs.size(); index++) {
            final TokenBuffer tokens = SigKind.tokenize(inputs.get(index));

            assertEquals(1, tokens.diagnostics().size());
            assertEquals("AN0100", Objects.requireNonNull(tokens.diagnostics().getFirst().code()).id());
            assertEquals(0, tokens.diagnostics().getFirst().anchorSpan().start());
            assertEquals(ends.get(index), tokens.diagnostics().getFirst().anchorSpan().end());
        }
    }

    @Test
    @DisplayName("rejects null signature text")
    void rejectsNullText() {
        final NullPointerException failure = assertThrows(NullPointerException.class, () -> SigKind.tokenize(null));

        assertEquals("text", failure.getMessage());
    }
}
