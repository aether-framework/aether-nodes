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

package de.splatgames.aether.nodes.driver.build.internal;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.driver.cache.Digest;
import de.splatgames.aether.nodes.driver.input.SourceRoot;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.load.LoadResult;
import de.splatgames.aether.nodes.source.resource.EnvironmentValue;
import de.splatgames.aether.nodes.source.resource.ListingResult;
import de.splatgames.aether.nodes.source.resource.ResourceLookup;
import de.splatgames.aether.nodes.source.resource.ResourcePolicy;
import de.splatgames.aether.nodes.source.resource.ResourceResolver;
import de.splatgames.aether.nodes.source.resource.ResourceResolvers;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.SortedMap;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies stable resource-operation names, replay fingerprints, environment values, and logical root selection.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class RecordingResolverTest {

    @Test
    @DisplayName("records compact resolve, load, and list operations that replay to the same digests")
    void recordsAndReplaysFileOperations(@NotNull @TempDir final Path directory) throws IOException {
        Files.writeString(directory.resolve("main.calc"), "main");
        Files.writeString(directory.resolve("include.calc"), "include");
        final ResourceResolver delegate = ResourceResolvers.fileSystem(
                ResourcePolicy.builder().allowRoot(directory).allowListing(true).build());
        final InputRecorder recorder = new InputRecorder();
        final RecordingResolver resolver = new RecordingResolver(
                delegate, List.of(root("src", directory)), directory, Map.of(), recorder);
        final ResourceId main = ResourceId.file(directory.resolve("main.calc"));
        final ResourceId include = ResourceId.file(directory.resolve("include.calc"));

        final ResourceLookup lookup = resolver.resolve("include.calc", main);
        resolver.load(include, Cancellation.NONE);
        final ListingResult listing = resolver.list(ResourceId.file(directory), Cancellation.NONE);
        final SortedMap<String, Digest> recorded = recorder.files();

        assertAll(
                () -> assertThat(lookup).isInstanceOf(ResourceLookup.Found.class),
                () -> assertThat(listing).isInstanceOf(ListingResult.Listed.class),
                () -> assertThat(recorded).containsOnlyKeys(
                        "resolve [\"src:main.calc\",\"include.calc\"]",
                        "load src:include.calc",
                        "list src:"),
                () -> recorded.forEach((name, digest) -> assertThat(
                        resolver.replay(name, Cancellation.NONE)).as(name).isEqualTo(digest)),
                () -> assertThat(resolver.replay("resolve {}", Cancellation.NONE)).isNull(),
                () -> assertThat(resolver.replay("other src:main.calc", Cancellation.NONE)).isNull());
    }

    @Test
    @DisplayName("a root spelled through a symbolic link works and keeps its spelling")
    void readsBelowLinkedRoot(@NotNull @TempDir final Path directory) throws IOException {
        final Path real = Files.createDirectory(directory.resolve("real"));
        Files.writeString(real.resolve("main.calc"), "main");
        Files.writeString(real.resolve("include.calc"), "include");
        final Path linked = directory.resolve("linked");
        try {
            Files.createSymbolicLink(linked, real);
        } catch (final IOException | UnsupportedOperationException exception) {
            Assumptions.abort("symbolic links are unavailable: " + exception);
        }
        final InputRecorder recorder = new InputRecorder();
        final RecordingResolver resolver = new RecordingResolver(
                ResourceResolvers.fileSystem(ResourcePolicy.builder().allowRoot(linked).allowListing(true).build()),
                List.of(root("src", linked)), directory, Map.of(), recorder);
        final ResourceId include = ResourceId.file(linked.resolve("include.calc"));

        final ResourceLookup relative = resolver.resolve(
                "include.calc", ResourceId.file(linked.resolve("main.calc")));
        final ResourceLookup absolute = resolver.resolve(linked.resolve("include.calc").toString(), null);
        final LoadResult loaded = resolver.load(include, Cancellation.NONE);
        final ListingResult listing = resolver.list(ResourceId.file(linked), Cancellation.NONE);

        assertAll(
                () -> assertThat(relative).isEqualTo(new ResourceLookup.Found(include)),
                () -> assertThat(absolute).isEqualTo(new ResourceLookup.Found(include)),
                () -> assertThat(loaded).isInstanceOf(LoadResult.Loaded.class),
                () -> assertThat(listing).isInstanceOfSatisfying(ListingResult.Listed.class, listed -> assertThat(
                        listed.entries()).extracting(entry -> entry.resource()).contains(include)),
                () -> assertThat(recorder.files()).containsKeys("load src:include.calc", "list src:"),
                () -> recorder.files().forEach((name, digest) -> assertThat(
                        resolver.replay(name, Cancellation.NONE)).as(name).isEqualTo(digest)));
    }

    @Test
    @DisplayName("preserves absent versus present-empty environment answers")
    void recordsEnvironmentAnswers(@NotNull @TempDir final Path directory) {
        final InputRecorder recorder = new InputRecorder();
        final RecordingResolver resolver = new RecordingResolver(
                ResourceResolvers.denyAll(), List.of(root("src", directory)), directory,
                Map.of("EMPTY", "", "VALUE", "text"), recorder);

        final EnvironmentValue absent = resolver.environment("ABSENT");
        final EnvironmentValue empty = resolver.environment("EMPTY");
        final EnvironmentValue present = resolver.environment("VALUE");
        resolver.environment("ABSENT");

        assertAll(
                () -> assertThat(absent).isInstanceOf(EnvironmentValue.Absent.class),
                () -> assertThat(empty).isEqualTo(new EnvironmentValue.Present("")),
                () -> assertThat(present).isEqualTo(new EnvironmentValue.Present("text")),
                () -> assertThat(recorder.environment()).containsEntry("EMPTY", "")
                        .containsEntry("VALUE", "text")
                        .containsKey("ABSENT"),
                () -> assertThat(recorder.environment().get("ABSENT")).isNull());
    }

    @Test
    @DisplayName("uses the first containing logical root and refuses escapes")
    void usesFirstContainingRoot(@NotNull @TempDir final Path directory) throws IOException {
        final Path nested = Files.createDirectories(directory.resolve("nested"));
        final Path file = nested.resolve("unit.calc");
        Files.writeString(file, "unit");
        final SourceRoot outer = root("outer", directory);
        final SourceRoot inner = root("inner", nested);
        final RecordingResolver outerFirst = new RecordingResolver(
                ResourceResolvers.directory(directory), List.of(outer, inner), directory,
                Map.of(), new InputRecorder());
        final RecordingResolver innerFirst = new RecordingResolver(
                ResourceResolvers.directory(directory), List.of(inner, outer), directory,
                Map.of(), new InputRecorder());
        final ResourceId resource = ResourceId.file(file);

        assertAll(
                () -> assertThat(outerFirst.reference(resource)).isEqualTo("outer:nested/unit.calc"),
                () -> assertThat(innerFirst.reference(resource)).isEqualTo("inner:unit.calc"),
                () -> assertThat(outerFirst.parseReference("outer:nested/unit.calc")).isEqualTo(resource),
                () -> assertThat(outerFirst.parseReference("outer:../escape.calc")).isNull(),
                () -> assertThat(outerFirst.isRootRelative(resource)).isTrue(),
                () -> assertThat(outerFirst.reference(ResourceId.parse("mem:/unit.calc")))
                        .isEqualTo("mem:/unit.calc"));
    }

    /**
     * Creates an unrestricted logical source-root declaration.
     *
     * @param id logical id
     * @param directory physical directory
     * @return source root
     */
    @NotNull
    private static SourceRoot root(@NotNull final String id, @NotNull final Path directory) {
        return new SourceRoot(id, directory, List.of(), List.of());
    }
}
