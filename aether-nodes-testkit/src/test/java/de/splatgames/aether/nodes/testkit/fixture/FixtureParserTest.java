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
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies parser state transitions at line and virtual-file boundaries.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class FixtureParserTest {

    @Test
    @DisplayName("the parser distinguishes absent and present trailing line feeds")
    void distinguishesTrailingLineFeed() {
        assertAll(
                () -> assertThat(FixtureParser.parse("a", FixtureSyntax.defaults()).single().text()).isEqualTo("a"),
                () -> assertThat(FixtureParser.parse("a\n", FixtureSyntax.defaults()).single().text())
                        .isEqualTo("a\n"),
                () -> assertThat(FixtureParser.parse("a\n\n", FixtureSyntax.defaults()).single().text())
                        .isEqualTo("a\n\n"));
    }

    @Test
    @DisplayName("explicit locations are deferred until all source lines of their file are known")
    void resolvesForwardExplicitLocationAtClose() {
        final Fixture fixture = FixtureParser.parse("~@2:1..2:2 ref\na\nb", FixtureSyntax.defaults());

        assertThat(fixture.single().annotations().getFirst().range()).hasToString("TextRange[start=2, end=3]");
    }

    @Test
    @DisplayName("default files are created only for unheaded content or a completely unheaded fixture")
    void createsDefaultFilesOnlyWhenRequired() {
        final Fixture headed = FixtureParser.parse("//- /named\nx", FixtureSyntax.defaults());
        final Fixture leading = FixtureParser.parse("x\n//- /named\ny", FixtureSyntax.defaults());

        assertAll(
                () -> assertThat(headed.files()).extracting(FixtureFile::path).containsExactly("/named"),
                () -> assertThat(leading.files()).extracting(FixtureFile::path)
                        .containsExactly("/main", "/named"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> FixtureParser.parse(
                                "x\n//- /main\ny",
                                FixtureSyntax.defaults()))
                        .withMessageContaining("duplicate file path"));
    }
}
