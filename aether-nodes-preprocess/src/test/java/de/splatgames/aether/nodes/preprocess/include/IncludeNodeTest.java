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

package de.splatgames.aether.nodes.preprocess.include;

import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies include-node identity equality, deterministic hashing, and bounded summaries.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class IncludeNodeTest {

    /**
     * Shared canonical resource for deterministic fixtures.
     */
    private static final ResourceId RESOURCE = ResourceId.parse("mem:/a.conf");

    @Test
    @DisplayName("source unit identity remains part of equality while hashes use stable unit indices")
    void hashesByStableUnitIndex() {
        final SourceUnit firstUnit = SourceMap.create().addRoot(SourceText.of("a.conf", "x"), RESOURCE);
        final SourceUnit secondUnit = SourceMap.create().addRoot(SourceText.of("a.conf", "x"), RESOURCE);
        final IncludeNode<String> first = new IncludeNode<>(RESOURCE, firstUnit, "value");
        final IncludeNode<String> second = new IncludeNode<>(RESOURCE, secondUnit, "value");

        assertAll(
                () -> assertThat(first).isNotEqualTo(second),
                () -> assertThat(first.hashCode()).isEqualTo(second.hashCode()),
                () -> assertThat(first.hashCode()).isEqualTo(554_779_627));
    }

    @Test
    @DisplayName("summary contains only resource and unit and omits arbitrary user data")
    void hasBoundedSummary() {
        final SourceUnit unit = SourceMap.create().addRoot(SourceText.of("a.conf", "x"), RESOURCE);
        final IncludeNode<String> node = new IncludeNode<>(RESOURCE, unit, "secret-value".repeat(100));

        assertThat(node.toString())
                .isEqualTo("IncludeNode[mem:/a.conf, #0]")
                .doesNotContain("secret-value");
    }

    @Test
    @DisplayName("all node components reject null")
    @SuppressWarnings("NullArgumentForNonNullParameter")
    void rejectsNullComponents() {
        final SourceUnit unit = SourceMap.create().addRoot(SourceText.of("a.conf", "x"), RESOURCE);
        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new IncludeNode<>(null, unit, "value"))
                        .withMessage("resource"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new IncludeNode<>(RESOURCE, null, "value"))
                        .withMessage("unit"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new IncludeNode<>(RESOURCE, unit, null))
                        .withMessage("value"));
    }
}
