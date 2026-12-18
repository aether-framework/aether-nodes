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

package de.splatgames.aether.nodes.examples.conf;

import de.splatgames.aether.nodes.control.Budget;
import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.kit.config.ResolvedConfig;
import de.splatgames.aether.nodes.kit.config.ResolvedEntry;
import de.splatgames.aether.nodes.preprocess.PreprocessRequest;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.resource.ResourceResolvers;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.StringJoiner;

/**
 * Provides compact checking fixtures shared by the configuration example tests.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ConfFixtures {

    /**
     * In-memory include contents read from the runnable {@code conf-project} fixture.
     */
    @NotNull
    static final Map<String, String> INCLUDES = readIncludes();

    /**
     * Prevents construction of the fixture namespace.
     */
    private ConfFixtures() {
    }

    /**
     * Reads include fixtures shared by in-memory and command-line configuration checks.
     *
     * @return immutable include contents keyed by canonical in-memory paths
     * @throws UncheckedIOException if a committed fixture cannot be read
     */
    @NotNull
    private static Map<String, String> readIncludes() {
        final Path directory = Path.of("src/test/resources/examples/conf-project");
        try {
            return Map.of(
                    "/defaults.conf", Files.readString(directory.resolve("defaults.conf"), StandardCharsets.UTF_8),
                    "/broken.conf", Files.readString(directory.resolve("broken.conf"), StandardCharsets.UTF_8),
                    "/loop.conf", Files.readString(directory.resolve("loop.conf"), StandardCharsets.UTF_8));
        } catch (final IOException exception) {
            throw new UncheckedIOException("cannot read the conf-project fixtures", exception);
        }
    }

    /**
     * Checks one source string with the standard in-memory includes.
     *
     * @param text complete root source text
     * @return sources, root, finished diagnostics and resolved configuration
     */
    @NotNull
    static Checked check(@NotNull final String text) {
        Objects.requireNonNull(text, "text");
        final SourceMap sources = SourceMap.create(ConfLanguage.LANGUAGE.sourceLimits());
        final SourceUnit root = sources.addRoot(
                SourceText.of("app.conf", text), ResourceId.parse("mem:/app.conf"));
        final Diagnostics diagnostics = ConfLanguage.LANGUAGE.newDiagnostics();
        final ResolvedConfig config = ConfCheck.check(
                root,
                ResourceResolvers.inMemory(INCLUDES),
                Budget.defaults(),
                diagnostics,
                Cancellation.NONE);
        return new Checked(sources, root, diagnostics.finish(), config);
    }

    /**
     * Expands one root string with the standard in-memory include fixtures.
     *
     * <p>Uses the same direct preprocessing setup exercised by {@link ConfCheckTest}.
     *
     * @param text complete root source text
     * @return expanded source text before lexing and parsing
     * @throws NullPointerException if {@code text} is {@code null}
     */
    @NotNull
    static String expanded(@NotNull final String text) {
        Objects.requireNonNull(text, "text");
        final SourceMap sources = SourceMap.create(ConfLanguage.LANGUAGE.sourceLimits());
        final SourceUnit root = sources.addRoot(
                SourceText.of("app.conf", text), ResourceId.parse("mem:/app.conf"));
        final Diagnostics diagnostics = ConfLanguage.LANGUAGE.newDiagnostics();
        final String expanded = ConfCheck.PREPROCESSOR.run(PreprocessRequest.of(root, diagnostics)
                        .withResolver(ResourceResolvers.inMemory(INCLUDES)))
                .output().text().asString();
        diagnostics.finish();
        return expanded;
    }

    /**
     * Summarizes diagnostic multiplicity and resolved entries for meaning comparisons.
     *
     * @param text complete source text
     * @return deterministic code and entry summary
     */
    @NotNull
    static String summary(@NotNull final String text) {
        final Checked checked = check(Objects.requireNonNull(text, "text"));
        final StringJoiner result = new StringJoiner(" ");
        for (final String code : checked.codes()) {
            result.add(code);
        }
        final StringBuilder entries = new StringBuilder();
        for (final ResolvedEntry entry : checked.config().entries()) {
            entries.append(entry.path()).append('=').append(entry.value()).append(';');
        }
        return result + "|" + entries;
    }

    /**
     * Holds one completed check and renders it through the language facade.
     *
     * @param sources source lineage containing physical and expanded units
     * @param root physical root unit
     * @param diagnostics finished ordered diagnostics
     * @param config resolved configuration
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Checked(@NotNull SourceMap sources, @NotNull SourceUnit root, @NotNull DiagnosticList diagnostics,
                   @NotNull ResolvedConfig config) {

        /**
         * Validates required fixture components.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        Checked {
            Objects.requireNonNull(sources, "sources");
            Objects.requireNonNull(root, "root");
            Objects.requireNonNull(diagnostics, "diagnostics");
            Objects.requireNonNull(config, "config");
        }

        /**
         * Renders finished diagnostics in the human theme.
         *
         * @return complete rendered diagnostic text
         */
        @NotNull
        String render() {
            return ConfLanguage.LANGUAGE.render(this.diagnostics, this.sources);
        }

        /**
         * Returns one diagnostic code id per diagnostic in order.
         *
         * @return unmodifiable ordered ids preserving duplicates
         */
        @NotNull
        @Unmodifiable
        List<String> codes() {
            final List<String> result = new ArrayList<>();
            for (final Diagnostic diagnostic : this.diagnostics.all()) {
                result.add(Objects.requireNonNull(diagnostic.code()).id());
            }
            return List.copyOf(result);
        }
    }

    /**
     * Requests cancellation from a configured polling call onward.
     *
     * <p>The fake is single-threaded and intentionally non-sticky after integer overflow is irrelevant to its bounded
     * tests.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    static final class CountingCancellation implements Cancellation {

        /**
         * Poll number at which cancellation begins.
         */
        private final int at;

        /**
         * Number of completed polls.
         */
        private int polls;

        /**
         * Creates a counting token.
         *
         * @param at positive first cancelling poll
         * @throws IllegalArgumentException if {@code at} is not positive
         */
        CountingCancellation(final int at) {
            if (at <= 0) {
                throw new IllegalArgumentException("at must be positive: " + at);
            }
            this.at = at;
        }

        /**
         * Advances the poll count and compares it with the threshold.
         *
         * @return whether this and subsequent bounded polls request cancellation
         */
        @Override
        public boolean isCancelled() {
            this.polls++;
            return this.polls >= this.at;
        }

        /**
         * Returns the number of completed polls.
         *
         * @return non-negative poll count
         */
        int polls() {
            return this.polls;
        }
    }
}
