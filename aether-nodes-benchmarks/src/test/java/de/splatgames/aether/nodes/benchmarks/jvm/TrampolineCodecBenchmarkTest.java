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

package de.splatgames.aether.nodes.benchmarks.jvm;

import de.splatgames.aether.nodes.benchmarks.jvm.TrampolineCodecBenchmark.Packet;
import de.splatgames.aether.nodes.benchmarks.jvm.TrampolineCodecBenchmark.PacketDecoder;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.io.IOException;
import java.io.InputStream;
import java.lang.classfile.ClassFile;
import java.lang.classfile.MethodModel;
import java.lang.classfile.instruction.InvokeInstruction;
import java.util.List;
import java.util.Objects;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies literal semantic results for every trampoline codec benchmark shape.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class TrampolineCodecBenchmarkTest {

    @Test
    @DisplayName("the implementation benchmark reuses its trial method-handle tree")
    void implementationReusesTrialTree() throws IOException {
        final MethodModel implement = ClassFile.of().parse(benchmarkClassBytes()).methods().stream()
                .filter(method -> method.methodName().equalsString("implement"))
                .findFirst()
                .orElseThrow(() -> new IllegalStateException("missing implementation benchmark"));
        final List<String> invokedNames = implement.code().orElseThrow().elementList().stream()
                .filter(InvokeInstruction.class::isInstance)
                .map(InvokeInstruction.class::cast)
                .map(instruction -> instruction.name().stringValue())
                .toList();

        assertThat(invokedNames).contains("requireTree").doesNotContain("tree");
    }

    @Test
    @Timeout(60)
    @DisplayName("every codec benchmark shape decodes the literal packet")
    void everyShapeDecodesTheLiteralPacket() throws Throwable {
        final TrampolineCodecBenchmark benchmark = new TrampolineCodecBenchmark();
        final TrampolineCodecBenchmark.CodecState state = new TrampolineCodecBenchmark.CodecState();
        state.setUp();
        final Packet expected = new Packet(
                16_909_060,
                (short) 1_286,
                506_664_896_818_842_894L,
                -1,
                1.5,
                5,
                19);
        final PacketDecoder implemented = benchmark.implement(state);
        final byte[] bytes = {
                0x01, 0x02, 0x03, 0x04,
                0x05, 0x06,
                0x07, 0x08, 0x09, 0x0A, 0x0B, 0x0C, 0x0D, 0x0E,
                (byte) 0xFF, (byte) 0xFF, (byte) 0xFF, (byte) 0xFF,
                0x3F, (byte) 0xF8, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00,
                (byte) 0xB3
        };

        assertAll(
                () -> assertThat(benchmark.handwritten(state)).isEqualTo(expected),
                () -> assertThat(benchmark.staticFinalRoot(state)).isEqualTo(expected),
                () -> assertThat(benchmark.fieldRoot(state)).isEqualTo(expected),
                () -> assertThat(benchmark.trampoline(state)).isEqualTo(expected),
                () -> assertThat(benchmark.hiddenClass(state)).isEqualTo(expected),
                () -> assertThat(implemented.decode(bytes, 0)).isEqualTo(expected));
    }

    /**
     * Reads the benchmark class bytes that distinguish a trial-field access from a new tree construction.
     *
     * @return complete benchmark class file
     * @throws IOException if the compiled class cannot be read
     */
    @NotNull
    private static byte[] benchmarkClassBytes() throws IOException {
        try (InputStream input = Objects.requireNonNull(
                TrampolineCodecBenchmark.class.getResourceAsStream("TrampolineCodecBenchmark.class"),
                "benchmark class bytes are unavailable")) {
            return input.readAllBytes();
        }
    }
}
