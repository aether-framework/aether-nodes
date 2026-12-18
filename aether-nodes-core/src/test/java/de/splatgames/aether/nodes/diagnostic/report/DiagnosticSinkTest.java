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

package de.splatgames.aether.nodes.diagnostic.report;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.message.Message;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies shared discarding and ordered sink composition.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class DiagnosticSinkTest {

    @Test
    @DisplayName("discarding returns one shared descriptive sink")
    void sharesDiscardingSink() {
        final Diagnostic diagnostic = Diagnostic.builder(Severity.INFO, Message.text("ignored")).build();
        final DiagnosticSink first = DiagnosticSink.discarding();
        final DiagnosticSink second = DiagnosticSink.discarding();

        first.accept(diagnostic);

        assertAll(
                () -> assertThat(first).isSameAs(second),
                () -> assertThat(first.toString()).isEqualTo("DiagnosticSink.discarding()"));
    }

    @Test
    @DisplayName("andThen invokes the first sink before the second")
    void composesInOrder() {
        final List<String> calls = new ArrayList<>();
        final DiagnosticSink sink = ((DiagnosticSink) diagnostic -> calls.add("first"))
                .andThen(diagnostic -> calls.add("second"));

        sink.accept(Diagnostic.builder(Severity.INFO, Message.text("message")).build());

        assertThat(calls).containsExactly("first", "second");
    }

    @Test
    @DisplayName("andThen does not invoke the second sink when the first throws")
    void stopsAfterFirstFailure() {
        final List<String> calls = new ArrayList<>();
        final IllegalStateException failure = new IllegalStateException("sink failed");
        final DiagnosticSink first = diagnostic -> {
            calls.add("first");
            throw failure;
        };
        final DiagnosticSink sink = first.andThen(diagnostic -> calls.add("second"));
        final Diagnostic diagnostic = Diagnostic.builder(Severity.ERROR, Message.text("message")).build();

        assertAll(
                () -> assertThatThrownBy(() -> sink.accept(diagnostic)).isSameAs(failure),
                () -> assertThat(calls).containsExactly("first"));
    }

    @Test
    @DisplayName("built-in sinks reject null diagnostics")
    void rejectsNullDiagnostics() {
        final DiagnosticSink composed = DiagnosticSink.discarding().andThen(DiagnosticSink.discarding());

        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> DiagnosticSink.discarding().accept(null))
                        .withMessageContaining("diagnostic"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> composed.accept(null))
                        .withMessageContaining("diagnostic"));
    }

    @Test
    @DisplayName("andThen rejects a null second sink")
    void rejectsNullSecondSink() {
        assertThatNullPointerException().isThrownBy(() -> DiagnosticSink.discarding().andThen(null))
                .withMessageContaining("next");
    }
}
