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

import de.splatgames.aether.nodes.diagnostic.code.internal.CodeGrammar;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Declares policy metadata for a diagnostic code that callers can configure as a lint.
 *
 * <p>Names use lower-case ASCII words separated by single hyphens and contain at most 64 UTF-16 units. A group uses
 * the same grammar and must differ from the lint name. Instances are immutable and thread-safe.
 *
 * @param name the stable lint name
 * @param defaultLevel the default level, never {@link LintLevel#FORBID}
 * @param group the optional group name
 * @author Erik Pförtner
 * @since 0.1.0
 * @see DiagnosticCode#lint()
 */
public record LintInfo(@NotNull String name, @NotNull LintLevel defaultLevel, @Nullable String group) {

    /**
     * Validates the lint name, optional group and configurable default level.
     *
     * @throws NullPointerException if {@code name} or {@code defaultLevel} is {@code null}
     * @throws IllegalArgumentException if a name violates its grammar, the level is {@code FORBID}, or the group is
     *         equal to the lint name
     */
    @SuppressWarnings("RequireJavadocComplete")
    public LintInfo {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(defaultLevel, "defaultLevel");
        if (!CodeGrammar.isLintName(name)) {
            throw new IllegalArgumentException("invalid lint name: " + name);
        }
        if (group != null && !CodeGrammar.isLintName(group)) {
            throw new IllegalArgumentException("invalid lint group: " + group);
        }
        if (defaultLevel == LintLevel.FORBID) {
            throw new IllegalArgumentException("a lint's default level is never FORBID: " + name);
        }
        if (name.equals(group)) {
            throw new IllegalArgumentException("lint group must differ from lint name: " + name);
        }
    }
}
