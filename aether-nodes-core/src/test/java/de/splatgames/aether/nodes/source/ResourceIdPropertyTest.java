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

package de.splatgames.aether.nodes.source;

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.net.URI;
import java.nio.file.FileSystems;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.SplittableRandom;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Checks resource-id round trips and path resolution against independent seeded generators.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ResourceIdPropertyTest {

    /**
     * Whether the default file system has Windows drives and separators.
     */
    private static final boolean WINDOWS = "\\".equals(FileSystems.getDefault().getSeparator());

    /**
     * Path-name fragments covering reserved ASCII, non-ASCII and supplementary characters.
     */
    private static final String[] PATH_PARTS = {
            "a", "B", " ", "%", "2", "0", "#", "?", ":", ".", "\\", "ä", "€",
            "😀"
    };

    /**
     * The fragments Windows accepts in any position: no {@code :} or {@code ?}, and spaces only inside a name.
     */
    private static final String[] WINDOWS_PATH_PARTS = {
            "a", "B", "x y", "%", "2", "0", "#", ".", "\\", "ä", "€",
            "😀"
    };

    /**
     * Reference segments understood by the independent stack oracle.
     */
    private static final String[] REFERENCE_SEGMENTS = {"a", "b", ".", ".."};

    @Test
    @DisplayName("file ids round trip through encoded URIs for seeded path names")
    void roundTripsRandomFileNames() {
        final SplittableRandom random = new SplittableRandom(0x5C3L);
        final String[] parts = WINDOWS ? WINDOWS_PATH_PARTS : PATH_PARTS;
        for (int sample = 0; sample < 10_000; sample++) {
            final StringBuilder name = new StringBuilder();
            final int length = random.nextInt(1, 20);
            for (int index = 0; index < length; index++) {
                name.append(parts[random.nextInt(parts.length)]);
            }
            final ResourceId id = ResourceId.file(Path.of("/property/" + name));
            final URI uri = Objects.requireNonNull(id.toUri());

            assertThat(ResourceId.of(uri)).isEqualTo(id);
        }
    }

    @Test
    @DisplayName("relative dot segments match an independent stack resolver")
    void resolvesAgainstStackOracle() {
        final SplittableRandom random = new SplittableRandom(0x5C3L);
        final ResourceId base = ResourceId.parse("file:///base/root.cfg");

        for (int sample = 0; sample < 10_000; sample++) {
            final StringBuilder reference = new StringBuilder();
            final int count = random.nextInt(1, 8);
            for (int index = 0; index < count; index++) {
                if (index > 0) {
                    reference.append('/');
                }
                reference.append(REFERENCE_SEGMENTS[random.nextInt(REFERENCE_SEGMENTS.length)]);
            }
            if (random.nextBoolean()) {
                reference.append('/');
            }
            final String relative = reference.toString();
            final ResourceId resolved = Objects.requireNonNull(base.resolve(relative));

            assertThat(resolved.canonical()).isEqualTo(resolveWithStack(relative));
            assertThat(resolved.canonical()).doesNotContain("/./").doesNotContain("/../");
        }
    }

    @Test
    @DisplayName("parent chains always terminate within the canonical path length")
    void parentChainsTerminate() {
        final SplittableRandom random = new SplittableRandom(0x5C3L);
        for (int sample = 0; sample < 10_000; sample++) {
            final int components = random.nextInt(1, 20);
            final StringBuilder value = new StringBuilder("file:///");
            for (int index = 0; index < components; index++) {
                if (index > 0) {
                    value.append('/');
                }
                value.append('p').append(index);
            }
            ResourceId current = ResourceId.parse(value.toString());
            int steps = 0;
            while (current != null) {
                current = current.parent();
                steps++;
                if (steps > value.length()) {
                    throw new AssertionError("parent chain did not terminate");
                }
            }
            assertThat(steps).isLessThanOrEqualTo(value.length());
        }
    }

    /**
     * Resolves one generated relative path using a mutable list of decoded path segments.
     *
     * @param relative the generated path reference
     * @return the expected canonical file identity
     */
    @NotNull
    private static String resolveWithStack(@NotNull final String relative) {
        final List<String> stack = new ArrayList<>();
        stack.add("base");
        final String[] segments = relative.split("/", -1);
        for (final String segment : segments) {
            if (segment.isEmpty() || ".".equals(segment)) {
                continue;
            }
            if ("..".equals(segment)) {
                if (!stack.isEmpty()) {
                    stack.remove(stack.size() - 1);
                }
            } else {
                stack.add(segment);
            }
        }
        final boolean trailing = relative.endsWith("/") || relative.endsWith("/.")
                || relative.endsWith("/..") || ".".equals(relative) || "..".equals(relative);
        final String path = String.join("/", stack);
        return "file:///" + path + (trailing && !path.isEmpty() ? "/" : "");
    }
}
