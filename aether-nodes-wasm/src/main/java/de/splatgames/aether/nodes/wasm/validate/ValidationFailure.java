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

package de.splatgames.aether.nodes.wasm.validate;

import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Carries one bounded validation detail from instruction checking to the nearest expression boundary.
 *
 * <p>The exception is stackless because invalid module content is an expected result path. It never crosses the public
 * validation boundary.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ValidationFailure extends RuntimeException {

    /**
     * Serialization compatibility identifier.
     */
    private static final long serialVersionUID = 1L;

    /**
     * Stable bounded detail turned into a diagnostic argument.
     */
    @NotNull
    private final String detail;

    /**
     * Creates one stackless expression-local failure.
     *
     * @param detail the bounded failure detail
     * @throws NullPointerException if {@code detail} is {@code null}
     */
    ValidationFailure(@NotNull final String detail) {
        super(Objects.requireNonNull(detail, "detail"), null, false, false);
        this.detail = detail;
    }

    /**
     * Returns the detail that becomes part of AN0756 or AN0757.
     *
     * @return the stable bounded detail
     */
    @NotNull
    String detail() {
        return this.detail;
    }
}
