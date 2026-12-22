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

package de.splatgames.aether.nodes.wasm.internal.body;

import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.wasm.WasmBuildException;
import de.splatgames.aether.nodes.wasm.binary.OffsetMark;
import de.splatgames.aether.nodes.wasm.code.CodeBuilder;
import de.splatgames.aether.nodes.wasm.code.Local;
import de.splatgames.aether.nodes.wasm.feature.WasmFeature;
import de.splatgames.aether.nodes.wasm.feature.WasmFeatures;
import de.splatgames.aether.nodes.wasm.internal.module.FakeBodyContext;
import de.splatgames.aether.nodes.wasm.type.FuncType;
import de.splatgames.aether.nodes.wasm.type.NumType;
import de.splatgames.aether.nodes.wasm.type.ValType;
import de.splatgames.aether.nodes.wasm.type.VecType;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.HexFormat;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

/**
 * Verifies end-only body encoding, local runs, marks and callback lifecycle.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class BodyEncoderTest {

    @Test
    @DisplayName("encodes an empty locals vector and final function end")
    void encodesEmptyBody() {
        final BodyEncoder encoder = encoder(FuncType.empty());

        assertAll(
                () -> assertThat(encoder.stack()).isEmpty(),
                () -> assertThatThrownBy(() -> encoder.stack().add(NumType.I32))
                        .isInstanceOf(UnsupportedOperationException.class),
                () -> assertThat(encoder.isUnreachable()).isFalse(),
                () -> assertThat(encoder.bodyOffset()).isZero());

        final EncodedBody body = encoder.finish();
        assertAll(
                () -> assertThat(hex(body.bytes())).isEqualTo("000b"),
                () -> assertThat(body.size()).isEqualTo(2),
                () -> assertThat(body.functionIndex()).isEqualTo(3),
                () -> assertThat(body.debugName()).isEqualTo("f"),
                () -> assertThat(body.localCount()).isZero(),
                () -> assertThat(body.marks()).isEmpty());
    }

    @Test
    @DisplayName("encodes adjacent declared locals as maximal equal-type runs")
    void encodesLocalRuns() {
        final BodyEncoder encoder = encoder(FuncType.empty());
        encoder.newLocal(NumType.I32, "a");
        encoder.newLocal(NumType.I32, "b");
        encoder.newLocal(NumType.I64, null);
        encoder.newLocal(NumType.I32, "c");

        final EncodedBody body = encoder.finish();

        assertAll(
                () -> assertThat(hex(body.bytes())).isEqualTo("03027f017e017f0b"),
                () -> assertThat(body.localCount()).isEqualTo(4));
    }

    @Test
    @DisplayName("does not encode parameters in the locals vector")
    void excludesParametersFromLocalVector() {
        final BodyEncoder encoder = encoder(FuncType.of(List.of(NumType.I32, NumType.I64), List.of()));
        encoder.newLocal(NumType.I32, null);

        final EncodedBody body = encoder.finish();

        assertAll(
                () -> assertThat(hex(body.bytes())).isEqualTo("01017f0b"),
                () -> assertThat(body.localCount()).isEqualTo(3));
    }

    @Test
    @DisplayName("rebases marks after locals declared later and preserves equal-offset order")
    void rebasesMarksAtFinish() {
        final BodyEncoder encoder = encoder(FuncType.empty());
        final Span first = Span.of(2, 3, 4);
        final Span second = Span.of(2, 5, 6);
        encoder.mark(first);
        encoder.newLocal(NumType.I32, null);
        encoder.mark(second);

        final EncodedBody body = encoder.finish();

        assertAll(
                () -> assertThat(body.marks()).containsExactly(
                        new OffsetMark(3, first), new OffsetMark(3, second)),
                () -> assertThatThrownBy(() -> body.marks().add(new OffsetMark(3, first)))
                        .isInstanceOf(UnsupportedOperationException.class));
    }

    @Test
    @DisplayName("returns stable parameter identities and rejects invalid indices")
    void resolvesParameters() {
        final BodyEncoder encoder = encoder(FuncType.of(List.of(NumType.I32, NumType.I64), List.of()));
        final Local first = encoder.param(0);
        final Local again = encoder.param(0);

        assertAll(
                () -> assertThat(again).isSameAs(first),
                () -> assertThat(first.index()).isZero(),
                () -> assertThat(first.type()).isEqualTo(NumType.I32),
                () -> assertThat(first.debugName()).isNull(),
                () -> assertThatThrownBy(() -> encoder.param(2))
                        .isInstanceOf(WasmBuildException.class)
                        .hasMessage("function $f has 2 parameters; parameter 2 does not exist"),
                () -> assertThatThrownBy(() -> encoder.param(-1))
                        .isInstanceOf(WasmBuildException.class)
                        .hasMessage("function $f has 2 parameters; parameter -1 does not exist"));
    }

    @Test
    @DisplayName("assigns declared-local indices after parameters")
    void assignsDeclaredLocalIndices() {
        final BodyEncoder encoder = encoder(FuncType.of(List.of(NumType.I32), List.of()));
        final Local first = encoder.newLocal(NumType.I64, "x");
        final Local second = encoder.newLocal(NumType.I32, null);

        assertAll(
                () -> assertThat(first.index()).isEqualTo(1),
                () -> assertThat(first.debugName()).isEqualTo("x"),
                () -> assertThat(second.index()).isEqualTo(2));
    }

    @Test
    @DisplayName("checks local value types through the body context")
    void checksLocalTypes() {
        final FakeBodyContext noSimd = new FakeBodyContext(
                WasmFeatures.wasm3().without(WasmFeature.SIMD));
        final BodyEncoder encoder = new BodyEncoder(noSimd, 0, "vectors", FuncType.empty());

        assertAll(
                () -> assertThatThrownBy(() -> encoder.newLocal(ValType.Bottom.INSTANCE, null))
                        .isInstanceOf(IllegalArgumentException.class)
                        .hasMessage("bot is not a declarable value type"),
                () -> assertThatThrownBy(() -> encoder.newLocal(VecType.V128, null))
                        .isInstanceOf(WasmBuildException.class)
                        .hasMessageContaining("local 0 of function $vectors requires the SIMD feature"));
    }

    @Test
    @DisplayName("rejects the stack-only bottom marker for typed select")
    void rejectsBottomForTypedSelect() {
        final BodyEncoder encoder = encoder(FuncType.empty());

        assertAll(
                () -> assertThatThrownBy(() -> encoder.select(ValType.Bottom.INSTANCE))
                        .isInstanceOf(IllegalArgumentException.class)
                        .hasMessage("bot is not a declarable value type"),
                () -> assertThat(encoder.bodyOffset()).isZero());
    }

    @Test
    @DisplayName("reports the result stack at the implicit final end")
    void checksFinalResultStack() {
        final BodyEncoder encoder = encoder(FuncType.of(List.of(), List.of(NumType.I32)));
        final Span mark = Span.of(1, 2, 3);
        encoder.mark(mark);

        final WasmBuildException failure = catchThrowableOfType(WasmBuildException.class, encoder::finish);

        assertAll(
                () -> assertThat(failure.getMessage()).isEqualTo(
                        "the body of function $f ends with the wrong operand stack"
                                + " (function $f, offset 0, instruction end, expected [i32], actual [],"
                                + " last mark #1:2..3)"),
                () -> assertThat(failure.functionName()).isEqualTo("f"),
                () -> assertThat(failure.bodyOffset()).isZero(),
                () -> assertThat(failure.instruction()).isEqualTo("end"),
                () -> assertThat(failure.expectedStack()).containsExactly(NumType.I32),
                () -> assertThat(failure.actualStack()).isEmpty(),
                () -> assertThat(failure.lastMark()).isEqualTo(mark));
    }

    @Test
    @DisplayName("rejects end because the function's final end is implicit")
    void rejectsExplicitFunctionEnd() {
        final BodyEncoder encoder = encoder(FuncType.empty());

        assertThatThrownBy(encoder::end)
                .isInstanceOf(WasmBuildException.class)
                .hasMessage("end() has no open block to close; the function's final end is written when its body"
                        + " returns (function $f, offset 0, instruction end, expected [], actual [])");
    }

    @Test
    @DisplayName("closes after finish, failed finish and explicit close")
    void enforcesLifecycle() {
        final BodyEncoder finished = encoder(FuncType.empty());
        finished.finish();
        final BodyEncoder failed = encoder(FuncType.of(List.of(), List.of(NumType.I32)));
        assertThatThrownBy(failed::finish).isInstanceOf(WasmBuildException.class);
        final BodyEncoder closed = encoder(FuncType.empty());
        closed.close();
        closed.close();

        assertAll(
                () -> assertThatThrownBy(finished::bodyOffset)
                        .isInstanceOf(IllegalStateException.class)
                        .hasMessage("the code builder of function $f is closed"),
                () -> assertThatThrownBy(failed::finish)
                        .isInstanceOf(IllegalStateException.class)
                        .hasMessage("the code builder of function $f is closed"),
                () -> assertThatThrownBy(() -> closed.newLocal(NumType.I32, null))
                        .isInstanceOf(IllegalStateException.class)
                        .hasMessage("the code builder of function $f is closed"));
    }

    @Test
    @DisplayName("returns one stable top-level public builder view")
    void returnsStableBuilderView() {
        final BodyEncoder encoder = encoder(FuncType.empty());
        final CodeBuilder first = encoder.builder();
        final CodeBuilder second = encoder.builder();

        assertAll(
                () -> assertThat(first).isSameAs(second),
                () -> assertThat(first).isInstanceOf(CodeView.class),
                () -> assertThat(first).hasToString("CodeBuilder[function $f]"));
    }

    @Test
    @DisplayName("encodes signed boundaries and unchanged floating-point bit patterns")
    void encodesConstantImmediates() {
        final BodyEncoder encoder = encoder(FuncType.of(
                List.of(),
                List.of(NumType.I32, NumType.I64, NumType.F32, NumType.F64)));
        encoder.i32Const(Integer.MIN_VALUE);
        encoder.i64Const(Long.MIN_VALUE);
        encoder.f32ConstBits(0x7F800001);
        encoder.f64ConstBits(0x7FF0000000000001L);

        final EncodedBody body = encoder.finish();

        assertThat(hex(body.bytes())).isEqualTo(
                "00418080808078428080808080808080807f430100807f44010000000000f07f0b");
    }

    @Test
    @DisplayName("checks concrete values pushed after unreachable code at the final end")
    void checksUnreachableFinalStack() {
        final BodyEncoder wrong = encoder(FuncType.of(List.of(), List.of(NumType.I32)));
        wrong.unreachable();
        wrong.i64Const(1);

        final WasmBuildException failure = catchThrowableOfType(WasmBuildException.class, wrong::finish);

        final BodyEncoder polymorphic = encoder(FuncType.of(List.of(), List.of(NumType.I32)));
        polymorphic.unreachable();
        polymorphic.i32Add();
        final EncodedBody valid = polymorphic.finish();

        assertAll(
                () -> assertThat(failure.getMessage()).contains(
                        "ends with the wrong operand stack",
                        "instruction end",
                        "expected [i32]",
                        "actual [i64]"),
                () -> assertThat(hex(valid.bytes())).isEqualTo("00006a0b"));
    }

    @Test
    @DisplayName("rejects extra reachable values at the final end")
    void rejectsExtraFinalValues() {
        final BodyEncoder encoder = encoder(FuncType.of(List.of(), List.of(NumType.I32)));
        encoder.i32Const(1);
        encoder.i32Const(2);

        assertThatThrownBy(encoder::finish)
                .isInstanceOf(WasmBuildException.class)
                .hasMessageContaining("ends with the wrong operand stack")
                .hasMessageContaining("actual [i32 i32]");
    }

    @Test
    @DisplayName("checks the configured instruction limit before changing bytes or operands")
    void enforcesInstructionLimitAtomically() {
        final BodyEncoder encoder = new BodyEncoder(
                new FakeBodyContext(WasmFeatures.wasm3()),
                3,
                "f",
                FuncType.empty(),
                1);
        encoder.nop();

        assertThatThrownBy(encoder::nop)
                .isInstanceOf(WasmBuildException.class)
                .hasMessage("the body of function $f exceeds 1 bytes (function $f, offset 1)");
        assertAll(
                () -> assertThat(encoder.bodyOffset()).isEqualTo(1),
                () -> assertThat(encoder.stack()).isEmpty(),
                () -> assertThat(hex(encoder.finish().bytes())).isEqualTo("00010b"));
    }

    @Test
    @DisplayName("rejects open body use from another thread with forced bounded interleaving")
    void enforcesOwnerThread() {
        assertTimeoutPreemptively(Duration.ofSeconds(60), () -> {
            final BodyEncoder encoder = encoder(FuncType.empty());
            final CountDownLatch start = new CountDownLatch(1);
            final AtomicReference<Throwable> result = new AtomicReference<>();
            final Thread worker = new Thread(() -> {
                try {
                    if (!start.await(60, TimeUnit.SECONDS)) {
                        result.set(new AssertionError("start latch did not open"));
                        return;
                    }
                    encoder.bodyOffset();
                } catch (final Throwable failure) {
                    result.set(failure);
                }
            }, "body-worker");
            worker.start();
            start.countDown();
            worker.join(60_000);

            assertAll(
                    () -> assertThat(worker.isAlive()).isFalse(),
                    () -> assertThat(result.get()).isInstanceOf(WasmBuildException.class)
                            .hasMessageContaining("the code builder of function $f is confined to thread")
                            .hasMessageContaining("called from thread body-worker"));
        });
    }

    /**
     * Creates an encoder with fixed test identity.
     *
     * @param type function signature
     * @return the new owner-thread-confined encoder
     */
    @NotNull
    private static BodyEncoder encoder(@NotNull final FuncType type) {
        return new BodyEncoder(new FakeBodyContext(WasmFeatures.wasm3()), 3, "f", type);
    }

    /**
     * Renders bytes as lower-case hexadecimal digits.
     *
     * @param bytes bytes to render
     * @return hexadecimal text
     */
    @NotNull
    private static String hex(@NotNull final byte @NotNull [] bytes) {
        return HexFormat.of().formatHex(bytes);
    }
}
