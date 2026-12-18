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
import java.util.Objects;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

/**
 * Receives accepted diagnostics synchronously in deterministic acceptance order.
 *
 * <p>A collector invokes the sink once for each delivered diagnostic and always on the collector's thread. If an
 * implementation throws, the exception reaches the emitting caller after the diagnostic has been counted and retained.
 * Implementations choose their own thread-safety policy.
 *
 * <h2>Streaming collection</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=streamingSink :
 * final List<String> messages = new ArrayList<>();
 * final Diagnostics diagnostics = Diagnostics.builder()
 *         .sink(diagnostic -> messages.add(diagnostic.message().toPlainString()))
 *         .retain(false)
 *         .build();
 * diagnostics.error("missing input");
 * diagnostics.finish();
 * return messages;
 * }
 * <!-- @formatter:on -->
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Diagnostics.Builder#sink(DiagnosticSink)
 */
@FunctionalInterface
public interface DiagnosticSink {

    /**
     * Accepts one diagnostic on the owning collector's thread.
     *
     * @param diagnostic the accepted immutable diagnostic
     * @throws NullPointerException if an implementation rejects a {@code null} diagnostic
     */
    void accept(@NotNull final Diagnostic diagnostic);

    /**
     * Returns the shared sink that intentionally ignores every diagnostic.
     *
     * @return the shared stateless discarding sink
     */
    @NotNull
    @Contract(pure = true)
    static DiagnosticSink discarding() {
        return DiscardingSink.INSTANCE;
    }

    /**
     * Returns a sink that invokes this sink and then {@code next} for each diagnostic.
     *
     * <p>If this sink throws, the second sink is not called. If the second sink throws, its exception propagates after
     * this sink has completed.
     *
     * @param next the sink invoked second
     * @return a new ordered sink composition
     * @throws NullPointerException if {@code next} is {@code null}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    default DiagnosticSink andThen(@NotNull final DiagnosticSink next) {
        Objects.requireNonNull(next, "next");
        return diagnostic -> {
            Objects.requireNonNull(diagnostic, "diagnostic");
            this.accept(diagnostic);
            next.accept(diagnostic);
        };
    }
}
