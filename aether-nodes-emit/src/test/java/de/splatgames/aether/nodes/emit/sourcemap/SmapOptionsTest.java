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
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies JSR-45 export option values.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class SmapOptionsTest {

    @Test
    @DisplayName("defaults select Guest display resolution and unit names")
    void exposesDefaults() {
        final SmapOptions options = SmapOptions.defaults();

        assertAll(
                () -> assertThat(SmapOptions.defaults()).isSameAs(options),
                () -> assertThat(options.stratum()).isEqualTo("Guest"),
                () -> assertThat(options.resolution()).isSameAs(SpanResolution.DISPLAY),
                () -> assertThat(options.paths()).isSameAs(PathFormatter.unitName()));
    }

    @Test
    @DisplayName("stratum accepts the ASCII Java identifier subset except Java")
    void validatesStratum() {
        assertAll(
                () -> assertThat(SmapOptions.defaults().withStratum("_x").stratum()).isEqualTo("_x"),
                () -> assertThat(SmapOptions.defaults().withStratum("KotlinDebug").stratum())
                        .isEqualTo("KotlinDebug"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> SmapOptions.defaults().withStratum("Java"))
                        .withMessageContaining("implicit"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> SmapOptions.defaults().withStratum("1x")),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> SmapOptions.defaults().withStratum("")),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> SmapOptions.defaults().withStratum("a-b")));
    }

    @Test
    @DisplayName("value equality retains formatter identity")
    void suppliesValueSemantics() {
        final PathFormatter formatter = unit -> unit.name();
        final SmapOptions first = SmapOptions.defaults()
                .withStratum("KotlinDebug")
                .withResolution(SpanResolution.ORIGINAL)
                .withPaths(formatter);
        final SmapOptions equal = SmapOptions.defaults()
                .withStratum("KotlinDebug")
                .withResolution(SpanResolution.ORIGINAL)
                .withPaths(formatter);

        assertAll(
                () -> assertThat(first).isEqualTo(equal),
                () -> assertThat(first.hashCode()).isEqualTo(equal.hashCode()),
                () -> assertThat(first).isNotEqualTo(equal.withPaths(unit -> unit.name())),
                () -> assertThat(first.hashCode()).isEqualTo(equal.withPaths(unit -> unit.name()).hashCode()),
                () -> assertThat(first.toString())
                        .isEqualTo("SmapOptions[stratum=KotlinDebug, resolution=ORIGINAL, paths=custom]"));
    }

    @Test
    @DisplayName("required references reject null")
    void rejectsNulls() {
        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> SmapOptions.defaults().withStratum(null))
                        .withMessage("stratum"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> SmapOptions.defaults().withResolution(null))
                        .withMessage("resolution"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> SmapOptions.defaults().withPaths(null))
                        .withMessage("formatter"));
    }

    @Test
    @DisplayName("different stratums retain useful option hash dispersion")
    void hashesDifferentStratumsApart() {
        final Set<Integer> hashes = new HashSet<>();
        for (int index = 0; index < 1_000; index++) {
            hashes.add(SmapOptions.defaults().withStratum("Stratum" + index).hashCode());
        }

        assertThat(hashes).hasSizeGreaterThanOrEqualTo(990);
    }
}
