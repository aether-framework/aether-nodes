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

package de.splatgames.aether.nodes.architecture.support;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Locates compiled classes of published reactor modules in deterministic order.
 *
 * <p>Only modules that exist in the repository, are published and own source packages are scanned. Class-file listing
 * starts directly at each module's {@value #OUTPUT_DIRECTORY}, excludes a module descriptor and preserves the sorted
 * order supplied by {@link Repository#walk(Path, java.util.function.Predicate)}. The stateless utility is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see CompiledClass
 */
public final class CompiledClasses {

    /**
     * Compiled production-class directory below a module.
     */
    public static final String OUTPUT_DIRECTORY = "target/classes";

    /**
     * Prevents utility-class instantiation.
     *
     * @throws AssertionError always
     */
    private CompiledClasses() {
        throw new AssertionError("no instances");
    }

    /**
     * Selects existing published modules that own source packages.
     *
     * @param repository repository to inspect
     * @return fresh unmodifiable module list in root-POM order
     * @throws NullPointerException if {@code repository} is {@code null}
     */
    @NotNull
    public static @Unmodifiable List<String> scannedModules(@NotNull final Repository repository) {
        Objects.requireNonNull(repository, "repository");
        final List<String> result = new ArrayList<>();
        for (final String module : repository.existingModules()) {
            final ModuleMap.ModuleSpec specification = ModuleMap.find(module);
            if (specification != null && specification.published() && specification.rootPackage() != null) {
                result.add(module);
            }
        }
        return List.copyOf(result);
    }

    /**
     * Resolves the compiled production-class directory of a module.
     *
     * @param repository repository containing the module
     * @param module module artifact id
     * @return resolved output directory, whether or not it exists
     * @throws NullPointerException if either parameter is {@code null}
     */
    @NotNull
    public static Path outputDirectory(@NotNull final Repository repository, @NotNull final String module) {
        Objects.requireNonNull(repository, "repository");
        Objects.requireNonNull(module, "module");
        return repository.moduleDirectory(module).resolve(OUTPUT_DIRECTORY);
    }

    /**
     * Lists ordinary class files below a module's compiled production output.
     *
     * <p>A missing output directory yields an empty list. Binary names are derived from relative paths below the output
     * directory; nested-class {@code $} markers are retained. The returned values are sorted by repository-relative
     * path.
     *
     * @param repository repository containing the module
     * @param module module artifact id
     * @return fresh unmodifiable sorted compiled-class list
     * @throws NullPointerException if either parameter is {@code null}
     * @throws UncheckedIOException if the output directory cannot be walked
     */
    @NotNull
    public static @Unmodifiable List<CompiledClass> list(@NotNull final Repository repository,
                                                         @NotNull final String module) {
        Objects.requireNonNull(repository, "repository");
        Objects.requireNonNull(module, "module");
        final Path directory = outputDirectory(repository, module);
        final List<CompiledClass> result = new ArrayList<>();
        for (final Path path : repository.walk(directory, CompiledClasses::isClassFile)) {
            result.add(new CompiledClass(path, repository.relative(path), module, binaryName(directory, path)));
        }
        return List.copyOf(result);
    }

    /**
     * Selects ordinary class files while excluding the forbidden descriptor output defensively.
     *
     * @param path regular file supplied by the repository walk
     * @return {@code true} for a non-descriptor class file
     */
    private static boolean isClassFile(@NotNull final Path path) {
        final String name = path.getFileName().toString();
        return name.endsWith(".class") && !"module-info.class".equals(name);
    }

    /**
     * Derives a binary name from a class path below an output directory.
     *
     * @param directory output directory used as the name root
     * @param path class file below that directory
     * @return binary name with package separators rendered as dots
     */
    @NotNull
    private static String binaryName(@NotNull final Path directory, @NotNull final Path path) {
        final Path relative = directory.relativize(path);
        final List<String> elements = new ArrayList<>();
        for (final Path element : relative) {
            elements.add(element.toString());
        }
        final String classPath = String.join(".", elements);
        return classPath.substring(0, classPath.length() - ".class".length());
    }
}
