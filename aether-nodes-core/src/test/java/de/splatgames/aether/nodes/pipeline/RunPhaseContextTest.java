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

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.control.CancelledException;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Verifies phase-context services, seed visibility, unit metadata and confinement.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class RunPhaseContextTest {

    @Test
    @DisplayName("context exposes exact run services and whole-input metadata")
    void exposesRunServices() {
        final Diagnostics diagnostics = Diagnostics.create();
        final Cancellation cancellation = Cancellation.NONE;
        final RunPhaseContext context = new RunPhaseContext(
                "parse", -1, diagnostics, cancellation, ArtifactView.of(Map.of()));

        assertAll(
                () -> assertThat(context.phaseName()).isEqualTo("parse"),
                () -> assertThat(context.unitIndex()).isEqualTo(-1),
                () -> assertThat(context.diagnostics()).isSameAs(diagnostics),
                () -> assertThat(context.cancellation()).isSameAs(cancellation),
                () -> assertDoesNotThrow(context::checkCancelled));
    }

    @Test
    @DisplayName("unit metadata remains readable after invalidation")
    void preservesUnitMetadata() {
        final RunPhaseContext context = new RunPhaseContext(
                "check", 4, Diagnostics.create(), Cancellation.NONE, ArtifactView.of(Map.of()));

        context.invalidate();

        assertAll(
                () -> assertThat(context.phaseName()).isEqualTo("check"),
                () -> assertThat(context.unitIndex()).isEqualTo(4),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> new RunPhaseContext(
                        "check", -2, Diagnostics.create(), Cancellation.NONE, ArtifactView.of(Map.of())))
                        .withMessage("unitIndex must be -1 or non-negative: -2"));
    }

    @Test
    @DisplayName("cancellation checks preserve the shared stackless exception")
    void checksCancellation() {
        final Cancellation cancelled = () -> true;
        final RunPhaseContext context = new RunPhaseContext(
                "parse", -1, Diagnostics.create(), cancelled, ArtifactView.of(Map.of()));

        final CancelledException thrown = assertThrows(CancelledException.class, context::checkCancelled);

        assertThat(thrown).isSameAs(CancelledException.shared());
    }

    @Test
    @DisplayName("linear contexts resolve seeds and report a missing seed literally")
    void readsLinearSeeds() {
        final ArtifactKey<String> present = ArtifactKey.of("ast");
        final ArtifactKey<String> missing = ArtifactKey.of("symbols");
        final RunPhaseContext context = new RunPhaseContext(
                "lower", -1, Diagnostics.create(), Cancellation.NONE,
                ArtifactView.of(Map.of(present, "tree")));

        assertAll(
                () -> assertThat(context.find(present)).isEqualTo("tree"),
                () -> assertThat(context.require(present)).isEqualTo("tree"),
                () -> assertThat(context.find(missing)).isNull(),
                () -> assertThatIllegalStateException().isThrownBy(() -> context.require(missing))
                        .withMessage("artifact \"symbols\" is not available: no seed with that key was supplied"));
    }

    @Test
    @DisplayName("whole-input and unit contexts reject artifact production with distinct messages")
    void rejectsArtifactProduction() {
        final ArtifactKey<String> key = ArtifactKey.of("ast");
        final RunPhaseContext whole = new RunPhaseContext(
                "lower", -1, Diagnostics.create(), Cancellation.NONE, ArtifactView.of(Map.of()));
        final RunPhaseContext unit = new RunPhaseContext(
                "lower", 2, Diagnostics.create(), Cancellation.NONE, ArtifactView.of(Map.of()));

        assertAll(
                () -> assertThatIllegalStateException().isThrownBy(() -> whole.produce(key, "value"))
                        .withMessage("phase \"lower\" cannot produce artifact \"ast\": "
                                + "a linear pipeline produces no artifacts"),
                () -> assertThatIllegalStateException().isThrownBy(() -> unit.produce(key, "value"))
                        .withMessage("a unit of phase \"lower\" cannot produce artifacts"));
    }

    @Test
    @DisplayName("artifact operations reject null arguments before lifecycle state")
    @SuppressWarnings("NullArgumentForNonNullParameter")
    void rejectsNullBeforeState() {
        final RunPhaseContext context = new RunPhaseContext(
                "lower", -1, Diagnostics.create(), Cancellation.NONE, ArtifactView.of(Map.of()));
        context.invalidate();

        assertAll(
                () -> assertThatNullPointerException().isThrownBy(() -> context.require(null)).withMessage("key"),
                () -> assertThatNullPointerException().isThrownBy(() -> context.find(null)).withMessage("key"),
                () -> assertThatNullPointerException().isThrownBy(() -> context.produce(null, "value"))
                        .withMessage("key"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> context.produce(ArtifactKey.of("ast"), null)).withMessage("value"));
    }

    @Test
    @DisplayName("invalidation is idempotent and closes every run service")
    void invalidatesRunServices() {
        final RunPhaseContext context = new RunPhaseContext(
                "lower", -1, Diagnostics.create(), Cancellation.NONE, ArtifactView.of(Map.of()));
        final ArtifactKey<String> key = ArtifactKey.of("ast");
        context.invalidate();
        context.invalidate();

        assertAll(
                () -> assertThat(context.phaseName()).isEqualTo("lower"),
                () -> assertThat(context.unitIndex()).isEqualTo(-1),
                () -> assertThatIllegalStateException().isThrownBy(context::diagnostics)
                        .withMessage("the phase context of lower is no longer valid"),
                () -> assertThatIllegalStateException().isThrownBy(context::cancellation)
                        .withMessage("the phase context of lower is no longer valid"),
                () -> assertThatIllegalStateException().isThrownBy(context::checkCancelled)
                        .withMessage("the phase context of lower is no longer valid"),
                () -> assertThatIllegalStateException().isThrownBy(() -> context.require(key))
                        .withMessage("the phase context of lower is no longer valid"),
                () -> assertThatIllegalStateException().isThrownBy(() -> context.find(key))
                        .withMessage("the phase context of lower is no longer valid"),
                () -> assertThatIllegalStateException().isThrownBy(() -> context.produce(key, "value"))
                        .withMessage("the phase context of lower is no longer valid"));
    }
}
