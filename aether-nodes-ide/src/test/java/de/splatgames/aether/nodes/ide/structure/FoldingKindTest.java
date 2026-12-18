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

package de.splatgames.aether.nodes.ide.structure;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

/**
 * Verifies standard and custom folding kinds.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class FoldingKindTest {

    @Test
    @DisplayName("returns standard constants and value-equal custom kinds")
    void createsKinds() {
        assertThat(FoldingKind.of("comment")).isSameAs(FoldingKind.COMMENT);
        assertThat(FoldingKind.of("imports")).isSameAs(FoldingKind.IMPORTS);
        assertThat(FoldingKind.of("region")).isSameAs(FoldingKind.REGION);
        assertThat(FoldingKind.of("other")).isSameAs(FoldingKind.OTHER);
        assertThat(FoldingKind.of("section")).isEqualTo(FoldingKind.of("section"));
        assertThat(FoldingKind.of("section").isStandard()).isFalse();
        assertThat(FoldingKind.REGION.isStandard()).isTrue();
        assertThat(FoldingKind.REGION.hashCode()).isEqualTo(-934795532);
        assertThat(FoldingKind.REGION.toString()).isEqualTo("FoldingKind[region]");
    }

    @Test
    @DisplayName("rejects invalid category names")
    void rejectsInvalidNames() {
        assertThatNullPointerException().isThrownBy(() -> FoldingKind.of(null)).withMessage("name");
        for (final String invalid : List.of("", "1region", "with-dash", "a".repeat(65))) {
            assertThatIllegalArgumentException().isThrownBy(() -> FoldingKind.of(invalid));
        }
    }
}
