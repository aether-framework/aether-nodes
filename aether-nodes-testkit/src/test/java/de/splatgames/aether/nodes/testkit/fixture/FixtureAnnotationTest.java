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

package de.splatgames.aether.nodes.testkit.fixture;

import de.splatgames.aether.nodes.source.text.TextRange;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies fixture annotation value validation and severity classification.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class FixtureAnnotationTest {

    @ParameterizedTest
    @ValueSource(strings = {"error", "warning", "bug", "info", "hint", "note", "help"})
    @DisplayName("all exact lower-case severity tags are recognized")
    void recognizesSeverityTags(@NotNull final String tag) {
        final FixtureAnnotation annotation = new FixtureAnnotation("/main", TextRange.of(0, 1), 1, tag, null, "");

        assertThat(annotation.isSeverity()).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = {"Error", "ERROR", "def"})
    @DisplayName("feature and differently cased tags are not severities")
    void rejectsOtherSeveritySpellings(@NotNull final String tag) {
        final FixtureAnnotation annotation = new FixtureAnnotation("/main", null, 1, tag, null, "payload");

        assertThat(annotation.isSeverity()).isFalse();
    }

    @Test
    @DisplayName("the record validates required components line number and tag content")
    void validatesComponents() {
        assertAll(
                () -> assertThatNullPointerException().isThrownBy(
                        () -> new FixtureAnnotation(null, null, 1, "tag", null, ""))
                        .withMessage("path"),
                () -> assertThatNullPointerException().isThrownBy(
                        () -> new FixtureAnnotation("/main", null, 1, null, null, ""))
                        .withMessage("tag"),
                () -> assertThatNullPointerException().isThrownBy(
                        () -> new FixtureAnnotation("/main", null, 1, "tag", null, null))
                        .withMessage("payload"),
                () -> assertThatIllegalArgumentException().isThrownBy(
                        () -> new FixtureAnnotation("/main", null, 0, "tag", null, "")),
                () -> assertThatIllegalArgumentException().isThrownBy(
                        () -> new FixtureAnnotation("/main", null, 1, " ", null, "")));
    }
}
