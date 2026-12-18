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

package de.splatgames.aether.nodes.examples.minic;

import de.splatgames.aether.nodes.kind.BracketPair;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Verifies the MiniC vocabulary categories and derived delimiter pairs.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class MiniCKindTest {

    @Test
    @DisplayName("declares every MiniC kind exactly once with its intended category")
    void declaresEveryKindOnce() {
        assertAll(
                () -> assertEquals(MiniCKind.values().length, MiniCKind.KINDS.kinds().size()),
                () -> assertFalse(MiniCKind.KINDS.kind(MiniCKind.IDENT).isTrivia()),
                () -> assertTrue(MiniCKind.KINDS.kind(MiniCKind.WHITESPACE).isTrivia()),
                () -> assertTrue(MiniCKind.KINDS.kind(MiniCKind.NEWLINE).isTrivia()),
                () -> assertTrue(MiniCKind.KINDS.kind(MiniCKind.SPLICE).isTrivia()),
                () -> assertTrue(MiniCKind.KINDS.kind(MiniCKind.LINE_COMMENT).isComment()),
                () -> assertTrue(MiniCKind.KINDS.kind(MiniCKind.BLOCK_COMMENT).isComment()),
                () -> assertTrue(MiniCKind.KINDS.kind(MiniCKind.EOF).isEof()),
                () -> assertTrue(MiniCKind.KINDS.kind(MiniCKind.ERROR).isError()));
    }

    @Test
    @DisplayName("derives parenthesis and brace pairs from fixed spellings")
    void derivesParenthesesAndBraces() {
        final BracketPair parentheses = new BracketPair(
                MiniCKind.KINDS.kind(MiniCKind.L_PAREN),
                MiniCKind.KINDS.kind(MiniCKind.R_PAREN));
        final BracketPair braces = new BracketPair(
                MiniCKind.KINDS.kind(MiniCKind.L_BRACE),
                MiniCKind.KINDS.kind(MiniCKind.R_BRACE));

        assertAll(
                () -> assertTrue(MiniCKind.KINDS.vocabulary().brackets().contains(parentheses)),
                () -> assertTrue(MiniCKind.KINDS.vocabulary().brackets().contains(braces)));
    }
}
