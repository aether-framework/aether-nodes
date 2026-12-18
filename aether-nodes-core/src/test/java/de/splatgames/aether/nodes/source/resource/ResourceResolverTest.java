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

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.load.LoadProblem;
import de.splatgames.aether.nodes.source.load.LoadResult;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies the resolver interface defaults and their null contracts.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ResourceResolverTest {

    @Test
    @DisplayName("default listing refuses the operation with the stable reason")
    void defaultListIsDenied() {
        final ResourceResolver resolver = new MinimalResolver();
        final ResourceId directory = ResourceId.parse("mem:/");

        assertThat(resolver.list(directory, Cancellation.NONE))
                .isEqualTo(new ListingResult.Denied("directory listing is not supported"));
    }

    @Test
    @DisplayName("default environment lookup refuses access with the stable reason")
    void defaultEnvironmentIsDenied() {
        final ResourceResolver resolver = new MinimalResolver();

        assertThat(resolver.environment("HOME"))
                .isEqualTo(new EnvironmentValue.Denied("environment access is not granted"));
    }

    @Test
    @DisplayName("default operations reject every null non-null parameter by name")
    void defaultOperationsRejectNulls() {
        final ResourceResolver resolver = new MinimalResolver();
        final ResourceId directory = ResourceId.parse("mem:/");

        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> resolver.list(null, Cancellation.NONE))
                        .withMessage("directory"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> resolver.list(directory, null))
                        .withMessage("cancellation"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> resolver.environment(null))
                        .withMessage("name"));
    }

    /**
     * Supplies only the two abstract operations so interface defaults remain under test.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class MinimalResolver implements ResourceResolver {

        /**
         * Creates the stateless minimal resolver.
         */
        private MinimalResolver() {
        }

        /**
         * Returns an empty missing-candidate result after request validation.
         *
         * @param request the request to validate
         * @param base the unused optional base
         * @return an empty not-found result
         * @throws NullPointerException if {@code request} is {@code null}
         */
        @NotNull
        @Override
        public ResourceLookup resolve(@NotNull final String request, @Nullable final ResourceId base) {
            Objects.requireNonNull(request, "request");
            return new ResourceLookup.NotFound(List.of());
        }

        /**
         * Returns a fixed missing-file result after argument validation.
         *
         * @param resource the identity used as the problem name
         * @param cancellation the token checked before returning
         * @return the fixed missing-file result
         * @throws NullPointerException if an argument is {@code null}
         * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
         */
        @NotNull
        @Override
        public LoadResult load(@NotNull final ResourceId resource, @NotNull final Cancellation cancellation) {
            Objects.requireNonNull(resource, "resource");
            Objects.requireNonNull(cancellation, "cancellation");
            cancellation.checkCancelled();
            return new LoadResult.Failed(
                    new LoadProblem(resource.canonical(), LoadProblem.Kind.IO, -1, "no such file"), null);
        }
    }
}
