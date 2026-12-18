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

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies fixture marker defaults, copy methods and ambiguity validation.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class FixtureSyntaxTest {

    @Test
    @DisplayName("defaults exposes the stable marker set")
    void defaultsExposeMarkers() {
        final FixtureSyntax syntax = FixtureSyntax.defaults();

        assertAll(
                () -> assertThat(syntax.fileHeader()).isEqualTo("//- "),
                () -> assertThat(syntax.annotationPrefix()).isEmpty(),
                () -> assertThat(syntax.cursor()).isEqualTo("$0"),
                () -> assertThat(syntax.defaultFile()).isEqualTo("/main"),
                () -> assertThat(FixtureSyntax.defaults()).isSameAs(syntax));
    }

    @Test
    @DisplayName("copy methods leave the original unchanged and participate in value equality")
    void copiesAreIndependentValues() {
        final FixtureSyntax defaults = FixtureSyntax.defaults();
        final FixtureSyntax changed = defaults.withFileHeader("FILE ")
                .withAnnotationPrefix(";")
                .withCursor("|")
                .withDefaultFile("/entry");
        final FixtureSyntax equal = FixtureSyntax.defaults().withFileHeader("FILE ")
                .withAnnotationPrefix(";")
                .withCursor("|")
                .withDefaultFile("/entry");

        assertAll(
                () -> assertThat(defaults.fileHeader()).isEqualTo("//- "),
                () -> assertThat(changed).isEqualTo(equal),
                () -> assertThat(changed.hashCode()).isEqualTo(equal.hashCode()),
                () -> assertThat(changed.toString()).isEqualTo(
                        "FixtureSyntax[fileHeader=FILE , annotationPrefix=;, cursor=|, defaultFile=/entry]"));
    }

    @Test
    @DisplayName("marker copies reject null with the parameter name")
    void rejectsNullMarkers() {
        final FixtureSyntax syntax = FixtureSyntax.defaults();

        assertAll(
                () -> assertThatNullPointerException().isThrownBy(() -> syntax.withFileHeader(null))
                        .withMessage("marker"),
                () -> assertThatNullPointerException().isThrownBy(() -> syntax.withAnnotationPrefix(null))
                        .withMessage("prefix"),
                () -> assertThatNullPointerException().isThrownBy(() -> syntax.withCursor(null))
                        .withMessage("marker"),
                () -> assertThatNullPointerException().isThrownBy(() -> syntax.withDefaultFile(null))
                        .withMessage("path"));
    }

    @Test
    @DisplayName("empty line-breaking and ambiguous marker values are rejected")
    void rejectsInvalidMarkers() {
        final FixtureSyntax syntax = FixtureSyntax.defaults();

        assertAll(
                () -> assertThatIllegalArgumentException().isThrownBy(() -> syntax.withFileHeader("")),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> syntax.withCursor("")),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> syntax.withFileHeader("x\n")),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> syntax.withAnnotationPrefix("\r")),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> syntax.withCursor("^")),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> syntax.withCursor("~x")),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> syntax.withFileHeader("$0")),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> syntax.withDefaultFile(" ")),
                () -> assertThat(syntax.withAnnotationPrefix("").annotationPrefix()).isEmpty());
    }
}
