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

package de.splatgames.aether.nodes.ir.structure;

import de.splatgames.aether.nodes.ir.cfg.ValueId;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

/**
 * Verifies flat local move values.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class MoveTest {

    @Test
    @DisplayName("move components reject null")
    void rejectsNullComponents() {
        assertThatNullPointerException()
                .isThrownBy(() -> new Move(null, new ValueId(0)))
                .withMessage("target");
        assertThatNullPointerException()
                .isThrownBy(() -> new Move(new ValueId(0), null))
                .withMessage("source");
    }

    @Test
    @DisplayName("record equality and text include both local identifiers")
    void retainsBothComponents() {
        final Move move = new Move(new ValueId(3), new ValueId(8));
        assertThat(move)
                .isEqualTo(new Move(new ValueId(3), new ValueId(8)))
                .isNotEqualTo(new Move(new ValueId(8), new ValueId(3)));
        assertThat(move.toString()).contains("%3", "%8");
    }
}
