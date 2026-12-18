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

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies default behavior of the enum lexer SPI.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class EnumLexerTest {

    @Test
    @DisplayName("default restartability accepts exactly base mode stacks")
    void defaultsToBaseRestartability() {
        final EnumLexer<LexKind> lexer = cx -> LexKind.IDENT;
        final ModeStack base = TestLexers.baseModes();
        final ModeStack nested = base.push(new TestLexers.Interpolation(1));

        assertAll(
                () -> assertThat(lexer.isRestartable(base)).isTrue(),
                () -> assertThat(lexer.isRestartable(nested)).isFalse(),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> lexer.isRestartable(null)).withMessage("modes"));
    }

    @Test
    @DisplayName("default finish accepts an active context and rejects null")
    void hasNoOpFinish() {
        final EnumLexer<LexKind> lexer = cx -> LexKind.IDENT;

        assertThatNullPointerException()
                .isThrownBy(() -> lexer.finish(null))
                .withMessage("cx");
    }
}
