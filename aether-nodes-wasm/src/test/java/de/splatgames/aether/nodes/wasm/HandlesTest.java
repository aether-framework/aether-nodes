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

package de.splatgames.aether.nodes.wasm;

import de.splatgames.aether.nodes.wasm.handle.DataHandle;
import de.splatgames.aether.nodes.wasm.handle.ElemHandle;
import de.splatgames.aether.nodes.wasm.handle.FuncHandle;
import de.splatgames.aether.nodes.wasm.handle.GlobalHandle;
import de.splatgames.aether.nodes.wasm.handle.MemoryHandle;
import de.splatgames.aether.nodes.wasm.handle.TableHandle;
import de.splatgames.aether.nodes.wasm.handle.TagHandle;
import de.splatgames.aether.nodes.wasm.handle.TypeHandle;
import de.splatgames.aether.nodes.wasm.type.FuncType;
import de.splatgames.aether.nodes.wasm.type.GlobalType;
import de.splatgames.aether.nodes.wasm.type.Limits;
import de.splatgames.aether.nodes.wasm.type.MemoryType;
import de.splatgames.aether.nodes.wasm.type.Mutability;
import de.splatgames.aether.nodes.wasm.type.NumType;
import de.splatgames.aether.nodes.wasm.type.RefType;
import de.splatgames.aether.nodes.wasm.type.TableType;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies the shared identity, deterministic hash and bounded-text pattern of all eight handle kinds.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class HandlesTest {

    /**
     * Shared empty function type for function and exception-tag handles.
     */
    private static final FuncType FUNCTION = FuncType.empty();

    /**
     * Shared global type for global handles.
     */
    private static final GlobalType GLOBAL = new GlobalType(NumType.I32, Mutability.CONST);

    /**
     * Shared memory type for memory handles.
     */
    private static final MemoryType MEMORY = new MemoryType(Limits.of(1));

    /**
     * Shared table type for table handles.
     */
    private static final TableType TABLE = new TableType(RefType.FUNCREF, Limits.of(1));

    @Test
    @DisplayName("all handle kinds expose their names, types and text forms")
    void exposesAccessorsAndText() {
        final FuncHandle function = new FuncHandle(0, 0, "add", FUNCTION);
        final TypeHandle type = new TypeHandle(0, 1, "point");
        final GlobalHandle global = new GlobalHandle(0, 2, "g", GLOBAL);
        final MemoryHandle memory = new MemoryHandle(0, 3, "m", MEMORY);
        final TableHandle table = new TableHandle(0, 4, "t", TABLE);
        final TagHandle tag = new TagHandle(0, 5, "e", FUNCTION);
        final DataHandle data = new DataHandle(0, 6, "d");
        final ElemHandle element = new ElemHandle(0, 7, "e");

        assertAll(
                () -> assertThat(function.debugName()).isEqualTo("add"),
                () -> assertThat(function.type()).isSameAs(FUNCTION),
                () -> assertThat(function.toString()).isEqualTo("func $add"),
                () -> assertThat(type.debugName()).isEqualTo("point"),
                () -> assertThat(type.toString()).isEqualTo("type $point"),
                () -> assertThat(global.type()).isSameAs(GLOBAL),
                () -> assertThat(global.toString()).isEqualTo("global $g"),
                () -> assertThat(memory.type()).isSameAs(MEMORY),
                () -> assertThat(memory.toString()).isEqualTo("memory $m"),
                () -> assertThat(table.type()).isSameAs(TABLE),
                () -> assertThat(table.toString()).isEqualTo("table $t"),
                () -> assertThat(tag.type()).isSameAs(FUNCTION),
                () -> assertThat(tag.toString()).isEqualTo("tag $e"),
                () -> assertThat(data.toString()).isEqualTo("data $d"),
                () -> assertThat(element.toString()).isEqualTo("elem $e"));
    }

    @Test
    @DisplayName("debug text is escaped and truncated through the shared renderer")
    void rendersNamesBoundedly() {
        final TypeHandle handle = new TypeHandle(0, 0, "a\nb" + "x".repeat(100));

        assertThat(handle.toString()).startsWith("type $a\\u{000A}b").endsWith("...");
    }

    @Test
    @DisplayName("handles compare by identity even when names, serials and types match")
    void comparesByIdentity() {
        final FuncHandle first = new FuncHandle(0, 7, "same", FUNCTION);
        final FuncHandle second = new FuncHandle(0, 7, "same", FUNCTION);

        assertAll(
                () -> assertThat(first).isNotEqualTo(second),
                () -> assertThat(first).isNotEqualTo(null).isNotEqualTo("same"));
    }

    @Test
    @DisplayName("serial hashes are exact and distinct for one thousand handles")
    void hashesSerialsDeterministicallyAndApart() {
        final Set<Integer> hashes = new HashSet<>();
        for (int serial = 0; serial < 1_000; serial++) {
            hashes.add(new TypeHandle(0, serial, "same").hashCode());
        }

        assertAll(
                () -> assertThat(new TypeHandle(0, 0, "x").hashCode()).isZero(),
                () -> assertThat(new TypeHandle(0, 1, "x").hashCode()).isEqualTo(-1_640_531_527),
                () -> assertThat(new TypeHandle(0, 2, "x").hashCode()).isEqualTo(1_013_904_242),
                () -> assertThat(hashes).hasSize(1_000));
    }

    @Test
    @DisplayName("matching serials remain distinct across one thousand builders")
    void hashesMatchingSerialsAcrossBuilders() {
        final Set<Integer> hashes = new HashSet<>();
        for (long builderId = 0; builderId < 1_000; builderId++) {
            hashes.add(new TypeHandle(builderId, 0, "same").hashCode());
        }

        assertThat(hashes).hasSize(1_000);
    }

    @Test
    @DisplayName("all handle kinds spread matching serials across builder identifiers")
    void hashesAcrossBuildersForEveryHandleKind() {
        assertAll(
                () -> assertThat(new FuncHandle(0, 0, "f", FUNCTION).hashCode()).isZero(),
                () -> assertThat(new FuncHandle(1, 0, "f", FUNCTION).hashCode()).isEqualTo(31),
                () -> assertThat(new TypeHandle(0, 0, "t").hashCode()).isZero(),
                () -> assertThat(new TypeHandle(1, 0, "t").hashCode()).isEqualTo(31),
                () -> assertThat(new GlobalHandle(0, 0, "g", GLOBAL).hashCode()).isZero(),
                () -> assertThat(new GlobalHandle(1, 0, "g", GLOBAL).hashCode()).isEqualTo(31),
                () -> assertThat(new MemoryHandle(0, 0, "m", MEMORY).hashCode()).isZero(),
                () -> assertThat(new MemoryHandle(1, 0, "m", MEMORY).hashCode()).isEqualTo(31),
                () -> assertThat(new TableHandle(0, 0, "t", TABLE).hashCode()).isZero(),
                () -> assertThat(new TableHandle(1, 0, "t", TABLE).hashCode()).isEqualTo(31),
                () -> assertThat(new TagHandle(0, 0, "e", FUNCTION).hashCode()).isZero(),
                () -> assertThat(new TagHandle(1, 0, "e", FUNCTION).hashCode()).isEqualTo(31),
                () -> assertThat(new DataHandle(0, 0, "d").hashCode()).isZero(),
                () -> assertThat(new DataHandle(1, 0, "d").hashCode()).isEqualTo(31),
                () -> assertThat(new ElemHandle(0, 0, "e").hashCode()).isZero(),
                () -> assertThat(new ElemHandle(1, 0, "e").hashCode()).isEqualTo(31));
    }

    @Test
    @DisplayName("serial accessors retain the cross-kind builder values")
    void exposesBuilderSerialsInternally() {
        assertAll(
                () -> assertThat(new FuncHandle(0, 1, "f", FUNCTION).serial()).isEqualTo(1),
                () -> assertThat(new TypeHandle(0, 2, "t").serial()).isEqualTo(2),
                () -> assertThat(new GlobalHandle(0, 3, "g", GLOBAL).serial()).isEqualTo(3),
                () -> assertThat(new MemoryHandle(0, 4, "m", MEMORY).serial()).isEqualTo(4),
                () -> assertThat(new TableHandle(0, 5, "t", TABLE).serial()).isEqualTo(5),
                () -> assertThat(new TagHandle(0, 6, "e", FUNCTION).serial()).isEqualTo(6),
                () -> assertThat(new DataHandle(0, 7, "d").serial()).isEqualTo(7),
                () -> assertThat(new ElemHandle(0, 8, "e").serial()).isEqualTo(8));
    }

    @Test
    @DisplayName("all handle constructors reject null reference arguments")
    @SuppressWarnings("NullAway")
    void rejectsNulls() {
        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new FuncHandle(0, 0, null, FUNCTION))
                        .withMessage("debugName"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new FuncHandle(0, 0, "f", null))
                        .withMessage("type"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new TypeHandle(0, 0, null))
                        .withMessage("debugName"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new GlobalHandle(0, 0, null, GLOBAL))
                        .withMessage("debugName"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new GlobalHandle(0, 0, "g", null))
                        .withMessage("type"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new MemoryHandle(0, 0, null, MEMORY))
                        .withMessage("debugName"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new MemoryHandle(0, 0, "m", null))
                        .withMessage("type"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new TableHandle(0, 0, null, TABLE))
                        .withMessage("debugName"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new TableHandle(0, 0, "t", null))
                        .withMessage("type"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new TagHandle(0, 0, null, FUNCTION))
                        .withMessage("debugName"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new TagHandle(0, 0, "e", null))
                        .withMessage("type"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new DataHandle(0, 0, null))
                        .withMessage("debugName"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new ElemHandle(0, 0, null))
                        .withMessage("debugName"));
    }
}
