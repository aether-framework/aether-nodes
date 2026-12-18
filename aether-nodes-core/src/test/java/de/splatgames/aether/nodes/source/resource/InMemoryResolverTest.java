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
import de.splatgames.aether.nodes.control.CancelledException;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.load.LoadProblem;
import de.splatgames.aether.nodes.source.load.LoadResult;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies in-memory resolution, canonicalization and loading without host I/O.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class InMemoryResolverTest {

    @Test
    @DisplayName("absolute, canonical and relative requests resolve to normalized in-memory identities")
    void resolvesSupportedRequestForms() {
        final ResourceResolver resolver = ResourceResolvers.inMemory(Map.of(
                "/root/a.cfg", "a",
                "/root/sub/b.cfg", "b"));
        final ResourceId base = ResourceId.parse("mem:/root/main.cfg");

        assertAll(
                () -> assertThat(resolver.resolve("/root/./a.cfg", null))
                        .isEqualTo(new ResourceLookup.Found(ResourceId.parse("mem:/root/a.cfg"))),
                () -> assertThat(resolver.resolve("mem:/root/a.cfg", null))
                        .isEqualTo(new ResourceLookup.Found(ResourceId.parse("mem:/root/a.cfg"))),
                () -> assertThat(resolver.resolve("mem:/root/sub/../a.cfg", null))
                        .isEqualTo(new ResourceLookup.Found(ResourceId.parse("mem:/root/a.cfg"))),
                () -> assertThat(resolver.resolve("mem:/root/sub/../missing.cfg", null))
                        .isEqualTo(new ResourceLookup.NotFound(List.of("mem:/root/missing.cfg"))),
                () -> assertThat(resolver.resolve("sub/../a.cfg", base))
                        .isEqualTo(new ResourceLookup.Found(ResourceId.parse("mem:/root/a.cfg"))),
                () -> assertThat(resolver.resolve("sub/b.cfg", base))
                        .isEqualTo(new ResourceLookup.Found(ResourceId.parse("mem:/root/sub/b.cfg"))));
    }

    @Test
    @DisplayName("unknown in-memory requests report one canonical candidate")
    void unknownRequestReportsCanonicalCandidate() {
        final ResourceResolver resolver = ResourceResolvers.inMemory(Map.of());

        assertThat(resolver.resolve("/a/../missing.cfg", null))
                .isEqualTo(new ResourceLookup.NotFound(List.of("mem:/missing.cfg")));
    }

    @Test
    @DisplayName("invalid requests return stable invalid results without throwing")
    void invalidRequestsReturnValues() {
        final ResourceResolver resolver = ResourceResolvers.inMemory(Map.of());
        final ResourceId fileBase = ResourceId.parse("file:///tmp/main.cfg");
        final ResourceId rootBase = ResourceId.parse("mem:/");

        assertAll(
                () -> assertThat(resolver.resolve("", null))
                        .isEqualTo(new ResourceLookup.Invalid("empty request")),
                () -> assertThat(resolver.resolve("a\0b", null))
                        .isEqualTo(new ResourceLookup.Invalid("request contains a NUL character")),
                () -> assertThat(resolver.resolve("https://example.test/a", null))
                        .isEqualTo(new ResourceLookup.Invalid("unsupported scheme: https")),
                () -> assertThat(resolver.resolve("a.cfg", null))
                        .isEqualTo(new ResourceLookup.Invalid(
                                "relative request without an including resource")),
                () -> assertThat(resolver.resolve("a.cfg", fileBase))
                        .isEqualTo(new ResourceLookup.Invalid(
                                "including resource is not an in-memory resource: file:///tmp/main.cfg")),
                () -> assertThat(resolver.resolve("a.cfg", rootBase))
                        .isEqualTo(new ResourceLookup.Invalid(
                                "including resource has no directory: mem:/")));
    }

    @Test
    @DisplayName("construction validates paths and detects normalized collisions")
    void constructorValidatesKeys() {
        final Map<String, String> nullKey = new HashMap<>();
        nullKey.put(null, "x");
        final Map<String, String> nullValue = new HashMap<>();
        nullValue.put("/a", null);

        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> ResourceResolvers.inMemory(Map.of("", "x")))
                        .withMessage("in-memory path must not be empty"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> ResourceResolvers.inMemory(Map.of("relative", "x")))
                        .withMessage("in-memory path must start with '/': relative"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> ResourceResolvers.inMemory(Map.of("/a\0b", "x")))
                        .withMessage("in-memory path must not contain a NUL character"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> ResourceResolvers.inMemory(Map.of(
                                "/a/../b.x", "first", "/b.x", "second")))
                        .withMessage("duplicate canonical in-memory resource: mem:/b.x"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> ResourceResolvers.inMemory(nullKey)),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> ResourceResolvers.inMemory(nullValue)));
    }

    @Test
    @DisplayName("loading returns configured text with UTF-8 metadata and ignores a same-named disk file")
    void loadsOnlyConfiguredText(@NotNull @TempDir final Path temp) throws IOException {
        Files.writeString(temp.resolve("same.cfg"), "disk");
        final ResourceResolver resolver = ResourceResolvers.inMemory(Map.of("/same.cfg", "memory"));
        final ResourceId id = ResourceId.parse("mem:/same.cfg");
        final LoadResult.Loaded loaded = (LoadResult.Loaded) resolver.load(id, Cancellation.NONE);

        assertAll(
                () -> assertThat(loaded.text().name()).isEqualTo("mem:/same.cfg"),
                () -> assertThat(loaded.text().asString()).isEqualTo("memory"),
                () -> assertThat(loaded.charset()).isEqualTo(StandardCharsets.UTF_8),
                () -> assertThat(loaded.replacedMalformedInput()).isFalse());
    }

    @Test
    @DisplayName("loading reports wrong schemes and unknown identities as I/O problems")
    void loadFailuresHaveStableShapes() {
        final ResourceResolver resolver = ResourceResolvers.inMemory(Map.of());
        final ResourceId file = ResourceId.parse("file:///tmp/a.cfg");
        final ResourceId missing = ResourceId.parse("mem:/missing.cfg");
        final LoadResult.Failed wrong = (LoadResult.Failed) resolver.load(file, Cancellation.NONE);
        final LoadResult.Failed absent = (LoadResult.Failed) resolver.load(missing, Cancellation.NONE);

        assertAll(
                () -> assertThat(wrong.problem()).isEqualTo(new LoadProblem(
                        "file:///tmp/a.cfg", LoadProblem.Kind.IO, -1,
                        "not an in-memory resource: file:///tmp/a.cfg")),
                () -> assertThat(absent.problem()).isEqualTo(new LoadProblem(
                        "mem:/missing.cfg", LoadProblem.Kind.IO, -1, "no such file")));
    }

    @Test
    @DisplayName("listing and environment access remain denied by interface defaults")
    void optionalCapabilitiesRemainDenied() {
        final ResourceResolver resolver = ResourceResolvers.inMemory(Map.of());
        final ResourceId root = ResourceId.parse("mem:/");

        assertAll(
                () -> assertThat(resolver.list(root, Cancellation.NONE))
                        .isEqualTo(new ListingResult.Denied("directory listing is not supported")),
                () -> assertThat(resolver.environment("HOME"))
                        .isEqualTo(new EnvironmentValue.Denied("environment access is not granted")));
    }

    @Test
    @DisplayName("load checks cancellation before in-memory lookup")
    void loadChecksCancellation() {
        final ResourceResolver resolver = ResourceResolvers.inMemory(Map.of("/a", "a"));
        final Cancellation cancelled = () -> true;

        assertThatThrownBy(() -> resolver.load(ResourceId.parse("mem:/a"), cancelled))
                .isSameAs(CancelledException.shared());
    }

    @Test
    @DisplayName("abstract operations reject every null non-null parameter")
    void rejectsNullArguments() {
        final ResourceResolver resolver = ResourceResolvers.inMemory(Map.of());
        final ResourceId id = ResourceId.parse("mem:/a");

        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> resolver.resolve(null, null))
                        .withMessage("request"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> resolver.load(null, Cancellation.NONE))
                        .withMessage("resource"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> resolver.load(id, null))
                        .withMessage("cancellation"));
    }
}
