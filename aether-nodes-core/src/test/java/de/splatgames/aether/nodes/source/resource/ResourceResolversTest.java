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
import de.splatgames.aether.nodes.source.text.SourceText;
import java.io.IOException;
import java.lang.reflect.Modifier;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies resolver factory composition, identity and null contracts.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ResourceResolversTest {

    @Test
    @DisplayName("directory has the same resolution behaviour as a one-root default policy")
    void directoryMatchesOneRootFileSystem(@NotNull @TempDir final Path temp) throws IOException {
        final Path file = Files.writeString(temp.resolve("a.cfg"), "a");
        final ResourceResolver directory = ResourceResolvers.directory(temp);
        final ResourceResolver explicit = ResourceResolvers.fileSystem(
                ResourcePolicy.builder().allowRoot(temp).build());

        assertAll(
                () -> assertThat(directory.resolve(file.toString(), null))
                        .isEqualTo(explicit.resolve(file.toString(), null)),
                () -> assertThat(directory.list(ResourceId.file(temp), Cancellation.NONE))
                        .isEqualTo(new ListingResult.Denied("directory listing is not permitted")),
                () -> assertThat(directory.environment("HOME"))
                        .isEqualTo(new EnvironmentValue.Denied(
                                "environment variable is not in the allow-list: HOME")));
    }

    @Test
    @DisplayName("deny-all returns one cached resolver instance")
    // The factory explicitly promises identity reuse.
    @SuppressWarnings("ReferenceEquality")
    void denyAllIsCached() {
        assertThat(ResourceResolvers.denyAll() == ResourceResolvers.denyAll()).isTrue();
    }

    @Test
    @DisplayName("snapshot always creates a new wrapper even around another snapshot")
    void snapshotAlwaysCreates() {
        final ResourceResolver delegate = ResourceResolvers.inMemory(Map.of("/a", "a"));
        final ResourceSnapshot first = ResourceResolvers.snapshot(delegate);
        final ResourceSnapshot second = ResourceResolvers.snapshot(first);

        assertAll(
                () -> assertThat(first).isNotSameAs(second),
                () -> assertThat(first.delegate()).isSameAs(delegate),
                () -> assertThat(second.delegate()).isSameAs(first));
    }

    @Test
    @DisplayName("every factory rejects null arguments")
    void factoriesRejectNulls() {
        final ResourceId id = ResourceId.parse("mem:/a");
        final SourceText text = SourceText.of("a", "a");
        final Map<ResourceId, SourceText> nullKey = new HashMap<>();
        nullKey.put(null, text);
        final Map<ResourceId, SourceText> nullValue = new HashMap<>();
        nullValue.put(id, null);

        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> ResourceResolvers.fileSystem(null))
                        .withMessage("policy"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> ResourceResolvers.directory(null))
                        .withMessage("root"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> ResourceResolvers.inMemory(null))
                        .withMessage("files"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> ResourceResolvers.overlay(null, ResourceResolvers.denyAll()))
                        .withMessage("texts"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> ResourceResolvers.overlay(Map.of(), null))
                        .withMessage("fallback"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> ResourceResolvers.overlay(nullKey, ResourceResolvers.denyAll())),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> ResourceResolvers.overlay(nullValue, ResourceResolvers.denyAll())),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> ResourceResolvers.snapshot(null))
                        .withMessage("delegate"));
    }

    @Test
    @DisplayName("the static factory container has exactly one private constructor")
    void factoryContainerCannotBeConstructedDirectly() {
        assertAll(
                () -> assertThat(ResourceResolvers.class.getDeclaredConstructors()).hasSize(1),
                () -> assertThat(Modifier.isPrivate(
                        ResourceResolvers.class.getDeclaredConstructors()[0].getModifiers())).isTrue());
    }
}
