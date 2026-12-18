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

package de.splatgames.aether.nodes.emit.sourcemap;

import de.splatgames.aether.nodes.diagnostic.render.PathFormatter;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies Source Map v3 export option values.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class SourceMapV3OptionsTest {

    @Test
    @DisplayName("defaults select display resolution unit names and symbol names")
    void exposesDefaults() {
        final SourceMapV3Options options = SourceMapV3Options.defaults();

        assertAll(
                () -> assertThat(SourceMapV3Options.defaults()).isSameAs(options),
                () -> assertThat(options.resolution()).isSameAs(SpanResolution.DISPLAY),
                () -> assertThat(options.paths()).isSameAs(PathFormatter.unitName()),
                () -> assertThat(options.sourcesContent()).isFalse(),
                () -> assertThat(options.sourceRoot()).isNull(),
                () -> assertThat(options.names()).isTrue());
    }

    @Test
    @DisplayName("with methods return equal value copies and compare formatters by identity")
    void copiesAndComparesValues() {
        final PathFormatter paths = unit -> "src/" + unit.name();
        final SourceMapV3Options first = SourceMapV3Options.defaults()
                .withResolution(SpanResolution.ORIGINAL)
                .withPaths(paths)
                .withSourcesContent(true)
                .withSourceRoot("root")
                .withNames(false);
        final SourceMapV3Options equal = SourceMapV3Options.defaults()
                .withResolution(SpanResolution.ORIGINAL)
                .withPaths(paths)
                .withSourcesContent(true)
                .withSourceRoot("root")
                .withNames(false);

        assertAll(
                () -> assertThat(first).isEqualTo(equal),
                () -> assertThat(first.hashCode()).isEqualTo(equal.hashCode()),
                () -> assertThat(first).isNotEqualTo(equal.withPaths(unit -> "src/" + unit.name())),
                () -> assertThat(first.hashCode()).isEqualTo(
                        equal.withPaths(unit -> "src/" + unit.name()).hashCode()),
                () -> assertThat(first.toString()).isEqualTo(
                        "SourceMapV3Options[resolution=ORIGINAL, paths=custom, sourcesContent=true, "
                                + "sourceRoot=set, names=false]"));
    }

    @Test
    @DisplayName("required option references reject null")
    void rejectsNulls() {
        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> SourceMapV3Options.defaults().withResolution(null))
                        .withMessage("resolution"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> SourceMapV3Options.defaults().withPaths(null))
                        .withMessage("formatter"),
                () -> assertThat(SourceMapV3Options.defaults().withSourceRoot(null).sourceRoot()).isNull());
    }

    @Test
    @DisplayName("different source roots retain useful option hash dispersion")
    void hashesDifferentSourceRootsApart() {
        final Set<Integer> hashes = new HashSet<>();
        for (int index = 0; index < 1_000; index++) {
            hashes.add(SourceMapV3Options.defaults().withSourceRoot("root-" + index).hashCode());
        }

        assertThat(hashes).hasSizeGreaterThanOrEqualTo(990);
    }
}
