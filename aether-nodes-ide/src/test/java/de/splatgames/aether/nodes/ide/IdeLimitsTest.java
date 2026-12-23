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

package de.splatgames.aether.nodes.ide;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

/**
 * Verifies finite IDE resource and verification limits.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class IdeLimitsTest {

    @Test
    @DisplayName("publishes stable literal defaults")
    void exposesDefaults() {
        final IdeLimits limits = IdeLimits.defaults();

        assertThat(limits.maxDocumentLength()).isEqualTo(16_777_216);
        assertThat(limits.relexVerification()).isZero();
        assertThat(limits.lineageResetThreshold()).isEqualTo(536_870_912);
        assertThat(limits.maxCompletionItems()).isEqualTo(500);
        assertThat(limits.maxRenameEdits()).isEqualTo(10_000);
        assertThat(limits.maxCodeActions()).isEqualTo(256);
        assertThat(limits.maxInlayHints()).isEqualTo(10_000);
        assertThat(limits.toString()).isEqualTo("IdeLimits[maxDocumentLength=16777216, relexVerification=0, "
                + "lineageResetThreshold=536870912, maxCompletionItems=500, maxRenameEdits=10000, "
                + "maxCodeActions=256, maxInlayHints=10000]");
    }

    @Test
    @DisplayName("accepts every documented boundary")
    void acceptsBoundaries() {
        final IdeLimits minimum = IdeLimits.defaults()
                .withMaxDocumentLength(0)
                .withRelexVerification(0)
                .withLineageResetThreshold(1)
                .withMaxCompletionItems(1)
                .withMaxRenameEdits(1)
                .withMaxCodeActions(1)
                .withMaxInlayHints(1);
        final IdeLimits maximum = minimum
                .withMaxDocumentLength(Integer.MAX_VALUE)
                .withRelexVerification(Integer.MAX_VALUE)
                .withLineageResetThreshold(1_073_741_824)
                .withMaxCompletionItems(Integer.MAX_VALUE)
                .withMaxRenameEdits(Integer.MAX_VALUE)
                .withMaxCodeActions(Integer.MAX_VALUE)
                .withMaxInlayHints(Integer.MAX_VALUE);

        assertThat(minimum.maxDocumentLength()).isZero();
        assertThat(minimum.lineageResetThreshold()).isEqualTo(1);
        assertThat(maximum.maxDocumentLength()).isEqualTo(Integer.MAX_VALUE);
        assertThat(maximum.relexVerification()).isEqualTo(Integer.MAX_VALUE);
        assertThat(maximum.lineageResetThreshold()).isEqualTo(1_073_741_824);
        assertThat(minimum.maxCompletionItems()).isEqualTo(1);
        assertThat(maximum.maxCompletionItems()).isEqualTo(Integer.MAX_VALUE);
        assertThat(minimum.maxRenameEdits()).isEqualTo(1);
        assertThat(maximum.maxRenameEdits()).isEqualTo(Integer.MAX_VALUE);
        assertThat(minimum.maxCodeActions()).isEqualTo(1);
        assertThat(maximum.maxCodeActions()).isEqualTo(Integer.MAX_VALUE);
        assertThat(minimum.maxInlayHints()).isEqualTo(1);
        assertThat(maximum.maxInlayHints()).isEqualTo(Integer.MAX_VALUE);
    }

    @Test
    @DisplayName("rejects values outside every documented boundary")
    void rejectsInvalidBounds() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> IdeLimits.defaults().withMaxDocumentLength(-1))
                .withMessage("maxDocumentLength must be non-negative: -1");
        assertThatIllegalArgumentException()
                .isThrownBy(() -> IdeLimits.defaults().withRelexVerification(-1))
                .withMessage("relexVerification must be non-negative: -1");
        assertThatIllegalArgumentException()
                .isThrownBy(() -> IdeLimits.defaults().withLineageResetThreshold(0))
                .withMessageContaining("lineageResetThreshold must be between 1 and 1073741824: 0");
        assertThatIllegalArgumentException()
                .isThrownBy(() -> IdeLimits.defaults().withLineageResetThreshold(1_073_741_825))
                .withMessageContaining("lineageResetThreshold must be between 1 and 1073741824: 1073741825");
        assertThatIllegalArgumentException()
                .isThrownBy(() -> IdeLimits.defaults().withMaxCompletionItems(0))
                .withMessage("maxCompletionItems must be positive: 0");
        assertThatIllegalArgumentException()
                .isThrownBy(() -> IdeLimits.defaults().withMaxRenameEdits(0))
                .withMessage("maxRenameEdits must be positive: 0");
        assertThatIllegalArgumentException()
                .isThrownBy(() -> IdeLimits.defaults().withMaxCodeActions(0))
                .withMessage("maxCodeActions must be positive: 0");
        assertThatIllegalArgumentException()
                .isThrownBy(() -> IdeLimits.defaults().withMaxInlayHints(0))
                .withMessage("maxInlayHints must be positive: 0");
    }

    @Test
    @DisplayName("compares and hashes all limit components")
    void comparesValues() {
        final IdeLimits first = IdeLimits.defaults().withMaxDocumentLength(17).withRelexVerification(3)
                .withLineageResetThreshold(9).withMaxCompletionItems(5).withMaxRenameEdits(7)
                .withMaxCodeActions(2).withMaxInlayHints(4);
        final IdeLimits equal = IdeLimits.defaults().withMaxInlayHints(4).withMaxCodeActions(2)
                .withMaxRenameEdits(7).withMaxCompletionItems(5).withLineageResetThreshold(9)
                .withRelexVerification(3).withMaxDocumentLength(17);

        assertThat(first).isEqualTo(equal).hasSameHashCodeAs(equal);
        assertThat(first).isNotEqualTo(first.withRelexVerification(4)).isNotEqualTo(first.withMaxCompletionItems(6))
                .isNotEqualTo(first.withMaxRenameEdits(6)).isNotEqualTo(first.withMaxCodeActions(3))
                .isNotEqualTo(first.withMaxInlayHints(3));
        assertThat(first.withMaxCompletionItems(6).hashCode()).isNotEqualTo(first.hashCode());
    }
}
