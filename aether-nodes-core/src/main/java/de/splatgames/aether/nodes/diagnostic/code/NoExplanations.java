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

package de.splatgames.aether.nodes.diagnostic.code;

import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Gives the no-explanations source a stable identity and deterministic string form.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class NoExplanations implements ExplanationSource {

    /**
     * Shared source returned by the public factory.
     */
    @NotNull
    static final NoExplanations INSTANCE = new NoExplanations();

    /**
     * Restricts construction to the eager singleton.
     */
    private NoExplanations() {
    }

    /**
     * Rejects a null code and otherwise reports that no explanation exists.
     *
     * @param code the code being queried
     * @return always {@code null}
     * @throws NullPointerException if {@code code} is {@code null}
     */
    @Nullable
    @Override
    @Contract(pure = true)
    public String find(@NotNull final DiagnosticCode code) {
        Objects.requireNonNull(code, "code");
        return null;
    }

    /**
     * Returns a stable public factory expression.
     *
     * @return {@code ExplanationSource.none()}
     */
    @NotNull
    @Override
    public String toString() {
        return "ExplanationSource.none()";
    }
}
