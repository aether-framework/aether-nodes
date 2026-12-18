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

package de.splatgames.aether.nodes.process.toolchain.c;

import de.splatgames.aether.nodes.process.toolchain.diagnostic.PresumedNames;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

/**
 * Verifies C translation-unit file names, defaults and bounded text forms.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class CUnitTest {

    @Test
    @DisplayName("creates an unmapped unit for any text including empty text")
    void createsUnmappedUnit() {
        final CUnit unit = CUnit.of("a.tiny.out", "");

        assertThat(unit.fileName()).isEqualTo("a.tiny.out");
        assertThat(unit.text()).isEmpty();
        assertThat(unit.names().size()).isZero();
        assertThat(unit.sourceMap()).isNull();
        assertThat(unit.sources()).isNotNull();
    }

    @Test
    @DisplayName("accepts a file name at the 128-unit limit")
    void acceptsMaximumFileName() {
        final String fileName = "a".repeat(CUnit.MAX_FILE_NAME_LENGTH - 2) + ".c";

        assertThat(CUnit.of(fileName, "").fileName()).hasSize(CUnit.MAX_FILE_NAME_LENGTH);
    }

    @ParameterizedTest(name = "rejects {0}")
    @MethodSource("invalidFileNames")
    @DisplayName("rejects unsafe and non-portable generated file names")
    void rejectsInvalidFileName(@NotNull final String fileName) {
        assertThatIllegalArgumentException().isThrownBy(() -> CUnit.of(fileName, ""));
    }

    @Test
    @DisplayName("rejects a generated file name equal to a presumed source key")
    void rejectsPresumedNameCollision() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit guest = sources.addRoot(SourceText.of("program.c", "guest"));
        final PresumedNames.Builder builder = PresumedNames.builder();
        final String key = builder.register(guest);

        assertThat(key).isEqualTo("program.c");
        assertThatIllegalArgumentException().isThrownBy(
                () -> new CUnit("program.c", "", builder.build(), sources, null));
    }

    @Test
    @DisplayName("rejects null required components")
    void rejectsNulls() {
        final PresumedNames names = PresumedNames.builder().build();
        final SourceMap sources = SourceMap.create();

        assertThatNullPointerException().isThrownBy(() -> new CUnit(null, "", names, sources, null))
                .withMessage("fileName");
        assertThatNullPointerException().isThrownBy(() -> new CUnit("a.c", null, names, sources, null))
                .withMessage("text");
        assertThatNullPointerException().isThrownBy(() -> new CUnit("a.c", "", null, sources, null))
                .withMessage("names");
        assertThatNullPointerException().isThrownBy(() -> new CUnit("a.c", "", names, null, null))
                .withMessage("sources");
        assertThatNullPointerException().isThrownBy(() -> CUnit.of(null, "")).withMessage("fileName");
        assertThatNullPointerException().isThrownBy(() -> CUnit.of("a.c", null)).withMessage("text");
    }

    @Test
    @DisplayName("text form reports only file name and UTF-16 length")
    void boundsTextForm() {
        final CUnit unit = CUnit.of("program.c", "x".repeat(1_000_000));

        assertThat(unit.toString()).isEqualTo("CUnit[program.c, 1000000 chars]");
    }

    /**
     * Supplies file names forbidden by the portable generated-file contract.
     *
     * @return invalid names
     */
    @NotNull
    private static Stream<String> invalidFileNames() {
        return Stream.of(
                "",
                "a".repeat(CUnit.MAX_FILE_NAME_LENGTH + 1),
                "a/b.c",
                "..",
                ".hidden.c",
                "-x.c",
                "@args",
                "prog ram.c",
                "é.c",
                "NUL.c",
                "con",
                "Com1.txt",
                "LPT9.data");
    }
}
