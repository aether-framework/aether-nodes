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

package de.splatgames.aether.nodes.ide.navigation;

import de.splatgames.aether.nodes.ide.FileId;
import de.splatgames.aether.nodes.ide.FileRange;
import de.splatgames.aether.nodes.source.text.TextRange;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

/**
 * Verifies navigation-target containment, factories and hashes.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class NavigationTargetTest {

    @Test
    @DisplayName("creates equal full and focus ranges through the factory")
    void createsSimpleTarget() {
        final FileId file = new FileId(3);
        final TextRange range = TextRange.of(4, 6);
        final NavigationTarget target = NavigationTarget.of(file, range);

        assertThat(target.fullRange()).isSameAs(range);
        assertThat(target.focusRange()).isSameAs(range);
        assertThat(target.focus()).isEqualTo(new FileRange(file, range));
        assertThat(target.toString())
                .isEqualTo("NavigationTarget[file=3, full=[4, 6), focus=[4, 6)]");
    }

    @Test
    @DisplayName("accepts an empty focus at the full range end")
    void acceptsEmptyEndFocus() {
        final NavigationTarget target = new NavigationTarget(
                new FileId(1), TextRange.of(0, 5), TextRange.of(5, 5));

        assertThat(target.focusRange()).isEqualTo(TextRange.of(5, 5));
    }

    @Test
    @DisplayName("rejects a focus outside the full range")
    void rejectsOutsideFocus() {
        assertThatIllegalArgumentException().isThrownBy(() -> new NavigationTarget(
                        new FileId(1), TextRange.of(0, 5), TextRange.of(4, 6)))
                .withMessage("focus range [4, 6) is not inside full range [0, 5)");
    }

    @Test
    @DisplayName("rejects null components and factory arguments")
    void rejectsNulls() {
        final FileId file = new FileId(1);
        final TextRange range = TextRange.of(0, 1);

        assertThatNullPointerException().isThrownBy(() -> new NavigationTarget(null, range, range))
                .withMessage("file");
        assertThatNullPointerException().isThrownBy(() -> new NavigationTarget(file, null, range))
                .withMessage("fullRange");
        assertThatNullPointerException().isThrownBy(() -> new NavigationTarget(file, range, null))
                .withMessage("focusRange");
        assertThatNullPointerException().isThrownBy(() -> NavigationTarget.of(null, range)).withMessage("file");
        assertThatNullPointerException().isThrownBy(() -> NavigationTarget.of(file, null)).withMessage("range");
    }

    @Test
    @DisplayName("focus offsets remain well distributed in hashes")
    void hashesDistinctFocusOffsetsApart() {
        final Set<Integer> hashes = new HashSet<>();
        for (int index = 0; index < 1_000; index++) {
            hashes.add(new NavigationTarget(
                    new FileId(0), TextRange.of(0, 1_000), TextRange.of(index, index)).hashCode());
        }

        assertThat(hashes).hasSizeGreaterThanOrEqualTo(990);
    }
}
