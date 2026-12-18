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

package de.splatgames.aether.nodes.runtime.frame;

import java.lang.reflect.Array;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies mutable cell values and bounded rendering.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class CellTest {

    @Test
    @DisplayName("a cell stores and replaces nullable references")
    void storesNullableValues() {
        final Object initial = new Object();
        final Cell cell = new Cell(initial);

        assertThat(cell.get()).isSameAs(initial);
        cell.set("next");
        assertThat(cell.get()).isEqualTo("next");
        cell.set(null);
        assertThat(cell.get()).isNull();
    }

    @Test
    @DisplayName("cell rendering names only the held class and cannot recurse through itself")
    void rendersBoundedly() {
        final Cell cell = new Cell(null);

        assertThat(cell.toString()).isEqualTo("Cell[null]");
        cell.set("value");
        assertThat(cell.toString()).isEqualTo("Cell[String]");
        cell.set(cell);

        assertAll(
                () -> assertThat(cell.get()).isSameAs(cell),
                () -> assertThat(cell.toString()).isEqualTo("Cell[Cell]"));
    }

    @Test
    @DisplayName("cell rendering uses stable labels for hidden and anonymous classes")
    void rendersStableLabelsForNonNamedClasses() {
        final Runnable hidden = () -> {
        };
        final Runnable anonymous = new Runnable() {
            /* Does nothing. */
            @Override
            public void run() {
            }
        };

        final Object hiddenArray = Array.newInstance(hidden.getClass(), 1);

        assertAll(
                () -> assertThat(new Cell(hidden)).hasToString("Cell[hidden]"),
                () -> assertThat(new Cell(anonymous)).hasToString("Cell[anonymous]"),
                () -> assertThat(new Cell(hiddenArray)).hasToString("Cell[hidden[]]"));
    }
}
