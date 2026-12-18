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

import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.code.CodeRange;
import de.splatgames.aether.nodes.diagnostic.code.CodeRegistry;
import de.splatgames.aether.nodes.diagnostic.code.CodeSpace;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies stable pipeline-code metadata, templates, arguments and packaged explanation text.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class PipelineCodesTest {

    @Test
    @DisplayName("pipeline code declarations satisfy framework metadata rules")
    void declarationsSatisfyFrameworkRules() {
        assertThat(PipelineCodes.values()).containsExactly(
                PipelineCodes.PHASE_FAILED,
                PipelineCodes.DUMP_FAILED,
                PipelineCodes.LISTENER_FAILED,
                PipelineCodes.ARTIFACT_NOT_PRODUCED,
                PipelineCodes.QUERY_CYCLE,
                PipelineCodes.QUERY_FIXPOINT_LIMIT,
                PipelineCodes.QUERY_DEPTH_EXCEEDED,
                PipelineCodes.QUERY_FAILED);
        assertThat(PipelineCodes.values()).extracting(PipelineCodes::id)
                .containsExactly("AN0500", "AN0501", "AN0502", "AN0503",
                        "AN0510", "AN0511", "AN0512", "AN0513");
        assertThat(PipelineCodes.values()).extracting(PipelineCodes::defaultSeverity)
                .containsExactly(Severity.BUG, Severity.WARNING, Severity.BUG, Severity.BUG,
                        Severity.ERROR, Severity.ERROR, Severity.ERROR, Severity.BUG);
        assertThat(PipelineCodes.values()).extracting(PipelineCodes::summary)
                .containsExactly(
                        "a pipeline phase threw an unexpected exception",
                        "an artifact dump could not be written",
                        "a pipeline listener threw and was disabled",
                        "a phase did not produce an artifact it declared",
                        "a query depends on itself through a cycle",
                        "a fixpoint query did not converge",
                        "query nesting exceeded its limit",
                        "a query provider threw or returned null");

        for (final PipelineCodes code : PipelineCodes.values()) {
            final CodeRange range = CodeSpace.FRAMEWORK.rangeOf(code);
            assertAll(
                    () -> assertThat(code.toString()).isEqualTo(code.id()),
                    () -> assertThat(code.space()).isSameAs(CodeSpace.FRAMEWORK),
                    () -> assertThat(code.summary()).isNotBlank().hasSizeLessThanOrEqualTo(120),
                    () -> assertThat(Character.isLowerCase(code.summary().charAt(0))).isTrue(),
                    () -> assertThat(code.summary()).doesNotEndWith("."),
                    () -> assertThat(code.lint()).isNull(),
                    () -> assertThat(code.retired()).isFalse(),
                    () -> assertThat(CodeSpace.FRAMEWORK.accepts(code.id())).isTrue(),
                    () -> assertThat(range).isNotNull(),
                    () -> assertThat(range.category())
                            .isEqualTo("pipeline, queries (batch and incremental), analysis"));
        }
    }

    @Test
    @DisplayName("pipeline templates retain exact patterns and parameter order")
    void templatesRetainPatternsAndParameters() {
        assertAll(
                () -> assertThat(PipelineCodes.PHASE_FAILED.template().pattern())
                        .isEqualTo("phase {phase} threw {exception}: {message}"),
                () -> assertThat(PipelineCodes.PHASE_FAILED.template().parameterNames())
                        .isEqualTo(List.of("phase", "exception", "message")),
                () -> assertThat(PipelineCodes.DUMP_FAILED.template().pattern())
                        .isEqualTo("could not dump the artifact of phase {phase}: {message}"),
                () -> assertThat(PipelineCodes.DUMP_FAILED.template().parameterNames())
                        .isEqualTo(List.of("phase", "message")),
                () -> assertThat(PipelineCodes.LISTENER_FAILED.template().pattern())
                        .isEqualTo("pipeline listener {listener} threw {exception} in {hook}; "
                                + "the listener is disabled for this run"),
                () -> assertThat(PipelineCodes.LISTENER_FAILED.template().parameterNames())
                        .isEqualTo(List.of("listener", "exception", "hook")),
                () -> assertThat(PipelineCodes.ARTIFACT_NOT_PRODUCED.template().pattern())
                        .isEqualTo("phase {phase} completed without producing artifact {artifact}"),
                () -> assertThat(PipelineCodes.ARTIFACT_NOT_PRODUCED.template().parameterNames())
                        .isEqualTo(List.of("phase", "artifact")),
                () -> assertThat(PipelineCodes.QUERY_CYCLE.template().pattern())
                        .isEqualTo("cycle detected while {description}"),
                () -> assertThat(PipelineCodes.QUERY_CYCLE.template().parameterNames())
                        .isEqualTo(List.of("description")),
                () -> assertThat(PipelineCodes.QUERY_FIXPOINT_LIMIT.template().pattern())
                        .isEqualTo("fixpoint iteration for {query} did not converge after {iterations} iterations"),
                () -> assertThat(PipelineCodes.QUERY_FIXPOINT_LIMIT.template().parameterNames())
                        .isEqualTo(List.of("query", "iterations")),
                () -> assertThat(PipelineCodes.QUERY_DEPTH_EXCEEDED.template().pattern())
                        .isEqualTo("query nesting exceeded the limit of {limit} while {description}"),
                () -> assertThat(PipelineCodes.QUERY_DEPTH_EXCEEDED.template().parameterNames())
                        .isEqualTo(List.of("limit", "description")),
                () -> assertThat(PipelineCodes.QUERY_FAILED.template().pattern())
                        .isEqualTo("query {query} threw {exception}: {message}"),
                () -> assertThat(PipelineCodes.QUERY_FAILED.template().parameterNames())
                        .isEqualTo(List.of("query", "exception", "message")));
    }

    @Test
    @DisplayName("argument binders render exact diagnostic text")
    void bindersRenderExactText() {
        final RuntimeException phaseFailure = new IllegalStateException("broken");
        final IOException dumpFailure = new IOException();
        final PipelineListener listener = new NamedListener();
        final IllegalArgumentException listenerFailure = new IllegalArgumentException("ignored");
        final ArtifactKey<String> key = ArtifactKey.of("ast");

        assertAll(
                () -> assertThat(render(PipelineCodes.PHASE_FAILED,
                        PipelineCodes.phaseFailure("parse", phaseFailure)))
                        .isEqualTo("phase `parse` threw `java.lang.IllegalStateException`: broken"),
                () -> assertThat(render(PipelineCodes.DUMP_FAILED,
                        PipelineCodes.dumpFailure("parse", dumpFailure)))
                        .isEqualTo("could not dump the artifact of phase `parse`: no message"),
                () -> assertThat(render(PipelineCodes.LISTENER_FAILED,
                        PipelineCodes.listenerFailure(listener, listenerFailure, "beforePhase")))
                        .isEqualTo("pipeline listener `de.splatgames.aether.nodes.pipeline."
                                + "PipelineCodesTest$NamedListener` threw `java.lang.IllegalArgumentException` "
                                + "in `beforePhase`; the listener is disabled for this run"),
                () -> assertThat(render(PipelineCodes.ARTIFACT_NOT_PRODUCED,
                        PipelineCodes.missingArtifact("lower", key)))
                        .isEqualTo("phase `lower` completed without producing artifact `ast`"));
    }

    @Test
    @DisplayName("phase failure uses the binary name of an anonymous throwable class")
    void anonymousFailureUsesBinaryName() {
        final RuntimeException failure = new RuntimeException("broken") { };
        final String rendered = render(PipelineCodes.PHASE_FAILED,
                PipelineCodes.phaseFailure("parse", failure));

        assertAll(
                () -> assertThat(failure.getClass().getSimpleName()).isEmpty(),
                () -> assertThat(rendered).contains("PipelineCodesTest$1").doesNotContain("threw :"));
    }

    @Test
    @DisplayName("argument binders reject null inputs by parameter name")
    void bindersRejectNull() {
        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> PipelineCodes.phaseFailure(null, new RuntimeException()))
                        .withMessage("phase"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> PipelineCodes.phaseFailure("p", null)).withMessage("failure"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> PipelineCodes.dumpFailure(null, new RuntimeException())).withMessage("phase"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> PipelineCodes.listenerFailure(null, new RuntimeException(), "hook"))
                        .withMessage("listener"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> PipelineCodes.missingArtifact("p", null)).withMessage("key"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> PipelineCodes.messageOf(null)).withMessage("failure"));
    }

    @Test
    @DisplayName("registry resolves declared ids case-insensitively and rejects undeclared ids")
    void registryRoundTripsDeclaredIds() {
        final CodeRegistry registry = CodeRegistry.builder().addEnum(PipelineCodes.class).build();

        for (final PipelineCodes code : PipelineCodes.values()) {
            assertAll(
                    () -> assertThat(registry.find(code.id())).isSameAs(code),
                    () -> assertThat(registry.find(code.id().toLowerCase(java.util.Locale.ROOT))).isSameAs(code));
        }
        assertAll(
                () -> assertThat(registry.find("AN0504")).isNull(),
                () -> assertThat(registry.find("AN0519")).isNull());
    }

    @Test
    @DisplayName("every non-bug code has strict bounded UTF-8 Markdown and bug codes have none")
    void explanationsAreWellFormed() throws IOException {
        for (final PipelineCodes code : PipelineCodes.values()) {
            final String explanation = CodeSpace.FRAMEWORK.explanation(code);
            if (code.defaultSeverity() == Severity.BUG) {
                assertThat(explanation).as(code.id()).isNull();
            } else {
                final byte[] bytes = resourceBytes(code.id());
                assertAll(
                        () -> assertThat(explanation).as(code.id()).isNotNull()
                                .startsWith("# " + code.id() + "\n\n"),
                        () -> assertThat(bytes).hasSizeLessThan(65_536),
                        () -> assertThat(bytes.length < 3
                                || bytes[0] != (byte) 0xEF
                                || bytes[1] != (byte) 0xBB
                                || bytes[2] != (byte) 0xBF).isTrue(),
                        () -> assertThat(bytes).doesNotContain((byte) '\r'),
                        () -> assertThat(bytes[bytes.length - 1]).isEqualTo((byte) '\n'),
                        () -> assertThat(new String(bytes, StandardCharsets.UTF_8)).isEqualTo(explanation));
            }
        }
    }

    /**
     * Binds one argument array to its code template.
     *
     * @param code the code whose template is used
     * @param arguments the complete argument array
     * @return the plain rendered message
     */
    @NotNull
    private static String render(@NotNull final PipelineCodes code, @NotNull final Arg[] arguments) {
        return code.template().bind(arguments).toPlainString();
    }

    /**
     * Reads raw bytes for one required explanation.
     *
     * @param id the framework code id
     * @return all packaged explanation bytes
     * @throws IOException if the resource cannot be read
     * @throws AssertionError if the resource is absent
     */
    @NotNull
    private static byte[] resourceBytes(@NotNull final String id) throws IOException {
        final String path = "/META-INF/aether-nodes/explain/AN/" + id + ".md";
        try (InputStream input = PipelineCodes.class.getResourceAsStream(path)) {
            if (input == null) {
                throw new AssertionError("missing explanation resource " + path);
            }
            return input.readAllBytes();
        }
    }

    /**
     * Supplies a reproducibly named listener for message-binding assertions.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class NamedListener implements PipelineListener {
    }
}
