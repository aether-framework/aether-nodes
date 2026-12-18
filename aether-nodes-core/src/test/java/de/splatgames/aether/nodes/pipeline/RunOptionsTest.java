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
import de.splatgames.aether.nodes.diagnostic.report.DiagnosticPolicy;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.concurrent.Executor;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies immutable run-option defaults, copies, ordering and null contracts.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class RunOptionsTest {

    @Test
    @DisplayName("defaults returns one shared value with documented settings")
    void returnsSharedDefaults() {
        final RunOptions first = RunOptions.defaults();
        final RunOptions second = RunOptions.defaults();

        assertAll(
                () -> assertThat(first).isSameAs(second),
                () -> assertThat(first.diagnostics()).isNull(),
                () -> assertThat(first.diagnosticPolicy()).isSameAs(DiagnosticPolicy.DEFAULT),
                () -> assertThat(first.cancellation()).isSameAs(Cancellation.NONE),
                () -> assertThat(first.listeners()).isEmpty(),
                () -> assertThat(first.dumpedPhases()).isEmpty(),
                () -> assertThat(first.executor()).isNull(),
                () -> assertThat(first.seededKeys()).isEmpty(),
                () -> assertThat(first.toString()).isEqualTo(
                        "RunOptions[diagnostics=owned, policy=DiagnosticPolicy[errorLimit=0, warningLimit=0, "
                                + "deduplication=EXACT, warningsAsErrors=false, minimumSeverity=HINT, "
                                + "trackCreationSites=false, levels=0], cancellation=none, listeners=0, dumps=[], "
                                + "executor=none, seeds=[]]"));
    }

    @Test
    @DisplayName("each option copy changes one setting and leaves its receiver unchanged")
    void createsIndependentCopies() {
        final RunOptions defaults = RunOptions.defaults();
        final Diagnostics diagnostics = Diagnostics.create();
        final DiagnosticPolicy policy = DiagnosticPolicy.TESTING;
        final Cancellation cancellation = () -> false;
        final PipelineListener listener = new PipelineListener() { };
        final StringBuilder target = new StringBuilder();
        final RunOptions withDiagnostics = defaults.withDiagnostics(diagnostics);
        final RunOptions withPolicy = withDiagnostics.withDiagnosticPolicy(policy);
        final RunOptions withCancellation = withPolicy.withCancellation(cancellation);
        final RunOptions withListener = withCancellation.withListener(listener);
        final RunOptions withDump = withListener.withDumpAfter("parse", target);

        assertAll(
                () -> assertThat(defaults.diagnostics()).isNull(),
                () -> assertThat(withDiagnostics.diagnostics()).isSameAs(diagnostics),
                () -> assertThat(withDiagnostics.diagnosticPolicy()).isSameAs(DiagnosticPolicy.DEFAULT),
                () -> assertThat(withPolicy.diagnosticPolicy()).isSameAs(policy),
                () -> assertThat(withPolicy.cancellation()).isSameAs(Cancellation.NONE),
                () -> assertThat(withCancellation.cancellation()).isSameAs(cancellation),
                () -> assertThat(withCancellation.listeners()).isEmpty(),
                () -> assertThat(withListener.listeners()).containsExactly(listener),
                () -> assertThat(withListener.dumpedPhases()).isEmpty(),
                () -> assertThat(withDump.dumpedPhases()).containsExactly("parse"),
                () -> assertThat(withDump.dumpTarget("parse")).isSameAs(target));
    }

    @Test
    @DisplayName("executor and seed copies preserve the receiver and first seed position")
    void configuresExecutorAndSeeds() {
        final ArtifactKey<String> first = ArtifactKey.of("first");
        final ArtifactKey<Integer> second = ArtifactKey.of("second");
        final Executor executor = Runnable::run;
        final RunOptions defaults = RunOptions.defaults();
        final RunOptions configured = defaults
                .withExecutor(executor)
                .withSeed(first, "before")
                .withSeed(second, 2)
                .withSeed(first, "after");

        assertAll(
                () -> assertThat(defaults.executor()).isNull(),
                () -> assertThat(defaults.seededKeys()).isEmpty(),
                () -> assertThat(configured.executor()).isSameAs(executor),
                () -> assertThat(configured.seededKeys()).containsExactly(first, second),
                () -> assertThat(configured.seed(first)).isEqualTo("after"),
                () -> assertThat(configured.seed(second)).isEqualTo(2),
                () -> assertThat(configured.seed(ArtifactKey.<String>of("first"))).isNull(),
                () -> assertThatThrownBy(() -> configured.seededKeys().add(first))
                        .isInstanceOf(UnsupportedOperationException.class),
                () -> assertThat(configured.toString()).contains("executor=configured, seeds=[first, second]"));
    }

    @Test
    @DisplayName("listeners append and preserve repeated registrations")
    void appendsListeners() {
        final PipelineListener listener = new PipelineListener() { };
        final RunOptions options = RunOptions.defaults().withListener(listener).withListener(listener);

        assertThat(options.listeners()).containsExactly(listener, listener);
        assertThatThrownBy(() -> options.listeners().add(listener))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    @DisplayName("dump targets preserve insertion order and replace in place")
    void ordersAndReplacesDumps() {
        final StringBuilder first = new StringBuilder();
        final StringBuilder replacement = new StringBuilder();
        final StringBuilder second = new StringBuilder();
        final RunOptions options = RunOptions.defaults()
                .withDumpAfter("parse", first)
                .withDumpAfter("check", second)
                .withDumpAfter("parse", replacement);

        assertAll(
                () -> assertThat(options.dumpedPhases()).containsExactly("parse", "check"),
                () -> assertThat(options.dumpTarget("parse")).isSameAs(replacement),
                () -> assertThat(options.dumpTarget("check")).isSameAs(second),
                () -> assertThatThrownBy(() -> options.dumpedPhases().add("emit"))
                        .isInstanceOf(UnsupportedOperationException.class),
                () -> assertThat(options.toString()).contains("listeners=0, dumps=[parse, check]"));
    }

    @Test
    @DisplayName("copy methods reject null arguments by parameter name")
    @SuppressWarnings("NullArgumentForNonNullParameter")
    void rejectsNullArguments() {
        final RunOptions options = RunOptions.defaults();

        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> options.withDiagnostics(null)).withMessage("diagnostics"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> options.withDiagnosticPolicy(null)).withMessage("policy"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> options.withCancellation(null)).withMessage("cancellation"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> options.withListener(null)).withMessage("listener"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> options.withDumpAfter(null, new StringBuilder())).withMessage("phase"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> options.withDumpAfter("parse", null)).withMessage("out"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> options.withExecutor(null)).withMessage("executor"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> options.withSeed(null, "value")).withMessage("key"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> options.withSeed(ArtifactKey.of("seed"), null)).withMessage("value"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> options.seed(null)).withMessage("key"));
    }
}
