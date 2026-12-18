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

package de.splatgames.aether.nodes.wasm.text;

import de.splatgames.aether.nodes.wasm.feature.WasmFeatures;
import de.splatgames.aether.nodes.wasm.decode.module.DecodedModule;
import de.splatgames.aether.nodes.wasm.decode.WasmReader;
import de.splatgames.aether.nodes.wasm.testing.UncheckedModuleWriter;
import org.jetbrains.annotations.NotNull;

import java.io.IOException;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Builds empty-field modules that each require more than one printer cancellation poll.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class WatPrinterFieldCancellationFixtures {

    /**
     * Number of empty fields required to cross the printer poll interval.
     */
    private static final int FIELD_COUNT = 65_536;

    /**
     * Prevents construction of the test fixture namespace.
     */
    private WatPrinterFieldCancellationFixtures() {
        throw new AssertionError("no instances");
    }

    /**
     * Prints one large field-only module and verifies that its work reaches a second cancellation poll.
     *
     * @param module decoded field-only module
     * @throws IOException if the string destination rejects text
     */
    static void assertPollsBeyondEntry(@NotNull final DecodedModule module) throws IOException {
        final AtomicInteger polls = new AtomicInteger();
        WatPrinter.print(module, WatOptions.defaults(), new StringBuilder(), () -> {
            polls.incrementAndGet();
            return false;
        });
        assertThat(polls).hasValueGreaterThanOrEqualTo(2);
    }

    /**
     * Builds a type section made solely of empty recursion groups.
     *
     * @return successful decoded fixture
     */
    @NotNull
    static DecodedModule emptyRecursionGroups() {
        final UncheckedModuleWriter payload = UncheckedModuleWriter.fragment().u32(FIELD_COUNT);
        for (int index = 0; index < FIELD_COUNT; index++) {
            payload.u8(0x4E).u8(0);
        }
        return decode(UncheckedModuleWriter.create().section(1, payload.toBytes()).toBytes());
    }

    /**
     * Builds a section made solely of empty passive index-form element segments.
     *
     * @return successful decoded fixture
     */
    @NotNull
    static DecodedModule emptyElementSegments() {
        final UncheckedModuleWriter payload = UncheckedModuleWriter.fragment().u32(FIELD_COUNT);
        for (int index = 0; index < FIELD_COUNT; index++) {
            payload.u8(1).u8(0).u8(0);
        }
        return decode(UncheckedModuleWriter.create().section(9, payload.toBytes()).toBytes());
    }

    /**
     * Builds a section made solely of empty passive data segments.
     *
     * @return successful decoded fixture
     */
    @NotNull
    static DecodedModule emptyDataSegments() {
        final UncheckedModuleWriter payload = UncheckedModuleWriter.fragment().u32(FIELD_COUNT);
        for (int index = 0; index < FIELD_COUNT; index++) {
            payload.u8(1).u8(0);
        }
        return decode(UncheckedModuleWriter.create().section(11, payload.toBytes()).toBytes());
    }

    /**
     * Builds a module containing empty-name, empty-payload custom sections.
     *
     * @return successful decoded fixture
     */
    @NotNull
    static DecodedModule emptyCustomSections() {
        final UncheckedModuleWriter module = UncheckedModuleWriter.create();
        for (int index = 0; index < FIELD_COUNT; index++) {
            module.section(0, new byte[]{0});
        }
        return decode(module.toBytes());
    }

    /**
     * Decodes one complete binary with the full feature set.
     *
     * @param bytes complete module bytes
     * @return successful decoded fixture
     */
    @NotNull
    private static DecodedModule decode(@NotNull final byte[] bytes) {
        return WasmReader.read(bytes, WasmFeatures.wasm3()).moduleOrThrow();
    }
}
