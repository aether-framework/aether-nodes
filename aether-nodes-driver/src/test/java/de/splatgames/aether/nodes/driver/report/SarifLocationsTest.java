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

package de.splatgames.aether.nodes.driver.report;

import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies SARIF artifact URI precedence, UTF-16 regions, snippets and BOM handling.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class SarifLocationsTest {

    @Test
    @DisplayName("file resources strictly beneath the source root use encoded relative URIs")
    void relativizesResourcesBeneathRoot() {
        final Path root = Path.of("source-root").toAbsolutePath().normalize();
        final Path file = root.resolve("nested").resolve("a b.calc");
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(
                SourceText.of("a b.calc", "x"), ResourceId.file(file));
        final SarifOptions options = SarifOptions.builder().sourceRoot(root).build();

        final SarifLocations.Location location = SarifLocations.physical(unit.span(), sources, options, true);

        assertAll(
                () -> assertThat(location).isNotNull(),
                () -> assertThat(location.artifact().uri()).isEqualTo("nested/a%20b.calc"),
                () -> assertThat(location.artifact().uriBaseId()).isEqualTo("SRCROOT"),
                () -> assertThat(location.artifact().virtual()).isFalse());
    }

    @Test
    @DisplayName("resource exactly at the root remains an absolute file URI")
    void keepsRootResourceAbsolute() {
        final Path root = Path.of("source-root").toAbsolutePath().normalize();
        final ResourceId resource = ResourceId.file(root);
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("root", "x"), resource);
        final SarifOptions options = SarifOptions.builder().sourceRoot(root).build();

        final SarifLocations.Location location = SarifLocations.physical(unit.span(), sources, options, true);

        assertAll(
                () -> assertThat(location.artifact().uri())
                        .isEqualTo(resource.toUri().toASCIIString()),
                () -> assertThat(location.artifact().uriBaseId()).isNull(),
                () -> assertThat(location.artifact().virtual()).isFalse());
    }

    @Test
    @DisplayName("virtual names preserve slashes and encode colon spaces Unicode and lone surrogates")
    void encodesVirtualNames() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(
                SourceText.of("a:b c/ü" + (char) 0xD800, "x"));

        final SarifLocations.Location location = SarifLocations.physical(
                unit.span(), sources, SarifOptions.defaults(), true);

        assertAll(
                () -> assertThat(location.artifact().uri())
                        .isEqualTo("a%3Ab%20c/%C3%BC%EF%BF%BD"),
                () -> assertThat(location.artifact().uriBaseId()).isNull(),
                () -> assertThat(location.artifact().virtual()).isTrue());
    }

    @Test
    @DisplayName("regions use UTF-16 columns and capture bounded exact snippets")
    void buildsUtf16RegionAndSnippet() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("unicode.calc", "a😀b\r\ncd"));

        final SarifLocations.Location location = SarifLocations.physical(
                unit.span(1, 4), sources, SarifOptions.defaults(), true);
        final SarifLocations.Region region = location.region();

        assertAll(
                () -> assertThat(region.startLine()).isEqualTo(1),
                () -> assertThat(region.startColumn()).isEqualTo(2),
                () -> assertThat(region.endLine()).isEqualTo(1),
                () -> assertThat(region.endColumn()).isEqualTo(5),
                () -> assertThat(region.charOffset()).isEqualTo(1),
                () -> assertThat(region.charLength()).isEqualTo(3),
                () -> assertThat(region.snippet()).isEqualTo("😀b"),
                () -> assertThat(location.firstLine()).isEqualTo("a😀b"));
    }

    @Test
    @DisplayName("BOM text omits character offsets and empty spans omit snippets")
    void omitsBomOffsetsAndEmptySnippet() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("bom.calc", "abc", 3));

        final SarifLocations.Location location = SarifLocations.physical(
                unit.span(1, 1), sources, SarifOptions.defaults(), true);
        final SarifLocations.Region region = location.region();

        assertAll(
                () -> assertThat(region.charOffset()).isNull(),
                () -> assertThat(region.charLength()).isNull(),
                () -> assertThat(region.snippet()).isNull(),
                () -> assertThat(region.startColumn()).isEqualTo(region.endColumn()));
    }

    @Test
    @DisplayName("unknown and out-of-range physical spans are omitted")
    void omitsInvalidSpans() {
        final SourceMap sources = ReportFixtures.basicSources();

        assertAll(
                () -> assertThat(SarifLocations.physical(
                        new de.splatgames.aether.nodes.source.Span(sources.unit(0).id(), 0, 99),
                        sources, SarifOptions.defaults(), true)).isNull(),
                () -> assertThat(SarifLocations.physical(
                        new de.splatgames.aether.nodes.source.Span(
                                de.splatgames.aether.nodes.source.SourceId.of(99), 0, 1),
                        sources, SarifOptions.defaults(), true)).isNull());
    }
}
