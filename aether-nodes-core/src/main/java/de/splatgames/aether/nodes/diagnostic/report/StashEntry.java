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
 * Retains one policy-mapped diagnostic and its independently invalidatable proof scope until flush or theft.
 *
 * @param diagnostic the deferred diagnostic
 * @param scope the scope vouched while the entry remains stashed or is flushed
 * @author Erik Pförtner
 * @since 0.1.0
 */
record StashEntry(@NotNull Diagnostic diagnostic, @NotNull ProofScope scope) {

    /**
     * Rejects null deferred state.
     *
     * @throws NullPointerException if a component is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    StashEntry {
        Objects.requireNonNull(diagnostic, "diagnostic");
        Objects.requireNonNull(scope, "scope");
    }
}
