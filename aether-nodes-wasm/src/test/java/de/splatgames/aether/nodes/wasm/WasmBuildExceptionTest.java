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

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.message.Message;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.wasm.type.NumType;
import de.splatgames.aether.nodes.wasm.type.ValType;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies build-failure context, messages, collection safety and serialization.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class WasmBuildExceptionTest {

    @Test
    @DisplayName("creates a context-free failure")
    void createsContextFreeFailure() {
        final WasmBuildException failure = WasmBuildException.of("x");

        assertAll(
                () -> assertThat(failure).hasMessage("x"),
                () -> assertThat(failure.functionName()).isNull(),
                () -> assertThat(failure.bodyOffset()).isEqualTo(-1),
                () -> assertThat(failure.instruction()).isNull(),
                () -> assertThat(failure.expectedStack()).isEmpty(),
                () -> assertThat(failure.actualStack()).isEmpty(),
                () -> assertThat(failure.lastMark()).isNull(),
                () -> assertThat(failure.diagnostics()).isEmpty());
    }

    @Test
    @DisplayName("renders body and instruction context in a stable order")
    void rendersInstructionContext() {
        final WasmBuildException failure = WasmBuildException.atInstruction(
                "operand type mismatch",
                "f",
                3,
                "i64.add",
                List.of(NumType.I64, NumType.I64),
                List.of(NumType.I32, NumType.I64),
                null);

        assertAll(
                () -> assertThat(failure).hasMessage(
                        "operand type mismatch (function $f, offset 3, instruction i64.add, "
                                + "expected [i64 i64], actual [i32 i64])"),
                () -> assertThat(failure.functionName()).isEqualTo("f"),
                () -> assertThat(failure.bodyOffset()).isEqualTo(3),
                () -> assertThat(failure.instruction()).isEqualTo("i64.add"),
                () -> assertThat(failure.expectedStack()).containsExactly(NumType.I64, NumType.I64),
                () -> assertThat(failure.actualStack()).containsExactly(NumType.I32, NumType.I64));
    }

    @Test
    @DisplayName("renders the latest mark in a body failure")
    void rendersBodyMark() {
        final Span mark = Span.of(0, 1, 2);
        final WasmBuildException failure = WasmBuildException.inBody("d", "f", 0, mark);

        assertAll(
                () -> assertThat(failure).hasMessage("d (function $f, offset 0, last mark #0:1..2)"),
                () -> assertThat(failure.lastMark()).isSameAs(mark));
    }

    @Test
    @DisplayName("bounds large stack renderings to the top sixteen entries")
    void boundsStackRendering() {
        final List<ValType> stack = List.of(
                NumType.I64, NumType.I64, NumType.I64, NumType.I64,
                NumType.I32, NumType.I32, NumType.I32, NumType.I32,
                NumType.I32, NumType.I32, NumType.I32, NumType.I32,
                NumType.I32, NumType.I32, NumType.I32, NumType.I32,
                NumType.I32, NumType.I32, NumType.I32, NumType.I32);
        final WasmBuildException failure = WasmBuildException.atInstruction(
                "mismatch", null, -1, "end", stack, stack, null);

        assertThat(failure).hasMessage(
                "mismatch (instruction end, "
                        + "expected [... i32 i32 i32 i32 i32 i32 i32 i32 i32 i32 i32 i32 i32 i32 i32 i32], "
                        + "actual [... i32 i32 i32 i32 i32 i32 i32 i32 i32 i32 i32 i32 i32 i32 i32 i32])");
    }

    @Test
    @DisplayName("copies stack lists and exposes unmodifiable snapshots")
    void copiesAndProtectsStacks() {
        final WasmBuildException failure = WasmBuildException.atInstruction(
                "x", null, 0, "end", List.of(NumType.I32), List.of(), null);

        assertAll(
                () -> assertThatThrownBy(() -> failure.expectedStack().add(NumType.I64))
                        .isInstanceOf(UnsupportedOperationException.class),
                () -> assertThatThrownBy(() -> failure.actualStack().add(NumType.I64))
                        .isInstanceOf(UnsupportedOperationException.class));
    }

    @Test
    @DisplayName("creates limit failures from one or several diagnostics")
    void createsLimitFailures() {
        final Diagnostic first = Diagnostic.builder(Severity.ERROR, Message.text("first violation")).build();
        final Diagnostic second = Diagnostic.builder(Severity.ERROR, Message.text("second violation")).build();
        final Diagnostic third = Diagnostic.builder(Severity.ERROR, Message.text("third violation")).build();
        final WasmBuildException one = WasmBuildException.limits(List.of(first));
        final WasmBuildException three = WasmBuildException.limits(List.of(first, second, third));

        assertAll(
                () -> assertThat(one).hasMessage("first violation"),
                () -> assertThat(one.diagnostics()).containsExactly(first),
                () -> assertThat(three)
                        .hasMessage("first violation (and 2 more web engine limit violations)"),
                () -> assertThat(three.diagnostics()).containsExactly(first, second, third),
                () -> assertThatThrownBy(() -> three.diagnostics().add(first))
                        .isInstanceOf(UnsupportedOperationException.class),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> WasmBuildException.limits(List.of()))
                        .withMessage("limit errors must not be empty"));
    }

    @Test
    @DisplayName("rejects null factory arguments and list elements")
    void rejectsNullFactoryArguments() {
        assertAll(
                () -> assertThatNullPointerException().isThrownBy(() -> WasmBuildException.of(null)),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> WasmBuildException.inBody("x", null, 0, null)),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> WasmBuildException.atInstruction(
                                "x", null, 0, null, List.of(), List.of(), null)),
                () -> assertThatNullPointerException().isThrownBy(() -> WasmBuildException.limits(null)));
    }

    @Test
    @DisplayName("serialization preserves scalar context and drops transient value models")
    void serializesScalarContext() throws IOException, ClassNotFoundException {
        final WasmBuildException original = WasmBuildException.atInstruction(
                "mismatch",
                "f",
                4,
                "i32.add",
                List.of(NumType.I32),
                List.of(NumType.I64),
                Span.of(0, 2, 3));
        final WasmBuildException restored = roundTrip(original);

        assertAll(
                () -> assertThat(restored.getMessage()).isEqualTo(original.getMessage()),
                () -> assertThat(restored.functionName()).isEqualTo("f"),
                () -> assertThat(restored.bodyOffset()).isEqualTo(4),
                () -> assertThat(restored.instruction()).isEqualTo("i32.add"),
                () -> assertThat(restored.expectedStack()).isEmpty(),
                () -> assertThat(restored.actualStack()).isEmpty(),
                () -> assertThat(restored.lastMark()).isNull(),
                () -> assertThat(restored.diagnostics()).isEmpty());
    }

    /**
     * Serializes and deserializes one build exception through an in-memory stream.
     *
     * @param exception the exception to round-trip
     * @return the deserialized exception
     * @throws IOException if Java serialization fails
     * @throws ClassNotFoundException if deserialization cannot resolve the exception class
     */
    @NotNull
    private static WasmBuildException roundTrip(@NotNull final WasmBuildException exception)
            throws IOException, ClassNotFoundException {
        final ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ObjectOutputStream output = new ObjectOutputStream(bytes)) {
            output.writeObject(exception);
        }
        try (ObjectInputStream input = new ObjectInputStream(new ByteArrayInputStream(bytes.toByteArray()))) {
            return (WasmBuildException) input.readObject();
        }
    }
}
