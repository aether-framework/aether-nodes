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

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies a method-reference provider integrates with an identity definition.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class QueryFunctionTest {

    /**
     * Method-reference definition can name its own constant from the provider body.
     */
    private static final QueryDef<Integer, Integer> DOUBLE = QueryDef.of("double", QueryFunctionTest::twice);

    @Test
    @DisplayName("method-reference provider computes through a definition constant")
    void methodReferenceProviderComputes() {
        assertThat(QueryEvaluator.create().get(DOUBLE, 21)).isEqualTo(42);
    }

    /**
     * Doubles one integer key.
     *
     * @param context the active context
     * @param value the integer key
     * @return twice the key
     */
    @NotNull
    private static Integer twice(@NotNull final QueryContext context, @NotNull final Integer value) {
        return value * 2;
    }
}
