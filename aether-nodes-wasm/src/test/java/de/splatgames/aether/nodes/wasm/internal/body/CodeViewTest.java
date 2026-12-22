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

import de.splatgames.aether.nodes.wasm.WasmBuildException;
import de.splatgames.aether.nodes.wasm.code.BlockType;
import de.splatgames.aether.nodes.wasm.code.Catch;
import de.splatgames.aether.nodes.wasm.code.CodeBuilder;
import de.splatgames.aether.nodes.wasm.code.Label;
import de.splatgames.aether.nodes.wasm.feature.WasmFeatures;
import de.splatgames.aether.nodes.wasm.internal.module.FakeBodyContext;
import de.splatgames.aether.nodes.wasm.type.FuncType;
import de.splatgames.aether.nodes.wasm.type.NumType;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies lifecycle-scoped code views and bounded descriptions.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class CodeViewTest {

    @Test
    @DisplayName("closes nested views idempotently before validating method arguments")
    void closesNestedViews() {
        final BodyEncoder encoder = encoder();
        final Label label = new Label();
        final CodeView view = new CodeView(encoder, label, "the loop at offset 4");
        view.close();
        view.close();

        assertAll(
                () -> assertThatThrownBy(() -> view.select(null))
                        .isInstanceOf(IllegalStateException.class)
                        .hasMessage("the code builder of the loop at offset 4 in function $f is closed"),
                () -> assertThatThrownBy(view::breakLabel)
                        .isInstanceOf(IllegalStateException.class)
                        .hasMessage("the code builder of the loop at offset 4 in function $f is closed"));
    }

    @Test
    @DisplayName("keeps the top-level view open until the shared engine closes")
    void delegatesTopLevelLifecycle() {
        final BodyEncoder encoder = encoder();
        final CodeBuilder view = encoder.builder();
        ((CodeView) view).close();
        view.nop();
        encoder.finish();

        assertThatThrownBy(view::bodyOffset)
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("the code builder of function $f is closed");
    }

    @Test
    @DisplayName("checks break labels against the shared owner and lifecycle")
    void checksBreakLabelUsability() throws InterruptedException {
        final BodyEncoder encoder = encoder();
        final CodeView nested = new CodeView(encoder, new Label(), "the block at offset 4");
        final AtomicReference<Throwable> failure = new AtomicReference<>();
        final Thread worker = Thread.ofPlatform().name("foreign-break-label-thread").unstarted(() -> {
            try {
                nested.breakLabel();
            } catch (final Throwable thrown) {
                failure.set(thrown);
            }
        });
        final CodeBuilder top = encoder.builder();

        worker.start();
        worker.join(60_000);
        encoder.finish();

        assertAll(
                () -> assertThat(worker.isAlive()).isFalse(),
                () -> assertThat(failure.get())
                        .isInstanceOf(WasmBuildException.class)
                        .hasMessageContaining("is confined to thread"),
                () -> assertThatThrownBy(() -> ((CodeView) top).breakLabel())
                        .isInstanceOf(IllegalStateException.class)
                        .hasMessage("the code builder of function $f is closed"));
    }

    @Test
    @DisplayName("guards new members on closed views and foreign threads")
    void newMembersRespectViewLifecycle() throws InterruptedException {
        final BodyEncoder encoder = encoder();
        final AtomicReference<CodeBuilder> closed = new AtomicReference<>();
        encoder.builder().block(BlockType.empty(), nested -> closed.set(nested));
        final CodeBuilder closedView = closed.get();

        assertAll(
                () -> assertThatThrownBy(() -> closedView.tryTable(
                                BlockType.empty(), List.of(), CodeBuilder::nop))
                        .isInstanceOf(IllegalStateException.class)
                        .hasMessageContaining("is closed"),
                () -> assertThatThrownBy(() -> closedView.brOnNull(new Label()))
                        .isInstanceOf(IllegalStateException.class)
                        .hasMessageContaining("is closed"),
                () -> assertThatThrownBy(() -> closedView.branchHint(true))
                        .isInstanceOf(IllegalStateException.class)
                        .hasMessageContaining("is closed"));

        final CodeBuilder open = encoder.builder();
        final List<Throwable> failures = new ArrayList<>();
        final Thread worker = Thread.ofPlatform().name("foreign-new-members-thread").unstarted(() -> {
            for (final Runnable operation : List.<Runnable>of(
                    () -> open.tryTable(BlockType.empty(), List.<Catch>of(), CodeBuilder::nop),
                    () -> open.brOnNull(new Label()),
                    () -> open.branchHint(false))) {
                try {
                    operation.run();
                } catch (final Throwable thrown) {
                    failures.add(thrown);
                }
            }
        });
        worker.start();
        worker.join(60_000);

        assertAll(
                () -> assertThat(worker.isAlive()).isFalse(),
                () -> assertThat(failures).hasSize(3).allSatisfy(failure -> assertThat(failure)
                        .isInstanceOf(WasmBuildException.class)
                        .hasMessageContaining("is confined to thread")));
        encoder.finish();
    }

    @Test
    @DisplayName("reports only values above the innermost structured frame")
    void reportsOnlyInnermostFrameValues() {
        final BodyEncoder encoder = encoder();
        final CodeBuilder top = encoder.builder();
        top.i32Const(1).i32Const(2).block(BlockType.empty(), nested -> {
            assertAll(
                    () -> assertThat(nested.stack()).isEmpty(),
                    () -> assertThat(top.stack()).isEmpty());
        });

        assertThat(top.stack()).containsExactly(NumType.I32, NumType.I32);
        top.drop().drop();
        encoder.finish();
    }

    @Test
    @DisplayName("renders top-level and nested views without mutable stack state")
    void rendersBoundedDescriptions() {
        final BodyEncoder encoder = encoder();
        final CodeView nested = new CodeView(encoder, new Label(), "the block at offset 4");

        assertAll(
                () -> assertThat(encoder.builder()).hasToString("CodeBuilder[function $f]"),
                () -> assertThat(nested).hasToString("CodeBuilder[function $f, block at offset 4]"));
    }

    /**
     * Creates an empty test encoder.
     *
     * @return a new owner-thread-confined encoder
     */
    @NotNull
    private static BodyEncoder encoder() {
        return new BodyEncoder(new FakeBodyContext(WasmFeatures.wasm3()), 0, "f", FuncType.empty());
    }
}
