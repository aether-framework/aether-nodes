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

package de.splatgames.aether.nodes.preprocess.text;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies text preprocessing result accessors, identity, and null validation.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class TextPreprocessResultTest {

    @Test
    @DisplayName("result exposes the output text report macros and proof")
    void exposesRunValues() {
        final TextFixtures.Run run = TextFixtures.run("@define X 1\n${X}\n");
        final TextPreprocessResult result = run.result();

        assertAll(
                () -> assertThat(result.text()).isSameAs(result.output().text()),
                () -> assertThat(result.text().asString()).isEqualTo("\n1\n"),
                () -> assertThat(result.macros().names()).containsExactly("X"),
                () -> assertThat(result.errorProof()).isNull(),
                () -> assertThat(result.toString()).contains("3 chars"));
    }

    @Test
    @DisplayName("factory rejects every null component")
    void rejectsNullComponents() {
        final TextFixtures.Run run = TextFixtures.run("");
        final TextPreprocessResult result = run.result();

        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> TextPreprocessResult.of(null, result.report(), result.macros())),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> TextPreprocessResult.of(result.output(), null, result.macros())),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> TextPreprocessResult.of(result.output(), result.report(), null)));
    }
}
