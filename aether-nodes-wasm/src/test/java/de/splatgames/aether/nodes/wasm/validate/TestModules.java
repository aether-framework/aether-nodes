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

package de.splatgames.aether.nodes.wasm.validate;

import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.wasm.feature.WasmFeatures;
import de.splatgames.aether.nodes.wasm.decode.DecodeResult;
import de.splatgames.aether.nodes.wasm.decode.WasmProblem;
import de.splatgames.aether.nodes.wasm.decode.WasmReader;
import org.jetbrains.annotations.NotNull;

import java.io.ByteArrayOutputStream;
import java.util.HexFormat;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Builds compact hand-written binary modules for validator tests.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class TestModules {

    /**
     * Standard WebAssembly 1 binary header.
     */
    private static final byte @NotNull [] HEADER = HexFormat.of().parseHex("0061736d01000000");

    /**
     * Prevents construction of the stateless test helper.
     */
    private TestModules() {
    }

    /**
     * Concatenates a standard header and complete encoded sections.
     *
     * @param sections complete section encodings
     * @return fresh complete module bytes
     * @throws NullPointerException if {@code sections} or an element is {@code null}
     */
    static byte @NotNull [] module(@NotNull final byte @NotNull []... sections) {
        final ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        bytes.writeBytes(HEADER);
        for (final byte[] section : sections) {
            bytes.writeBytes(section);
        }
        return bytes.toByteArray();
    }

    /**
     * Encodes one section from a hexadecimal payload.
     *
     * @param id standard section id
     * @param hex lowercase or uppercase hexadecimal payload
     * @return fresh complete section bytes
     */
    static byte @NotNull [] section(final int id, @NotNull final String hex) {
        return section(id, HexFormat.of().parseHex(hex));
    }

    /**
     * Encodes a one-body code section from local declarations and body instructions.
     *
     * @param localsHex local-declaration vector including its group count
     * @param bodyHex instructions without the final {@code end}
     * @return fresh complete code section
     */
    static byte @NotNull [] code(@NotNull final String localsHex, @NotNull final String bodyHex) {
        final byte[] locals = HexFormat.of().parseHex(localsHex);
        final byte[] instructions = HexFormat.of().parseHex(bodyHex);
        final ByteArrayOutputStream body = new ByteArrayOutputStream();
        body.writeBytes(locals);
        body.writeBytes(instructions);
        body.write(0x0B);

        final ByteArrayOutputStream payload = new ByteArrayOutputStream();
        writeU32(payload, 1);
        writeU32(payload, body.size());
        payload.writeBytes(body.toByteArray());
        return section(10, payload.toByteArray());
    }

    /**
     * Decodes and validates one module with the WebAssembly 3.0 profile.
     *
     * @param bytes complete module bytes
     * @return immutable validation problems
     */
    static @NotNull List<WasmProblem> validate(@NotNull final byte @NotNull [] bytes) {
        final DecodeResult decoded = WasmReader.read(bytes, WasmFeatures.wasm3());
        assertThat(decoded.isSuccess()).as("decoder problems: %s", decoded.problems()).isTrue();
        return WasmValidator.validate(decoded.moduleOrThrow(), WasmFeatures.wasm3());
    }

    /**
     * Keeps error-severity problems from one validation result.
     *
     * @param problems complete problem list
     * @return immutable error-only list
     */
    static @NotNull List<WasmProblem> errors(@NotNull final List<WasmProblem> problems) {
        return problems.stream()
                .filter(problem -> problem.severity() == Severity.ERROR)
                .toList();
    }

    /**
     * Encodes one complete section around raw payload bytes.
     *
     * @param id standard section id
     * @param payload raw section payload
     * @return fresh complete section bytes
     */
    // UncheckedModuleWriter is the published form of this helper; section-framing changes are made in both.
    static byte @NotNull [] section(final int id, @NotNull final byte @NotNull [] payload) {
        final ByteArrayOutputStream section = new ByteArrayOutputStream();
        section.write(id);
        writeU32(section, payload.length);
        section.writeBytes(payload);
        return section.toByteArray();
    }

    /**
     * Writes one non-negative unsigned 32-bit integer in minimal LEB128 form.
     *
     * @param bytes destination bytes
     * @param value non-negative unsigned value
     */
    static void writeU32(@NotNull final ByteArrayOutputStream bytes, final long value) {
        long remaining = value;
        do {
            int next = (int) (remaining & 0x7F);
            remaining >>>= 7;
            if (remaining != 0) {
                next |= 0x80;
            }
            bytes.write(next);
        } while (remaining != 0);
    }
}
