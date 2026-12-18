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
import de.splatgames.aether.nodes.source.text.SourceText;
import java.nio.file.Path;
import java.util.Map;
import java.util.Objects;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

/**
 * Creates built-in immutable and thread-safe resource resolvers.
 *
 * <p>The file-system resolver enforces an explicit sandbox policy. The directory convenience grants one root but keeps
 * listing and environment access denied. The in-memory resolver performs no host I/O. The overlay resolver replaces
 * selected loads and delegates other capabilities. The deny-all resolver grants nothing, and a resource snapshot
 * memoizes one answer per operation key.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ResourceResolver
 * @see ResourcePolicy
 * @see ResourceSnapshot
 */
public final class ResourceResolvers {

    /**
     * Prevents construction of the static factory container.
     *
     * @throws AssertionError always
     */
    private ResourceResolvers() {
        throw new AssertionError("no instances");
    }

    /**
     * Creates a file-system resolver enforcing the supplied immutable policy.
     *
     * <p>Resolution and loading accept only {@code file:} identities under an allowed root and revalidate symbolic-link
     * policy for every operation. Listing and environment access require their explicit grants. The returned resolver
     * is immutable and thread-safe.
     *
     * @param policy the sandbox and source-loading policy
     * @return a new file-system resolver
     * @throws NullPointerException if {@code policy} is {@code null}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public static ResourceResolver fileSystem(@NotNull final ResourcePolicy policy) {
        return new FileSystemResolver(Objects.requireNonNull(policy, "policy"));
    }

    /**
     * Creates a file-system resolver granting one root with all other policy defaults.
     *
     * <p>Directory listing and environment access remain denied. Requests may be absolute file-system paths or relative
     * to a containing file; a relative request with no base is invalid.
     *
     * <!-- @formatter:off -->
     * {@snippet lang=java id=readFromDirectory :
     * final ResourceResolver resolver = ResourceResolvers.directory(root);
     * final ResourceLookup lookup = resolver.resolve(root.resolve("config/app.cfg").toString(), null);
     * final ResourceId id = switch (lookup) {
     *     case ResourceLookup.Found found -> found.resource();
     *     case ResourceLookup.NotFound missing -> throw new IllegalStateException(missing.tried().toString());
     *     case ResourceLookup.Denied denied -> throw new IllegalStateException(denied.reason());
     *     case ResourceLookup.Invalid invalid -> throw new IllegalArgumentException(invalid.reason());
     * };
     * final LoadResult result = resolver.load(id, Cancellation.NONE);
     * return switch (result) {
     *     case LoadResult.Loaded loaded -> loaded.text().asString();
     *     case LoadResult.Failed failed -> failed.problem().detail();
     * };
     * }
     * <!-- @formatter:on -->
     *
     * @param root the absolute root to grant
     * @return a new file-system resolver
     * @throws NullPointerException if {@code root} is {@code null}
     * @throws IllegalArgumentException if {@code root} is relative or not on the default file provider
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public static ResourceResolver directory(@NotNull final Path root) {
        Objects.requireNonNull(root, "root");
        return fileSystem(ResourcePolicy.builder().allowRoot(root).build());
    }

    /**
     * Creates a resolver over immutable decoded text indexed by absolute in-memory paths.
     *
     * <p>Keys begin with {@code '/'} and normalize to {@code mem:/} identities. Resolution and loading never touch the
     * file system. Listing and environment access use the interface defaults and are denied. The source loader byte
     * limit does not apply because values are already decoded. The returned resolver is immutable and thread-safe.
     *
     * @param files absolute in-memory paths mapped to exact decoded text
     * @return a new in-memory resolver
     * @throws NullPointerException if {@code files}, a key or a value is {@code null}
     * @throws IllegalArgumentException if a key is invalid or collides after normalization
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public static ResourceResolver inMemory(@NotNull final Map<String, String> files) {
        return new InMemoryResolver(Objects.requireNonNull(files, "files"));
    }

    /**
     * Creates a resolver that loads selected canonical identities from caller-supplied text.
     *
     * <p>Overlay text deliberately bypasses fallback sandbox checks because it is trusted caller input. Resolution asks
     * the fallback first and searches overlay identities only after not-found. Listing and environment access delegate
     * unchanged, and listings do not include overlay-only resources. The inputs are copied; the returned resolver is
     * immutable and thread-safe when the fallback satisfies the resolver contract.
     *
     * <!-- @formatter:off -->
     * {@snippet lang=java id=overlayUnsavedBuffer :
     * final ResourceId id = ResourceId.parse("mem:/editor.cfg");
     * final SourceText unsaved = SourceText.of("editor.cfg", "port = 8080");
     * final ResourceResolver resolver = ResourceResolvers.overlay(Map.of(id, unsaved), fallback);
     * final LoadResult.Loaded loaded = (LoadResult.Loaded) resolver.load(id, Cancellation.NONE);
     * return loaded.text().asString();
     * }
     * <!-- @formatter:on -->
     *
     * @param texts canonical identities mapped to trusted immutable text
     * @param fallback the resolver for every non-overlaid operation
     * @return a new overlay resolver
     * @throws NullPointerException if an argument, key or value is {@code null}
     */
    @NotNull
    @Contract(value = "_, _ -> new", pure = true)
    public static ResourceResolver overlay(@NotNull final Map<ResourceId, SourceText> texts,
                                           @NotNull final ResourceResolver fallback) {
        return new OverlayResolver(texts, fallback);
    }

    /**
     * Returns the shared resolver that refuses every capability without host I/O.
     *
     * @return the shared deny-all resolver
     */
    @NotNull
    @Contract(pure = true)
    public static ResourceResolver denyAll() {
        return DenyAllResolver.INSTANCE;
    }

    /**
     * Creates a new per-run memoizing view of a resolver.
     *
     * <p>A new snapshot is always created, including when {@code delegate} is already a snapshot. A caller wishing to
     * reuse an existing snapshot tests {@code delegate instanceof ResourceSnapshot} before invoking the factory.
     *
     * @param delegate the resolver whose answers are memoized
     * @return a new independent snapshot
     * @throws NullPointerException if {@code delegate} is {@code null}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public static ResourceSnapshot snapshot(@NotNull final ResourceResolver delegate) {
        return new ResourceSnapshot(Objects.requireNonNull(delegate, "delegate"));
    }
}
