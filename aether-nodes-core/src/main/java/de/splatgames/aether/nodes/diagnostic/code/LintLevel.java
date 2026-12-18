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

import de.splatgames.aether.nodes.diagnostic.Severity;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.Nullable;

/**
 * Selects whether a lint is suppressed, warned about or rejected.
 *
 * <p>The enum is immutable, thread-safe and frozen; no constants are added after the first release. A lint's declared
 * default never uses {@link #FORBID}; that level is reserved for a policy that callers may not override.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see LintInfo
 */
public enum LintLevel {

    /**
     * Suppresses the lint diagnostic.
     */
    ALLOW,

    /**
     * Emits the lint as a warning.
     */
    WARN,

    /**
     * Emits the lint as an error while allowing a later policy to lower it.
     */
    DENY,

    /**
     * Emits the lint as an error and prevents a later policy from lowering it.
     */
    FORBID;

    /**
     * Returns the severity produced by the level.
     *
     * @return {@code null} for {@link #ALLOW}, {@link Severity#WARNING} for {@link #WARN}, or
     *         {@link Severity#ERROR} for {@link #DENY} and {@link #FORBID}
     */
    @Nullable
    @Contract(pure = true)
    public Severity severity() {
        return switch (this) {
            case ALLOW -> null;
            case WARN -> Severity.WARNING;
            case DENY, FORBID -> Severity.ERROR;
        };
    }
}
