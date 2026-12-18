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

package de.splatgames.aether.nodes.wasm.internal;

import com.code_intelligence.jazzer.junit.FuzzTest;
import de.splatgames.aether.nodes.wasm.WasmCodes;
import de.splatgames.aether.nodes.wasm.feature.WasmFeatures;
import de.splatgames.aether.nodes.wasm.debug.IndirectNameMap;
import de.splatgames.aether.nodes.wasm.debug.NameMap;
import de.splatgames.aether.nodes.wasm.debug.NameSection;
import de.splatgames.aether.nodes.wasm.decode.DecodeResult;
import de.splatgames.aether.nodes.wasm.decode.WasmReader;
import de.splatgames.aether.nodes.wasm.testing.UncheckedModuleWriter;
import org.jetbrains.annotations.NotNull;

import java.util.Map;
import java.util.TreeMap;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Fuzzes name-section writing against the guarded decoder.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class NameSectionWriterFuzzTest {

    @FuzzTest
    void writeReadRoundTrips(@NotNull final byte[] data) {
        final NameSection names = model(data);
        final byte[] payload = NameSectionWriter.payload(names);
        final byte[] custom = UncheckedModuleWriter.fragment().name("name").raw(payload).toBytes();
        final byte[] module = UncheckedModuleWriter.create().section(0, custom).toBytes();
        final DecodeResult result = WasmReader.read(module, WasmFeatures.wasm3());

        assertThat(result.moduleOrThrow().names()).isEqualTo(names);
        assertThat(result.problems())
                .noneMatch(problem -> problem.code().equals(WasmCodes.NAME_SECTION_IGNORED));
    }

    /**
     * Derives a small sorted model using only valid Unicode scalar values.
     *
     * @param data arbitrary fuzzer bytes
     * @return bounded immutable model
     */
    @NotNull
    private static NameSection model(@NotNull final byte[] data) {
        final NameSection.Builder result = NameSection.builder();
        if (data.length == 0) {
            return result.build();
        }
        if ((data[0] & 1) != 0) {
            result.moduleName(name(data[0], data.length));
        }
        if ((data[0] & 2) == 0) {
            return result.build();
        }
        final TreeMap<Long, String> sorted = new TreeMap<>();
        final int count = Math.min(8, Math.max(1, (data.length + 3) / 5));
        for (int position = 0; position < count; position++) {
            final int base = 1 + position * 5;
            long index = 0;
            for (int part = 0; part < 4; part++) {
                final int source = base + part;
                index = index << 8 | (source < data.length ? data[source] & 0xFFL : 0L);
            }
            final int nameSource = Math.min(base + 4, data.length - 1);
            sorted.putIfAbsent(index, name(data[nameSource], position));
        }
        final NameMap.Builder direct = NameMap.builder();
        for (final Map.Entry<Long, String> entry : sorted.entrySet()) {
            direct.add(entry.getKey(), entry.getValue());
        }
        final NameMap names = direct.build();
        final long outerIndex = sorted.lastKey();
        final IndirectNameMap indirect = IndirectNameMap.builder().add(outerIndex, names).build();
        return result
                .functionNames(names)
                .localNames(indirect)
                .labelNames(indirect)
                .typeNames(names)
                .tableNames(names)
                .memoryNames(names)
                .globalNames(names)
                .elementNames(names)
                .dataNames(names)
                .fieldNames(indirect)
                .tagNames(names)
                .build();
    }

    /**
     * Converts one byte to a short valid name containing BMP or astral text.
     *
     * @param value source byte
     * @param ordinal disambiguating position
     * @return valid Unicode name
     */
    @NotNull
    private static String name(final byte value, final int ordinal) {
        final int unsigned = value & 0xFF;
        final int codePoint = (unsigned & 1) == 0 ? 'a' + unsigned % 26 : 0x1F600 + unsigned % 64;
        return new String(Character.toChars(codePoint)) + ordinal;
    }
}
