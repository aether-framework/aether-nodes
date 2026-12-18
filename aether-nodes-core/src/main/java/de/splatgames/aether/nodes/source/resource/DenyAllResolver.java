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
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Implements the shared resolver that refuses every resource operation.
 *
 * <p>The named implementation keeps denial behaviour inspectable in stack traces while exposing only the
 * {@link ResourceResolver} interface from the public factory.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ResourceResolvers#denyAll()
 */
final class DenyAllResolver implements ResourceResolver {

    /**
     * Shared stateless resolver instance.
     */
    @NotNull
    static final DenyAllResolver INSTANCE = new DenyAllResolver();

    /**
     * Prevents additional instances of the stateless resolver.
     */
    private DenyAllResolver() {
    }

    /**
     * Refuses every syntactically supplied request without probing any host resource.
     *
     * @param request the request that is refused
     * @param base the optional containing resource, ignored after validation
     * @return the stable policy refusal
     * @throws NullPointerException if {@code request} is {@code null}
     */
    @NotNull
    @Override
    public ResourceLookup resolve(@NotNull final String request, @Nullable final ResourceId base) {
        Objects.requireNonNull(request, "request");
        return new ResourceLookup.Denied("resource access is not permitted");
    }

    /**
     * Refuses every identified resource as an I/O-shaped loading failure.
     *
     * @param resource the identity whose canonical spelling becomes the problem name
     * @param cancellation the cancellation token checked before producing a result
     * @return a policy failure without replacement text
     * @throws NullPointerException if {@code resource} or {@code cancellation} is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    @Override
    public LoadResult load(@NotNull final ResourceId resource, @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(resource, "resource");
        Objects.requireNonNull(cancellation, "cancellation");
        cancellation.checkCancelled();
        final LoadProblem problem = new LoadProblem(resource.canonical(), LoadProblem.Kind.IO, -1,
                "resource access is not permitted");
        return new LoadResult.Failed(problem, null);
    }
}
