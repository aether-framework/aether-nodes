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
import org.jetbrains.annotations.NotNull;

/**
 * Implements the allocation-free shared sink used when no external delivery is requested.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class DiscardingSink implements DiagnosticSink {

    /**
     * Shared stateless instance.
     */
    @NotNull
    static final DiscardingSink INSTANCE = new DiscardingSink();

    /**
     * Prevents additional instances of the stateless sink.
     */
    private DiscardingSink() {
    }

    /**
     * Intentionally ignores an accepted diagnostic.
     *
     * @param diagnostic the ignored diagnostic
     * @throws NullPointerException if {@code diagnostic} is {@code null}
     */
    @Override
    public void accept(@NotNull final Diagnostic diagnostic) {
        Objects.requireNonNull(diagnostic, "diagnostic");
    }

    /**
     * Names the public factory that supplies the instance.
     *
     * @return a stable descriptive string
     */
    @NotNull
    @Override
    public String toString() {
        return "DiagnosticSink.discarding()";
    }
}
