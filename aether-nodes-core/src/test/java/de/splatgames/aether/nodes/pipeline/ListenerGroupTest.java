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

package de.splatgames.aether.nodes.pipeline;

import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Verifies listener stack ordering, failure isolation and fatal-error propagation.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ListenerGroupTest {

    @Test
    @DisplayName("before hooks run forward and after hooks run in reverse order")
    void usesStackOrder() {
        final List<String> events = new ArrayList<>();
        final PipelineListener first = listener("a", events);
        final PipelineListener second = listener("b", events);
        final ListenerGroup group = new ListenerGroup(List.of(first, second), Diagnostics.create());

        group.beforePhase("parse");
        group.afterPhase("parse", "artifact", 1L);

        assertThat(events).containsExactly(
                "a.beforePhase", "b.beforePhase", "b.afterPhase", "a.afterPhase");
    }

    @Test
    @DisplayName("unit hooks run forward before work and reverse after work")
    void usesUnitStackOrder() {
        final List<String> events = new ArrayList<>();
        final PipelineListener first = unitListener("a", events);
        final PipelineListener second = unitListener("b", events);
        final ListenerGroup group = new ListenerGroup(List.of(first, second), Diagnostics.create());

        group.beforeUnit("check", 3);
        group.afterUnit("check", 3, 7L);

        assertThat(events).containsExactly(
                "a.beforeUnit.3", "b.beforeUnit.3", "b.afterUnit.3", "a.afterUnit.3");
    }

    @Test
    @DisplayName("a failed listener is diagnosed once disabled and skipped while peers continue")
    void disablesFailedListener() {
        final List<String> events = new ArrayList<>();
        final Diagnostics diagnostics = Diagnostics.create();
        final PipelineListener failed = new PipelineListener() {
            /**
             * Records and fails the first hook.
             *
             * @param phase the phase name
             */
            @Override
            public void beforePhase(@NotNull final String phase) {
                events.add("failed.beforePhase");
                throw new IllegalStateException("broken");
            }

            /**
             * Records an unexpected later callback.
             *
             * @param phase the phase name
             * @param artifact the output
             * @param nanos the elapsed time
             */
            @Override
            public void afterPhase(@NotNull final String phase, @NotNull final Object artifact, final long nanos) {
                events.add("failed.afterPhase");
            }
        };
        final PipelineListener healthy = listener("healthy", events);
        final ListenerGroup group = new ListenerGroup(List.of(failed, healthy), diagnostics);

        group.beforePhase("parse");
        group.beforePhase("check");
        group.afterPhase("check", "artifact", 2L);
        final DiagnosticList snapshot = diagnostics.snapshot();

        assertAll(
                () -> assertThat(events).containsExactly(
                        "failed.beforePhase", "healthy.beforePhase", "healthy.beforePhase", "healthy.afterPhase"),
                () -> assertThat(snapshot.codeIds()).containsExactly("AN0502"),
                () -> assertThat(snapshot.get(0).message().toPlainString())
                        .contains("in `beforePhase`; the listener is disabled for this run"));
    }

    @Test
    @DisplayName("the constructor rejects a null listener")
    void rejectsNullListener() {
        assertThatNullPointerException()
                .isThrownBy(() -> new ListenerGroup(Arrays.asList((PipelineListener) null), Diagnostics.create()))
                .withMessage("listener");
    }

    @Test
    @DisplayName("an empty listener group performs every hook as a no-op")
    void emptyGroupIsNoOp() {
        final ListenerGroup group = new ListenerGroup(List.of(), Diagnostics.create());
        final PipelineResult<String> result = new PipelineResult<>(PipelineStatus.COMPLETED, "ok", null, null, null,
                DiagnosticList.empty(), List.of());

        assertDoesNotThrow(() -> {
            group.beforePipeline(List.of("p"));
            group.beforePhase("p");
            group.beforeUnit("p", 0);
            group.afterUnit("p", 0, 0L);
            group.afterPhase("p", "ok", 0L);
            group.afterPhaseFailed("p", new RuntimeException("ignored"));
            group.afterPipeline(result);
        });
    }

    @Test
    @DisplayName("a virtual machine error from a hook propagates unchanged")
    void propagatesVirtualMachineError() {
        final TestVirtualMachineError expected = new TestVirtualMachineError();
        final PipelineListener listener = new PipelineListener() {
            /**
             * Raises the fatal test error.
             *
             * @param phase the phase name
             */
            @Override
            public void beforePhase(@NotNull final String phase) {
                throw expected;
            }
        };
        final ListenerGroup group = new ListenerGroup(List.of(listener), Diagnostics.create());

        final TestVirtualMachineError thrown =
                assertThrows(TestVirtualMachineError.class, () -> group.beforePhase("parse"));

        assertThat(thrown).isSameAs(expected);
    }

    /**
     * Creates a listener recording one before and one after hook.
     *
     * @param name the event prefix
     * @param events the shared ordered event list
     * @return a new recording listener
     */
    @NotNull
    private static PipelineListener listener(@NotNull final String name,
                                             @NotNull final List<String> events) {
        return new PipelineListener() {
            /**
             * Records phase entry.
             *
             * @param phase the phase name
             */
            @Override
            public void beforePhase(@NotNull final String phase) {
                events.add(name + ".beforePhase");
            }

            /**
             * Records phase exit.
             *
             * @param phase the phase name
             * @param artifact the output
             * @param nanos the elapsed time
             */
            @Override
            public void afterPhase(@NotNull final String phase, @NotNull final Object artifact, final long nanos) {
                events.add(name + ".afterPhase");
            }
        };
    }

    /**
     * Creates a listener recording one before-unit and one after-unit hook.
     *
     * @param name the event prefix
     * @param events the shared ordered event list
     * @return a new recording listener
     */
    @NotNull
    private static PipelineListener unitListener(@NotNull final String name,
                                                 @NotNull final List<String> events) {
        return new PipelineListener() {
            // Records planned unit entry.
            @SuppressWarnings("RequireJavadocPresent")
            @Override
            public void beforeUnit(@NotNull final String phase, final int unit) {
                events.add(name + ".beforeUnit." + unit);
            }

            // Records successful unit exit.
            @SuppressWarnings("RequireJavadocPresent")
            @Override
            public void afterUnit(@NotNull final String phase, final int unit, final long nanos) {
                events.add(name + ".afterUnit." + unit);
            }
        };
    }

    /**
     * Supplies a harmless fatal VM error for propagation assertions.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class TestVirtualMachineError extends VirtualMachineError {

        /**
         * Serialization identity for the test throwable.
         */
        private static final long serialVersionUID = 1L;

        /**
         * Creates the test-only fatal error.
         */
        private TestVirtualMachineError() {
            super("test VM failure");
        }
    }
}
