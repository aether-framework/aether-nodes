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

package de.splatgames.aether.nodes.emit.c;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies that generated block comments remain inert and single-line.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class CCommentsTest {

    @Test
    @DisplayName("unsafe code points become one underscore each")
    void sanitizesUnsafeText() {
        assertAll(
                () -> assertThat(CComments.block("")).isEqualTo("/*  */"),
                () -> assertThat(CComments.block("a*/b")).isEqualTo("/* a__b */"),
                () -> assertThat(CComments.block("x\\")).isEqualTo("/* x_ */"),
                () -> assertThat(CComments.block("é\n?")).isEqualTo("/* ___ */"),
                () -> assertThat(CComments.block("*/ x = 1; /*"))
                        .isEqualTo("/* __ x _ 1_ __ */"),
                () -> assertThat(CComments.block("line\\")).isEqualTo("/* line_ */"),
                () -> assertThat(CComments.block("😀")).isEqualTo("/* _ */"),
                () -> assertThat(CComments.block("\uD800")).isEqualTo("/* _ */"));
    }

    @Test
    @DisplayName("every output matches the inert comment grammar")
    void matchesSafeGrammar() {
        final String hostile = "Az09 _.- */\\?\r\n" + (char) 0 + "é😀";
        assertThat(CComments.block(hostile)).matches("/\\* [A-Za-z0-9 _.-]* \\*/");
    }

    @Test
    @DisplayName("null text is rejected by name")
    void rejectsNull() {
        assertThatNullPointerException().isThrownBy(() -> CComments.block(null)).withMessage("text");
    }
}
