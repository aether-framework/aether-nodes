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

package de.splatgames.aether.nodes.driver.build;

import de.splatgames.aether.nodes.driver.input.UnitId;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies stable rebuild-reason values and wire spellings.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class RebuildReasonTest {

    @Test
    @DisplayName("all rebuild reasons have their exact kebab-case wire forms")
    void wireFormsAreKebabCase() {
        assertAll(
                () -> assertThat(new RebuildReason.NoEntry().toWire()).isEqualTo("no-entry"),
                () -> assertThat(new RebuildReason.SourceChanged().toWire()).isEqualTo("source-changed"),
                () -> assertThat(new RebuildReason.OptionChanged("--werror").toWire())
                        .isEqualTo("option-changed:--werror"),
                () -> assertThat(new RebuildReason.CompilerChanged().toWire()).isEqualTo("compiler-changed"),
                () -> assertThat(new RebuildReason.DependencyInterfaceChanged(UnitId.parse("src:b.calc")).toWire())
                        .isEqualTo("dependency-interface-changed:src:b.calc"),
                () -> assertThat(new RebuildReason.InputFileChanged("include/common.calc").toWire())
                        .isEqualTo("input-file-changed:include/common.calc"),
                () -> assertThat(new RebuildReason.EnvironmentChanged("LANG").toWire())
                        .isEqualTo("environment-changed:LANG"),
                () -> assertThat(new RebuildReason.OutputMissing("main.class").toWire())
                        .isEqualTo("output-missing:main.class"),
                () -> assertThat(new RebuildReason.CacheCorrupt("missing blob 00").toWire())
                        .isEqualTo("cache-corrupt:missing blob 00"),
                () -> assertThat(new RebuildReason.Forced().toWire()).isEqualTo("forced"),
                () -> assertThat(new RebuildReason.PreviousFailure().toWire()).isEqualTo("previous-failure"),
                () -> assertThat(new RebuildReason.CacheDisabled().toWire()).isEqualTo("cache-disabled"));
    }

    @Test
    @DisplayName("text-bearing rebuild reasons reject empty components")
    void rejectsEmptyText() {
        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new RebuildReason.OptionChanged(""))
                        .withMessage("option must not be empty"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new RebuildReason.InputFileChanged(""))
                        .withMessage("path must not be empty"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new RebuildReason.EnvironmentChanged(""))
                        .withMessage("variable must not be empty"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new RebuildReason.OutputMissing(""))
                        .withMessage("path must not be empty"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new RebuildReason.CacheCorrupt(""))
                        .withMessage("detail must not be empty"));
    }

    @Test
    @DisplayName("component-bearing rebuild reasons reject null")
    void rejectsNull() {
        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new RebuildReason.OptionChanged(null))
                        .withMessage("option"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new RebuildReason.DependencyInterfaceChanged(null))
                        .withMessage("dependency"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new RebuildReason.InputFileChanged(null))
                        .withMessage("path"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new RebuildReason.EnvironmentChanged(null))
                        .withMessage("variable"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new RebuildReason.OutputMissing(null))
                        .withMessage("path"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new RebuildReason.CacheCorrupt(null))
                        .withMessage("detail"));
    }

    @Test
    @DisplayName("rebuild reasons compare structurally")
    void valuesCompareStructurally() {
        final RebuildReason.OptionChanged first = new RebuildReason.OptionChanged("--werror");
        final RebuildReason.OptionChanged equal = new RebuildReason.OptionChanged("--werror");
        final RebuildReason.OptionChanged different = new RebuildReason.OptionChanged("--jobs");
        assertAll(
                () -> assertThat(first).isEqualTo(equal),
                () -> assertThat(first.hashCode()).isEqualTo(equal.hashCode()),
                () -> assertThat(first).isNotEqualTo(different),
                () -> assertThat(first.hashCode()).isNotEqualTo(different.hashCode()));
    }
}
