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

package de.splatgames.aether.nodes.driver.input;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import org.jetbrains.annotations.Nullable;

/**
 * Carries either a compiled glob or the diagnostic that rejected its pattern.
 *
 * <p>Exactly one component is non-null. Values are immutable and thread-safe.
 *
 * @param glob compiled glob, or {@code null} on failure
 * @param problem invalid-pattern diagnostic, or {@code null} on success
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Glob#compile(String)
 */
public record GlobResult(@Nullable Glob glob, @Nullable Diagnostic problem) {

    /**
     * Enforces the exclusive success-or-problem invariant.
     *
     * @throws IllegalArgumentException if both components are null or both are non-null
     */
    @SuppressWarnings("RequireJavadocComplete")
    public GlobResult {
        if ((glob == null) == (problem == null)) {
            throw new IllegalArgumentException("exactly one of glob and problem must be present");
        }
    }

    /**
     * Reports whether compilation produced a usable glob.
     *
     * @return {@code true} exactly when {@link #glob()} is non-null
     */
    public boolean isValid() {
        return this.glob != null;
    }
}
