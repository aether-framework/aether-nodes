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

package de.splatgames.aether.nodes.testkit.internal;

import de.splatgames.aether.nodes.testkit.TestGroup;
import de.splatgames.aether.nodes.testkit.TestNode;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

import java.io.File;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.stream.Stream;

/**
 * Supplies deterministic directory walking and iterative test-tree construction to corpus builders.
 *
 * <p>Relative paths always use {@code '/'} and sort by {@link String#compareTo(String)}. Group creation is iterative so
 * arbitrary directory depth cannot consume the Java call stack.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class CaseTrees {

    /**
     * Prevents utility-class instantiation.
     */
    private CaseTrees() {
    }

    /**
     * Collects accepted regular files below a root without following symbolic links.
     *
     * @param root existing directory to walk
     * @param accept predicate over slash-separated relative paths
     * @param maxEntries maximum number of accepted files
     * @return immutable accepted paths in ascending string order
     * @throws NullPointerException if {@code root} or {@code accept} is {@code null}
     * @throws IllegalArgumentException if {@code maxEntries} is negative
     * @throws IllegalStateException if more than {@code maxEntries} files are accepted
     * @throws UncheckedIOException if walking the directory fails
     */
    @NotNull
    public static @Unmodifiable List<String> relativeFiles(@NotNull final Path root,
            @NotNull final Predicate<String> accept,
            final int maxEntries) {
        Objects.requireNonNull(root, "root");
        Objects.requireNonNull(accept, "accept");
        if (maxEntries < 0) {
            throw new IllegalArgumentException("maxEntries must not be negative: " + maxEntries);
        }
        final List<String> paths = new ArrayList<>();
        try (Stream<Path> walk = Files.walk(root)) {
            walk.filter(path -> Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)).forEach(path -> {
                final String relative = root.relativize(path).toString().replace(File.separatorChar, '/');
                if (accept.test(relative)) {
                    paths.add(relative);
                    if (paths.size() > maxEntries) {
                        throw new TooManyEntriesException();
                    }
                }
            });
        } catch (final TooManyEntriesException exception) {
            throw new IllegalStateException("directory " + root + " contains more than " + maxEntries
                    + " accepted files");
        } catch (final IOException exception) {
            throw new UncheckedIOException("cannot walk " + root, exception);
        }
        paths.sort(String::compareTo);
        return List.copyOf(paths);
    }

    /**
     * Mirrors slash-separated paths into immutable nested groups while preserving first-encounter order.
     *
     * @param rootName non-blank root group name
     * @param relativePaths ordered slash-separated leaf paths
     * @param leafFactory function creating one node for each complete path
     * @return immutable root group
     * @throws NullPointerException if an argument, path or produced leaf is {@code null}
     * @throws IllegalArgumentException if {@code rootName} is blank or a path has an empty segment
     */
    @NotNull
    public static TestGroup tree(@NotNull final String rootName,
            @NotNull final @Unmodifiable List<String> relativePaths,
            @NotNull final Function<String, TestNode> leafFactory) {
        Objects.requireNonNull(rootName, "rootName");
        Objects.requireNonNull(relativePaths, "relativePaths");
        Objects.requireNonNull(leafFactory, "leafFactory");
        if (rootName.isBlank()) {
            throw new IllegalArgumentException("rootName must not be blank");
        }
        final MutableGroup root = new MutableGroup(rootName);
        for (final String path : relativePaths) {
            Objects.requireNonNull(path, "relative path");
            final String[] segments = path.split("/", -1);
            if (segments.length == 0 || path.isEmpty()) {
                throw new IllegalArgumentException("relative path must not be empty");
            }
            MutableGroup group = root;
            for (int index = 0; index < segments.length - 1; index++) {
                final String segment = segments[index];
                if (segment.isEmpty()) {
                    throw new IllegalArgumentException("relative path has an empty segment: " + path);
                }
                group = group.directory(segment);
            }
            if (segments[segments.length - 1].isEmpty()) {
                throw new IllegalArgumentException("relative path has an empty segment: " + path);
            }
            group.children.add(Objects.requireNonNull(leafFactory.apply(path), "leaf"));
        }
        return freeze(root);
    }

    /**
     * Freezes a mutable group hierarchy with iterative post-order traversal.
     *
     * @param root mutable root group
     * @return immutable root group
     */
    @NotNull
    private static TestGroup freeze(@NotNull final MutableGroup root) {
        final ArrayDeque<FreezeTask> tasks = new ArrayDeque<>();
        final IdentityHashMap<MutableGroup, TestGroup> frozen = new IdentityHashMap<>();
        tasks.push(new FreezeTask(root, false));
        while (!tasks.isEmpty()) {
            final FreezeTask task = tasks.pop();
            if (!task.expanded()) {
                tasks.push(new FreezeTask(task.group(), true));
                for (int index = task.group().children.size() - 1; index >= 0; index--) {
                    final Object child = task.group().children.get(index);
                    if (child instanceof final MutableGroup nested) {
                        tasks.push(new FreezeTask(nested, false));
                    }
                }
            } else {
                final List<TestNode> children = new ArrayList<>(task.group().children.size());
                for (final Object child : task.group().children) {
                    if (child instanceof final MutableGroup nested) {
                        children.add(Objects.requireNonNull(frozen.get(nested)));
                    } else {
                        children.add((TestNode) child);
                    }
                }
                frozen.put(task.group(), new TestGroup(task.group().name, null, children));
            }
        }
        return Objects.requireNonNull(frozen.get(root));
    }

    /**
     * Holds insertion-ordered children while paths are assembled.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class MutableGroup {

        /**
         * Segment displayed by the immutable group.
         */
        private final String name;

        /**
         * Children as immutable leaves or mutable nested groups.
         */
        private final List<Object> children = new ArrayList<>();

        /**
         * Existing nested group by segment, preserving insertion order for diagnostics.
         */
        private final Map<String, MutableGroup> directories = new LinkedHashMap<>();

        /**
         * Creates an empty mutable group.
         *
         * @param name non-blank display segment
         */
        private MutableGroup(@NotNull final String name) {
            this.name = name;
        }

        /**
         * Returns an existing child directory or appends a new one.
         *
         * @param segment directory segment
         * @return mutable child group
         */
        @NotNull
        private MutableGroup directory(@NotNull final String segment) {
            final MutableGroup existing = this.directories.get(segment);
            if (existing != null) {
                return existing;
            }
            final MutableGroup created = new MutableGroup(segment);
            this.directories.put(segment, created);
            this.children.add(created);
            return created;
        }
    }

    /**
     * Marks a mutable group before and after its descendants are processed.
     *
     * @param group group to freeze
     * @param expanded whether descendant tasks have been scheduled
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record FreezeTask(@NotNull MutableGroup group, boolean expanded) {
    }

    /**
     * Stops a directory stream immediately after the configured accepted-entry limit is exceeded.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @SuppressWarnings("serial")
    private static final class TooManyEntriesException extends RuntimeException {

        /**
         * Creates a stackless traversal sentinel.
         */
        private TooManyEntriesException() {
            super(null, null, false, false);
        }
    }
}
