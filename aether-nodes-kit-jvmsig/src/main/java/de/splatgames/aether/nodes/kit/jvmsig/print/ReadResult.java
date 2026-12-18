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

package de.splatgames.aether.nodes.kit.jvmsig.print;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Carries exactly one successful method value or one first-failure description.
 *
 * @param method successfully read method, or {@code null}
 * @param failure first failure, or {@code null}
 * @author Erik Pförtner
 * @since 0.1.0
 */
record ReadResult(@Nullable ReadMethod method, @Nullable ReadFailure failure) {

    /**
     * Enforces the exclusive success-or-failure state.
     *
     * @param method successfully read method, or {@code null}
     * @param failure first failure, or {@code null}
     * @throws IllegalArgumentException if both components are null or both are non-null
     */
    ReadResult(@Nullable final ReadMethod method, @Nullable final ReadFailure failure) {
        if ((method == null) == (failure == null)) {
            throw new IllegalArgumentException("exactly one signature read result component must be present");
        }
        this.method = method;
        this.failure = failure;
    }

    /**
     * Creates a successful read result.
     *
     * @param method read method shape
     * @return a new success value
     * @throws NullPointerException if {@code method} is {@code null}
     */
    @NotNull
    static ReadResult success(@NotNull final ReadMethod method) {
        return new ReadResult(Objects.requireNonNull(method, "method"), null);
    }

    /**
     * Creates a failed read result.
     *
     * @param failure first failure
     * @return a new failure value
     * @throws NullPointerException if {@code failure} is {@code null}
     */
    @NotNull
    static ReadResult failure(@NotNull final ReadFailure failure) {
        return new ReadResult(null, Objects.requireNonNull(failure, "failure"));
    }
}
