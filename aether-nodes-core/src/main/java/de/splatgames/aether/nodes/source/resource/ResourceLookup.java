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

import de.splatgames.aether.nodes.source.ResourceId;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * Represents the outcome of resolving one language-level resource request.
 *
 * <p>The permitted set is closed forever, so callers may use an exhaustive pattern switch. {@link Found} identifies an
 * existing resource, {@link NotFound} retains the canonical candidates in probe order, {@link Denied} records a policy
 * refusal and {@link Invalid} records a request that cannot name a resource. All variants are immutable and
 * thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ResourceResolver#resolve(String, ResourceId)
 */
public sealed interface ResourceLookup permits ResourceLookup.Found, ResourceLookup.NotFound,
        ResourceLookup.Denied, ResourceLookup.Invalid {

    /**
     * Identifies the canonical existing resource selected by resolution.
     *
     * <p>The resource may be a directory; regular-file validation belongs to loading.
     *
     * @param resource the canonical existing resource
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Found(@NotNull ResourceId resource) implements ResourceLookup {

        /**
         * Rejects a null resource identity.
         *
         * @throws NullPointerException if {@code resource} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Found {
            Objects.requireNonNull(resource, "resource");
        }
    }

    /**
     * Records canonical candidates that did not exist.
     *
     * <p>Candidates remain in resolver probe order. The list may be empty and is copied defensively.
     *
     * @param tried the canonical candidate strings in probe order
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record NotFound(@NotNull @Unmodifiable List<String> tried) implements ResourceLookup {

        /**
         * Copies and validates the candidate list.
         *
         * @throws NullPointerException if {@code tried} or one of its elements is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public NotFound {
            tried = List.copyOf(tried);
        }
    }

    /**
     * Records a stable reason why sandbox policy refused the request.
     *
     * @param reason the lower-case refusal reason without a trailing period
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Denied(@NotNull String reason) implements ResourceLookup {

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

    /**
     * Records a stable reason why the request cannot name a resource.
     *
     * @param reason the lower-case validation reason without a trailing period
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Invalid(@NotNull String reason) implements ResourceLookup {

        /**
         * Rejects a null validation reason.
         *
         * @throws NullPointerException if {@code reason} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Invalid {
            Objects.requireNonNull(reason, "reason");
        }
    }
}
