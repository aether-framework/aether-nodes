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

package de.splatgames.aether.nodes.source.resource;

import java.util.Objects;
import org.jetbrains.annotations.NotNull;

/**
 * Represents an environment value, an absent variable or a policy refusal.
 *
 * <p>The permitted set is closed forever, so callers may use an exhaustive pattern switch. An empty string is a
 * present value. All {@link Absent} instances compare structurally equal; callers do not compare them by identity.
 * Every variant is immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ResourceResolver#environment(String)
 */
public sealed interface EnvironmentValue permits EnvironmentValue.Present, EnvironmentValue.Absent,
        EnvironmentValue.Denied {

    /**
     * Carries an allowed environment variable's exact value, including an empty value.
     *
     * @param value the exact environment value
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Present(@NotNull String value) implements EnvironmentValue {

        /**
         * Rejects a null environment value.
         *
         * @throws NullPointerException if {@code value} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Present {
            Objects.requireNonNull(value, "value");
        }
    }

    /**
     * Indicates that an allowed environment variable has no value.
     *
     * <p>All instances are structurally equal; no singleton identity is promised.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Absent() implements EnvironmentValue {

        /**
         * Creates the structural absent value.
         */
        public Absent {
        }
    }

    /**
     * Records a stable reason why policy refused environment access.
     *
     * @param reason the lower-case refusal reason without a trailing period
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Denied(@NotNull String reason) implements EnvironmentValue {

        /**
         * Rejects a null refusal reason.
         *
         * @throws NullPointerException if {@code reason} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Denied {
            Objects.requireNonNull(reason, "reason");
        }
    }
}
