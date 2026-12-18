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

package de.splatgames.aether.nodes.diagnostic.render;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import de.splatgames.aether.nodes.source.SourceMap;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.Objects;
import org.jetbrains.annotations.Blocking;
import org.jetbrains.annotations.NotNull;

/**
 * Writes complete deterministic text renderings of diagnostics.
 *
 * <p>Every {@link #render(Diagnostic, SourceMap, Appendable)} call writes the terminating {@code \n}. Implementations
 * use only {@code \n}, never the platform line separator. The supplied source map must be the lineage that produced all
 * spans; dense ids cannot reveal a span accidentally supplied from another lineage.
 *
 * <h2>Malformed input</h2>
 * Implementations accept unknown units, removed units, out-of-range spans, split surrogate pairs, huge lines and bidi
 * formatting without failing. They degrade to explicit unknown, invalid or absent locations. An {@link IOException}
 * comes only from the target appendable. Implementations state whether exceptions from user callbacks propagate or are
 * isolated as renderer failures.
 *
 * <h2>Extension and thread safety</h2>
 * Users may both implement and call the interface. Future operations are added only as default methods. Implementations
 * state their own sharing rules; the bundled short and raw renderers are immutable and thread-safe. HumanRenderer is
 * the default human-readable implementation and follows the same sharing contract.
 *
 * <h2>Performance</h2>
 * {@link #renderAll(DiagnosticList, SourceMap, Appendable)} performs one linear pass in list order. No cancellation
 * overload is offered because diagnostic rendering has no control-module dependency; work is linear in the number of
 * diagnostics multiplied by each implementation's documented per-diagnostic work.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see HumanRenderer
 * @see ShortRenderer
 * @see RawRenderer
 */
public interface DiagnosticRenderer {

    /**
     * Writes one complete diagnostic including its terminating LF.
     *
     * @param diagnostic the immutable diagnostic to render
     * @param sources the source-map lineage that owns the diagnostic spans
     * @param out the appendable receiving deterministic text
     * @throws NullPointerException if an argument is {@code null}
     * @throws IOException if {@code out} rejects a write
     */
    @Blocking
    void render(@NotNull final Diagnostic diagnostic, @NotNull final SourceMap sources,
                @NotNull final Appendable out) throws IOException;

    /**
     * Renders a list by calling {@link #render(Diagnostic, SourceMap, Appendable)} in stable list order.
     *
     * <p>An empty list writes nothing. The default performs no buffering and stops at the first propagated exception.
     *
     * @param diagnostics the ordered diagnostic list
     * @param sources the source-map lineage that owns every diagnostic span
     * @param out the appendable receiving deterministic text
     * @throws NullPointerException if an argument is {@code null}
     * @throws IOException if {@code out} rejects a write
     */
    @Blocking
    default void renderAll(@NotNull final DiagnosticList diagnostics, @NotNull final SourceMap sources,
                           @NotNull final Appendable out) throws IOException {
        Objects.requireNonNull(diagnostics, "diagnostics");
        Objects.requireNonNull(sources, "sources");
        Objects.requireNonNull(out, "out");
        for (final Diagnostic diagnostic : diagnostics) {
            this.render(diagnostic, sources, out);
        }
    }

    /**
     * Renders an ordered diagnostic list into a newly allocated string.
     *
     * @param diagnostics the ordered diagnostic list
     * @param sources the source-map lineage that owns every diagnostic span
     * @return the complete rendering, or the empty string for an empty list
     * @throws NullPointerException if {@code diagnostics} or {@code sources} is {@code null}
     * @throws UncheckedIOException if an implementation reports an {@link IOException} while writing the builder
     */
    @NotNull
    default String renderToString(@NotNull final DiagnosticList diagnostics, @NotNull final SourceMap sources) {
        Objects.requireNonNull(diagnostics, "diagnostics");
        Objects.requireNonNull(sources, "sources");
        final StringBuilder result = new StringBuilder();
        try {
            this.renderAll(diagnostics, sources, result);
        } catch (final IOException exception) {
            throw new UncheckedIOException("diagnostic renderer failed while writing a string", exception);
        }
        return result.toString();
    }
}
