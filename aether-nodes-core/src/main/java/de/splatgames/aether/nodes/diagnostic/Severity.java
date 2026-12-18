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

package de.splatgames.aether.nodes.diagnostic;

import de.splatgames.aether.nodes.diagnostic.code.LintLevel;
import java.util.Objects;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

/**
 * Classifies the importance of a diagnostic in increasing declaration order.
 *
 * <p>The declaration order is part of the API and is used by {@link #isAtLeast(Severity)}. Error and bug severities
 * both stop a successful result. The enum is immutable, thread-safe and frozen; no constants are added after the first
 * release.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see LintLevel
 */
public enum Severity {

    /**
     * Offers a low-priority improvement without indicating incorrect input.
     */
    HINT,

    /**
     * Communicates noteworthy information without indicating incorrect input.
     */
    INFO,

    /**
     * Reports suspicious input that remains processable.
     */
    WARNING,

    /**
     * Reports invalid input or a failed operation.
     */
    ERROR,

    /**
     * Reports an internal framework or language implementation defect.
     */
    BUG;

    /**
     * Reports whether this severity is at least as important as another severity.
     *
     * @param other the severity to compare against
     * @return {@code true} when this constant is declared at or after {@code other}
     * @throws NullPointerException if {@code other} is {@code null}
     */
    @Contract(pure = true)
    @SuppressWarnings("EnumOrdinal")
    public boolean isAtLeast(@NotNull final Severity other) {
        Objects.requireNonNull(other, "other");
        return this.ordinal() >= other.ordinal();
    }

    /**
     * Reports whether the severity prevents a successful result.
     *
     * @return {@code true} for {@link #ERROR} and {@link #BUG}
     */
    @Contract(pure = true)
    public boolean isError() {
        return this == ERROR || this == BUG;
    }

    /**
     * Returns the stable lower-case header used by diagnostic renderers.
     *
     * @return {@code hint}, {@code info}, {@code warning}, {@code error} or {@code internal error}
     */
    @NotNull
    @Contract(pure = true)
    public String label() {
        return switch (this) {
            case HINT -> "hint";
            case INFO -> "info";
            case WARNING -> "warning";
            case ERROR -> "error";
            case BUG -> "internal error";
        };
    }
}
