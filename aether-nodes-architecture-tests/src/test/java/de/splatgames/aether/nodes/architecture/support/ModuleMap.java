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

import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Defines reactor module ownership and allowed dependency arrows.
 *
 * <p>Dependency queries return reflexive transitive closures. Package ownership uses the longest matching module root,
 * allowing specialized modules to sit below the core namespace. Static data and returned collections are immutable and
 * thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class ModuleMap {

    /**
     * Root namespace shared by all framework packages.
     */
    public static final String NODES_PACKAGE = "de.splatgames.aether.nodes";

    /**
     * Artifact-id prefix used by all reactor modules.
     */
    private static final String ARTIFACT_PREFIX = "aether-nodes-";

    /**
     * Module specifications in stable project order.
     */
    private static final List<ModuleSpec> MODULES = createModules();

    /**
     * Prevents utility-class instantiation.
     *
     * @throws AssertionError always
     */
    private ModuleMap() {
        throw new AssertionError("no instances");
    }

    /**
     * Returns all known modules in stable project order.
     *
     * @return immutable list of the complete module map
     */
    @NotNull
    public static @Unmodifiable List<ModuleSpec> modules() {
        return MODULES;
    }

    /**
     * Finds a module specification by full artifact id.
     *
     * @param artifactId artifact id to locate
     * @return matching specification, or {@code null} when unknown
     * @throws NullPointerException if {@code artifactId} is {@code null}
     */
    @Nullable
    @Contract(pure = true)
    public static ModuleSpec find(@NotNull final String artifactId) {
        Objects.requireNonNull(artifactId, "artifactId");
        for (final ModuleSpec module : MODULES) {
            if (module.artifactId().equals(artifactId)) {
                return module;
            }
        }
        return null;
    }

    /**
     * Returns the reflexive transitive closure allowed from production sources.
     *
     * @param artifactId source module artifact id
     * @return immutable set containing the module and every reachable direct dependency
     * @throws NullPointerException if {@code artifactId} is {@code null}
     * @throws IllegalArgumentException if the module is unknown
     */
    @NotNull
    public static @Unmodifiable Set<String> allowedMain(@NotNull final String artifactId) {
        final ModuleSpec start = requireModule(artifactId);
        final Set<String> result = new LinkedHashSet<>();
        final Deque<String> pending = new ArrayDeque<>();
        pending.push(start.artifactId());
        while (!pending.isEmpty()) {
            final String current = pending.pop();
            if (!result.add(current)) {
                continue;
            }
            final ModuleSpec module = requireModule(current);
            for (final String dependency : module.dependencies()) {
                pending.push(dependency);
            }
        }
        return Set.copyOf(result);
    }

    /**
     * Returns the closure allowed from test sources, including test support where no reactor cycle results.
     *
     * @param artifactId source module artifact id
     * @return immutable allowed module set
     * @throws NullPointerException if {@code artifactId} is {@code null}
     * @throws IllegalArgumentException if the module is unknown
     */
    @NotNull
    public static @Unmodifiable Set<String> allowedTest(@NotNull final String artifactId) {
        requireModule(artifactId);
        final Set<String> result = new LinkedHashSet<>(allowedMain(artifactId));
        if (!"aether-nodes-core".equals(artifactId) && !"aether-nodes-testkit".equals(artifactId)) {
            result.addAll(allowedMain("aether-nodes-testkit"));
        }
        if (!"aether-nodes-core".equals(artifactId)
                && !"aether-nodes-testkit".equals(artifactId)
                && !"aether-nodes-testkit-junit".equals(artifactId)) {
            result.addAll(allowedMain("aether-nodes-testkit-junit"));
        }
        return Set.copyOf(result);
    }

    /**
     * Finds the module owning a package by longest root-package match.
     *
     * @param packageName package name to classify
     * @return owning module, or {@code null} outside the framework namespace
     * @throws NullPointerException if {@code packageName} is {@code null}
     */
    @Nullable
    @Contract(pure = true)
    public static String ownerOf(@NotNull final String packageName) {
        Objects.requireNonNull(packageName, "packageName");
        if (!JavaNames.isWithin(packageName, NODES_PACKAGE)) {
            return null;
        }
        ModuleSpec best = null;
        for (final ModuleSpec module : MODULES) {
            final String rootPackage = module.rootPackage();
            if (rootPackage != null && JavaNames.isWithin(packageName, rootPackage)
                    && (best == null || rootPackage.length() > Objects.requireNonNull(best.rootPackage()).length())) {
                best = module;
            }
        }
        return best == null ? null : best.artifactId();
    }

    /**
     * Reports whether a known module owns a Java package root.
     *
     * @param artifactId module artifact id
     * @return {@code true} when the module has source packages; {@code false} for unknown modules and the BOM
     * @throws NullPointerException if {@code artifactId} is {@code null}
     */
    @Contract(pure = true)
    public static boolean hasSources(@NotNull final String artifactId) {
        final ModuleSpec module = find(artifactId);
        return module != null && module.rootPackage() != null;
    }

    /**
     * Returns a known module or throws the stable unknown-module error.
     *
     * @param artifactId module artifact id
     * @return matching module specification
     * @throws NullPointerException if {@code artifactId} is {@code null}
     * @throws IllegalArgumentException if the artifact id is unknown
     */
    @NotNull
    private static ModuleSpec requireModule(@NotNull final String artifactId) {
        Objects.requireNonNull(artifactId, "artifactId");
        final ModuleSpec module = find(artifactId);
        if (module == null) {
            throw new IllegalArgumentException("unknown module " + artifactId);
        }
        return module;
    }

    /**
     * Builds the immutable module table in stable project order.
     *
     * @return complete module list
     */
    @NotNull
    private static List<ModuleSpec> createModules() {
        final List<ModuleSpec> modules = new ArrayList<>();
        modules.add(spec("bom", null, true));
        modules.add(spec("core", "", true));
        modules.add(spec("combinator", ".combinator", true, "core"));
        modules.add(spec("preprocess", ".preprocess", true, "core"));
        modules.add(spec("format", ".format", true, "core"));
        modules.add(spec("analysis", ".analysis", true, "core"));
        modules.add(spec("query", ".query", true, "core"));
        modules.add(spec("ir", ".ir", true, "core"));
        modules.add(spec("runtime", ".runtime", true, "core"));
        modules.add(spec("emit", ".emit", true, "core", "format"));
        modules.add(spec("jvm", ".jvm", true, "core", "emit"));
        modules.add(spec("wasm", ".wasm", true, "core", "emit"));
        modules.add(spec("json", ".json", true, "core"));
        modules.add(spec("process", ".process", true, "core", "json"));
        modules.add(spec("driver", ".driver", true, "core", "json", "process"));
        modules.add(spec("maven-plugin", ".maven.plugin", true, "driver"));
        modules.add(spec("ide", ".ide", true, "core", "query", "format"));
        modules.add(spec("lsp", ".lsp", true, "ide", "json"));
        modules.add(spec("testkit", ".testkit", true, "core"));
        modules.add(spec("testkit-junit", ".testkit.junit", true, "testkit"));
        modules.add(spec("kit-lines", ".kit.lines", true, "core"));
        modules.add(spec("kit-config", ".kit.config", true, "core"));
        modules.add(spec("kit-jvmsig", ".kit.jvmsig", true, "core"));

        final List<String> publishedSources = modules.stream()
                .filter(ModuleSpec::published)
                .filter(module -> module.rootPackage() != null)
                .map(ModuleSpec::artifactId)
                .toList();
        final List<String> exampleDependencies = publishedSources.stream()
                .filter(module -> !"aether-nodes-maven-plugin".equals(module))
                .toList();
        modules.add(new ModuleSpec(
                "aether-nodes-examples", NODES_PACKAGE + ".examples", false, Set.copyOf(exampleDependencies)));
        modules.add(new ModuleSpec(
                "aether-nodes-benchmarks", NODES_PACKAGE + ".benchmarks", false, Set.copyOf(publishedSources)));
        modules.add(new ModuleSpec(
                "aether-nodes-architecture-tests", NODES_PACKAGE + ".architecture", false,
                Set.copyOf(publishedSources)));
        modules.add(spec("maven-plugin-it", ".maven.plugin.it", false, "maven-plugin", "examples"));
        return List.copyOf(modules);
    }

    /**
     * Creates a module specification from suffixes used in the table declaration.
     *
     * @param shortArtifact artifact id without the common prefix
     * @param rootSuffix package suffix, empty for core, or {@code null} for no sources
     * @param published whether the module is published
     * @param dependencies direct dependency artifact ids without the common prefix
     * @return immutable module specification
     */
    @NotNull
    private static ModuleSpec spec(@NotNull final String shortArtifact, @Nullable final String rootSuffix,
                                   final boolean published, @NotNull final String... dependencies) {
        final Set<String> fullDependencies = new LinkedHashSet<>();
        for (final String dependency : dependencies) {
            fullDependencies.add(ARTIFACT_PREFIX + dependency);
        }
        final String rootPackage = rootSuffix == null ? null : NODES_PACKAGE + rootSuffix;
        return new ModuleSpec(ARTIFACT_PREFIX + shortArtifact, rootPackage, published, Set.copyOf(fullDependencies));
    }

    /**
     * Describes package ownership, publication and direct dependency arrows for one module.
     *
     * @param artifactId full Maven artifact id
     * @param rootPackage root package, or {@code null} for a source-free module
     * @param published whether the artifact is part of the published API
     * @param dependencies immutable direct Nodes dependencies using full artifact ids
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record ModuleSpec(@NotNull String artifactId, @Nullable String rootPackage, boolean published,
                             @NotNull @Unmodifiable Set<String> dependencies) {

        /**
         * Validates components and defensively copies direct dependencies.
         *
         * @param artifactId full Maven artifact id
         * @param rootPackage root package, or {@code null}
         * @param published whether the artifact is published
         * @param dependencies direct Nodes dependencies
         * @throws NullPointerException if {@code artifactId} or {@code dependencies} is {@code null}
         */
        public ModuleSpec {
            Objects.requireNonNull(artifactId, "artifactId");
            dependencies = Set.copyOf(Objects.requireNonNull(dependencies, "dependencies"));
        }
    }
}
