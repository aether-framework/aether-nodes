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
import de.splatgames.aether.nodes.source.load.LoadResult;
import java.util.Objects;
import org.jetbrains.annotations.Blocking;
import org.jetbrains.annotations.CheckReturnValue;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Defines the host boundary for resolving and reading external language resources.
 *
 * <h2>Contract</h2>
 * {@link #resolve(String, ResourceId)} turns an include spelling, path or scheme form into canonical identity. Its
 * optional base is the resource containing the request, never a directory. Relative requests resolve against the
 * base's parent and never consult the working directory. Bad syntax, missing resources and policy refusals are result
 * variants rather than exceptions. A found resource exists at resolution time but may be a directory.
 *
 * <p>{@link #load(ResourceId, Cancellation)} revalidates identities rather than trusting caller-created values.
 * Missing, denied, malformed and oversized resources are {@link LoadResult.Failed} values. Cancellation is checked
 * before
 * blocking I/O and at bounded intervals while reading; a cancellation exception propagates unchanged without a partial
 * result.
 *
 * <p>{@link #list(ResourceId, Cancellation)} returns entries in strictly ascending UTF-16 code-unit name order.
 * Implementations bound scanned entries and poll cancellation at a documented interval. The default refuses listing.
 * {@link #environment(String)} distinguishes a present empty string from an absent value. Its default refuses access.
 *
 * <p>Every method rejects null for non-null parameters and never returns null. Implementations may be supplied by
 * applications and may be called by applications; future interface methods are added only as default methods.
 *
 * <h2>Thread safety</h2>
 * Implementations must be thread-safe because one compilation may call a resolver concurrently from several threads.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ResourceResolvers
 * @see ResourceSnapshot
 */
public interface ResourceResolver {

    /**
     * Resolves a language-level request to canonical resource identity.
     *
     * @param request the include spelling, absolute path or resolver-specific scheme form
     * @param base the resource containing the request, or {@code null} for an absolute or search-path request
     * @return a found identity, attempted candidates, policy refusal or validation failure
     * @throws NullPointerException if {@code request} is {@code null}
     */
    @NotNull
    @Blocking
    @CheckReturnValue
    ResourceLookup resolve(@NotNull final String request, @Nullable final ResourceId base);

    /**
     * Reads and decodes an identified resource under the implementation's policy.
     *
     * @param resource the canonical identity to revalidate and load
     * @param cancellation the cooperative cancellation token
     * @return decoded text or a loading problem
     * @throws NullPointerException if {@code resource} or {@code cancellation} is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    @Blocking
    @CheckReturnValue
    LoadResult load(@NotNull final ResourceId resource, @NotNull final Cancellation cancellation);

    /**
     * Lists immediate entries of an identified directory.
     *
     * <p>The default implementation refuses listing. Successful implementations return entries in strictly ascending
     * {@link String#compareTo(String)} name order. A listing limit counts scanned entries, including entries later
     * omitted by policy, so work remains bounded.
     *
     * @param directory the canonical directory identity to revalidate and list
     * @param cancellation the cooperative cancellation token
     * @return a sorted listing, policy refusal or listing failure
     * @throws NullPointerException if {@code directory} or {@code cancellation} is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    @Blocking
    @CheckReturnValue
    default ListingResult list(@NotNull final ResourceId directory, @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(directory, "directory");
        Objects.requireNonNull(cancellation, "cancellation");
        return new ListingResult.Denied("directory listing is not supported");
    }

    /**
     * Reads one environment variable through the resolver's allow-list.
     *
     * <p>The default implementation refuses environment access. The operation has no cancellation parameter because it
     * is a constant-time lookup.
     *
     * @param name the exact case-sensitive environment variable name
     * @return the present value, absence or policy refusal
     * @throws NullPointerException if {@code name} is {@code null}
     */
    @NotNull
    @CheckReturnValue
    default EnvironmentValue environment(@NotNull final String name) {
        Objects.requireNonNull(name, "name");
        return new EnvironmentValue.Denied("environment access is not granted");
    }
}
