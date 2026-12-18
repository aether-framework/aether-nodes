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

package de.splatgames.aether.nodes.examples.snippets.core;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.resource.ListingResult;
import de.splatgames.aether.nodes.source.resource.ResourceResolver;
import de.splatgames.aether.nodes.source.resource.ResourceResolvers;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;

/**
 * Verifies the exact behaviour documented by compiled resource snippets.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ResourceSnippetsTest {

    @Test
    @DisplayName("readFromDirectory returns the documented file content")
    void readFromDirectoryReturnsContent(@NotNull @TempDir final Path temp) throws IOException {
        final Path root = temp.toRealPath();
        final Path config = Files.createDirectory(root.resolve("config"));
        Files.writeString(config.resolve("app.cfg"), "port = 8080");

        assertEquals("port = 8080", ResourceSnippets.readFromDirectory(root));
    }

    @Test
    @DisplayName("sandboxPolicy enables bounded listing under the supplied root")
    void sandboxPolicyEnablesListing(@NotNull @TempDir final Path temp) throws IOException {
        final Path root = temp.toRealPath();
        Files.writeString(root.resolve("a.cfg"), "a");
        final ResourceResolver resolver = ResourceSnippets.sandboxPolicy(root);

        final ListingResult result = resolver.list(ResourceId.file(root), Cancellation.NONE);
        final ListingResult.Listed listed = assertInstanceOf(ListingResult.Listed.class, result);

        assertEquals(List.of("a.cfg"), listed.entries().stream().map(entry -> entry.name()).toList());
    }

    @Test
    @DisplayName("snapshotOneContent reports one stable content and sorted identity")
    void snapshotOneContentReportsMemoizedText() {
        final ResourceResolver delegate = ResourceResolvers.inMemory(Map.of("/a.cfg", "alpha"));
        final ResourceId resource = ResourceId.parse("mem:/a.cfg");

        assertEquals("true:alpha:[mem:/a.cfg]", ResourceSnippets.snapshotOneContent(delegate, resource));
    }

    @Test
    @DisplayName("overlayUnsavedBuffer returns the documented unsaved text")
    void overlayUnsavedBufferReturnsText() {
        assertEquals("port = 8080",
                ResourceSnippets.overlayUnsavedBuffer(ResourceResolvers.denyAll()));
    }
}
