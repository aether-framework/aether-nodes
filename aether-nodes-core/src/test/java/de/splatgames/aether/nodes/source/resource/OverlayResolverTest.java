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
import de.splatgames.aether.nodes.source.text.SourceText;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies overlay precedence, resolution fallback and capability delegation.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class OverlayResolverTest {

    @Test
    @DisplayName("overlay text wins over different fallback bytes and the input map is copied")
    void overlayWinsAndCopiesInput() {
        final ResourceId id = ResourceId.parse("mem:/a.cfg");
        final SourceText overlayText = SourceText.of("editor", "overlay");
        final SourceText fallbackText = SourceText.of("disk", "fallback");
        final RecordingResolver fallback = recording(
                new ResourceLookup.Found(id),
                new LoadResult.Loaded(fallbackText, StandardCharsets.UTF_8, false));
        final Map<ResourceId, SourceText> mutable = new HashMap<>();
        mutable.put(id, overlayText);
        final ResourceResolver resolver = ResourceResolvers.overlay(mutable, fallback);
        mutable.clear();

        final LoadResult.Loaded loaded = (LoadResult.Loaded) resolver.load(id, Cancellation.NONE);

        assertAll(
                () -> assertThat(loaded.text()).isSameAs(overlayText),
                () -> assertThat(loaded.charset()).isEqualTo(StandardCharsets.UTF_8),
                () -> assertThat(loaded.replacedMalformedInput()).isFalse(),
                () -> assertThat(fallback.loadCalls).isZero());
    }

    @Test
    @DisplayName("non-overlaid loads delegate unchanged")
    void missingOverlayDelegatesLoad() {
        final ResourceId id = ResourceId.parse("mem:/a.cfg");
        final LoadResult fallbackResult = new LoadResult.Failed(
                new LoadProblem("mem:/a.cfg", LoadProblem.Kind.IO, -1, "no such file"), null);
        final RecordingResolver fallback = recording(new ResourceLookup.NotFound(List.of()), fallbackResult);
        final ResourceResolver resolver = ResourceResolvers.overlay(Map.of(), fallback);

        final LoadResult actual = resolver.load(id, Cancellation.NONE);

        assertAll(
                () -> assertThat(actual).isSameAs(fallbackResult),
                () -> assertThat(fallback.loadCalls).isEqualTo(1));
    }

    @Test
    @DisplayName("found, denied and invalid fallback resolutions are returned unchanged")
    void terminalFallbackLookupsArePreserved() {
        final ResourceId id = ResourceId.parse("mem:/overlay.cfg");
        final List<ResourceLookup> outcomes = List.of(
                new ResourceLookup.Found(ResourceId.parse("mem:/fallback.cfg")),
                new ResourceLookup.Denied("denied"),
                new ResourceLookup.Invalid("invalid"));

        for (final ResourceLookup outcome : outcomes) {
            final RecordingResolver fallback = recording(outcome, missingLoad(id));
            final ResourceResolver resolver = ResourceResolvers.overlay(
                    Map.of(id, SourceText.of("overlay", "text")), fallback);

            assertThat(resolver.resolve(id.canonical(), null)).isSameAs(outcome);
        }
    }

    @Test
    @DisplayName("not-found fallback resolution discovers direct and relative overlay-only identities")
    void notFoundFallbackDiscoversOverlayCandidates() {
        final ResourceLookup.NotFound missing = new ResourceLookup.NotFound(List.of("fallback:missing"));
        final ResourceId direct = ResourceId.parse("mem:/direct.cfg");
        final ResourceId relative = ResourceId.parse("file:///root/relative.cfg");
        final ResourceId base = ResourceId.parse("file:///root/main.cfg");
        final RecordingResolver fallback = recording(missing, missingLoad(direct));
        final ResourceResolver resolver = ResourceResolvers.overlay(Map.of(
                direct, SourceText.of("direct", "d"),
                relative, SourceText.of("relative", "r")), fallback);

        assertAll(
                () -> assertThat(resolver.resolve("mem:/direct.cfg", null))
                        .isEqualTo(new ResourceLookup.Found(direct)),
                () -> assertThat(resolver.resolve("relative.cfg", base))
                        .isEqualTo(new ResourceLookup.Found(relative)),
                () -> assertThat(resolver.resolve("other.cfg", base)).isSameAs(missing));
    }

    @Test
    @DisplayName("listing and environment results delegate unchanged")
    void optionalCapabilitiesDelegate() {
        final ListingResult listing = new ListingResult.Listed(List.of());
        final EnvironmentValue environment = new EnvironmentValue.Present("value");
        final RecordingResolver fallback = new RecordingResolver(
                new ResourceLookup.NotFound(List.of()),
                missingLoad(ResourceId.parse("mem:/a")),
                listing,
                environment);
        final ResourceResolver resolver = ResourceResolvers.overlay(Map.of(), fallback);

        assertAll(
                () -> assertThat(resolver.list(ResourceId.parse("mem:/"), Cancellation.NONE))
                        .isSameAs(listing),
                () -> assertThat(resolver.environment("HOME")).isSameAs(environment),
                () -> assertThat(fallback.listCalls).isEqualTo(1),
                () -> assertThat(fallback.environmentCalls).isEqualTo(1));
    }

    /**
     * Creates a recording fallback with fixed default listing and environment answers.
     *
     * @param lookup the resolution answer
     * @param load the loading answer
     * @return a new recording resolver
     */
    @NotNull
    private static RecordingResolver recording(@NotNull final ResourceLookup lookup,
                                                @NotNull final LoadResult load) {
        return new RecordingResolver(
                lookup,
                load,
                new ListingResult.Denied("listing denied"),
                new EnvironmentValue.Denied("environment denied"));
    }

    /**
     * Creates a stable missing-file loading answer for a resource.
     *
     * @param id the problem name identity
     * @return a missing-file result
     */
    @NotNull
    private static LoadResult missingLoad(@NotNull final ResourceId id) {
        return new LoadResult.Failed(
                new LoadProblem(id.canonical(), LoadProblem.Kind.IO, -1, "no such file"), null);
    }

    /**
     * Records fallback calls while returning fixed immutable answers.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class RecordingResolver implements ResourceResolver {

        /**
         * Resolution answer returned by every request.
         */
        @NotNull
        private final ResourceLookup lookup;

        /**
         * Loading answer returned for every identity.
         */
        @NotNull
        private final LoadResult load;

        /**
         * Listing answer returned for every directory.
         */
        @NotNull
        private final ListingResult listing;

        /**
         * Environment answer returned for every name.
         */
        @NotNull
        private final EnvironmentValue environment;

        /**
         * Number of delegated loads.
         */
        private int loadCalls;

        /**
         * Number of delegated listings.
         */
        private int listCalls;

        /**
         * Number of delegated environment lookups.
         */
        private int environmentCalls;

        /**
         * Stores fixed answers for every resolver operation.
         *
         * @param lookup the resolution answer
         * @param load the loading answer
         * @param listing the listing answer
         * @param environment the environment answer
         */
        private RecordingResolver(@NotNull final ResourceLookup lookup, @NotNull final LoadResult load,
                                  @NotNull final ListingResult listing,
                                  @NotNull final EnvironmentValue environment) {
            this.lookup = lookup;
            this.load = load;
            this.listing = listing;
            this.environment = environment;
        }

        /**
         * Returns the fixed lookup answer after request validation.
         *
         * @param request the request to validate
         * @param base the optional base, accepted unchanged
         * @return the fixed lookup answer
         * @throws NullPointerException if {@code request} is {@code null}
         */
        @NotNull
        @Override
        public ResourceLookup resolve(@NotNull final String request, @Nullable final ResourceId base) {
            Objects.requireNonNull(request, "request");
            return this.lookup;
        }

        /**
         * Records and returns the fixed load answer.
         *
         * @param resource the resource to validate
         * @param cancellation the token checked before returning
         * @return the fixed loading answer
         * @throws NullPointerException if an argument is {@code null}
         * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
         */
        @NotNull
        @Override
        public LoadResult load(@NotNull final ResourceId resource, @NotNull final Cancellation cancellation) {
            Objects.requireNonNull(resource, "resource");
            Objects.requireNonNull(cancellation, "cancellation");
            cancellation.checkCancelled();
            this.loadCalls++;
            return this.load;
        }

        /**
         * Records and returns the fixed listing answer.
         *
         * @param directory the directory to validate
         * @param cancellation the token checked before returning
         * @return the fixed listing answer
         * @throws NullPointerException if an argument is {@code null}
         * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
         */
        @NotNull
        @Override
        public ListingResult list(@NotNull final ResourceId directory, @NotNull final Cancellation cancellation) {
            Objects.requireNonNull(directory, "directory");
            Objects.requireNonNull(cancellation, "cancellation");
            cancellation.checkCancelled();
            this.listCalls++;
            return this.listing;
        }

        /**
         * Records and returns the fixed environment answer.
         *
         * @param name the name to validate
         * @return the fixed environment answer
         * @throws NullPointerException if {@code name} is {@code null}
         */
        @NotNull
        @Override
        public EnvironmentValue environment(@NotNull final String name) {
            Objects.requireNonNull(name, "name");
            this.environmentCalls++;
            return this.environment;
        }
    }
}
