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

package de.splatgames.aether.nodes.pipeline.query;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies query-frame value semantics and useful hashing.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class QueryFrameTest {

    @Test
    @DisplayName("frames compare definitions by identity and keys structurally")
    void equalityUsesDefinitionIdentity() {
        final QueryDef<Integer, Integer> first = QueryDef.of("q", (context, key) -> key);
        final QueryDef<Integer, Integer> second = QueryDef.of("q", (context, key) -> key);
        final QueryFrame left = new QueryFrame(first, 1, "q(1)");
        final QueryFrame equal = new QueryFrame(first, 1, "q(1)");
        final QueryFrame different = new QueryFrame(second, 1, "q(1)");

        assertAll(
                () -> assertThat(left).isEqualTo(equal),
                () -> assertThat(left).isNotEqualTo(different),
                () -> assertThat(left.toString()).isEqualTo("q(1)"));
    }

    @Test
    @DisplayName("frame hashes distinguish one thousand keys sharing a definition and description")
    void hashesDistinguishKeys() {
        final QueryDef<Integer, Integer> definition = QueryDef.of("q", (context, key) -> key);
        final Set<Integer> hashes = new HashSet<>();
        for (int key = 0; key < 1_000; key++) {
            hashes.add(new QueryFrame(definition, key, "same").hashCode());
        }

        assertThat(hashes).hasSize(1_000);
    }

    @Test
    @DisplayName("frame constructor rejects every null component")
    void rejectsNullComponents() {
        final QueryDef<Integer, Integer> definition = QueryDef.of("q", (context, key) -> key);
        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new QueryFrame(null, 1, "q(1)"))
                        .withMessage("query"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new QueryFrame(definition, null, "q(1)"))
                        .withMessage("key"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new QueryFrame(definition, 1, null))
                        .withMessage("description"));
    }
}
