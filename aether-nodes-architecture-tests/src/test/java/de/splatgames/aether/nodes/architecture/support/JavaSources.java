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

import com.sun.source.tree.CompilationUnitTree;
import com.sun.source.util.DocTrees;
import com.sun.source.util.JavacTask;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

import javax.tools.Diagnostic;
import javax.tools.DiagnosticCollector;
import javax.tools.JavaCompiler;
import javax.tools.JavaFileObject;
import javax.tools.StandardJavaFileManager;
import javax.tools.ToolProvider;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Predicate;

/**
 * Lists and parse-scans Java sources in deterministic bounded batches.
 *
 * <p>Parsing uses the JDK compiler without annotation processing or attribution. One file manager is shared across
 * batches, while syntax trees remain callback-scoped so a completed batch can be released. The stateless utility is
 * thread-safe when callers keep their callbacks thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class JavaSources {

    /**
     * Maximum number of source files retained by one parser task.
     */
    public static final int BATCH_SIZE = 200;

    /**
     * Prevents utility-class instantiation.
     *
     * @throws AssertionError always
     */
    private JavaSources() {
        throw new AssertionError("no instances");
    }

    /**
     * Lists every Java source below each existing declared module.
     *
     * @param repository repository to inspect
     * @return fresh unmodifiable list sorted by repository-relative path
     * @throws NullPointerException if {@code repository} is {@code null}
     * @throws UncheckedIOException if a source directory cannot be walked
     */
    @NotNull
    public static @Unmodifiable List<SourceFile> list(@NotNull final Repository repository) {
        Objects.requireNonNull(repository, "repository");
        final List<SourceFile> result = new ArrayList<>();
        for (final String module : repository.existingModules()) {
            for (final SourceSet set : SourceSet.values()) {
                final Path directory = repository.moduleDirectory(module).resolve(set.directory());
                for (final Path path : repository.walk(directory,
                        (final Path candidate) -> candidate.getFileName().toString().endsWith(".java"))) {
                    result.add(new SourceFile(path, repository.relative(path), module, set));
                }
            }
        }
        result.sort(Comparator.comparing(SourceFile::relativePath));
        return List.copyOf(result);
    }

    /**
     * Parses selected sources and invokes an action in repository-relative order.
     *
     * <p>Compiler syntax errors are collected for each batch. Parsed units are delivered before an
     * {@link AssertionError} reports that batch's sorted errors.
     *
     * @param repository repository to scan
     * @param selection predicate selecting listed sources
     * @param action callback receiving a value valid only for the duration of the callback
     * @throws NullPointerException if any parameter is {@code null}
     * @throws IllegalStateException if no system Java compiler is available
     * @throws AssertionError if selected sources contain Java syntax errors
     * @throws UncheckedIOException if compiler file access fails
     */
    public static void forEach(@NotNull final Repository repository,
                               @NotNull final Predicate<SourceFile> selection,
                               @NotNull final Consumer<ParsedSource> action) {
        Objects.requireNonNull(repository, "repository");
        Objects.requireNonNull(selection, "selection");
        Objects.requireNonNull(action, "action");
        final JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        if (compiler == null) {
            throw new IllegalStateException("the tests need a JDK with the jdk.compiler module");
        }
        final List<SourceFile> selected = list(repository).stream().filter(selection).toList();
        try (StandardJavaFileManager fileManager = compiler.getStandardFileManager(
                null, Locale.ROOT, StandardCharsets.UTF_8)) {
            for (int start = 0; start < selected.size(); start += BATCH_SIZE) {
                final int end = Math.min(start + BATCH_SIZE, selected.size());
                parseBatch(compiler, fileManager, selected.subList(start, end), action);
            }
        } catch (final IOException exception) {
            throw new UncheckedIOException("cannot parse Java sources below " + repository.root(), exception);
        }
    }

    /**
     * Parses and delivers one bounded batch, then reports all syntax errors together.
     *
     * @param compiler system Java compiler
     * @param fileManager shared standard file manager
     * @param batch selected source files in relative-path order
     * @param action callback for parsed sources
     * @throws IOException if parsing or compiler file access fails
     * @throws AssertionError if the batch contains syntax errors
     */
    private static void parseBatch(@NotNull final JavaCompiler compiler,
                                   @NotNull final StandardJavaFileManager fileManager,
                                   @NotNull final List<SourceFile> batch,
                                   @NotNull final Consumer<ParsedSource> action) throws IOException {
        final DiagnosticCollector<JavaFileObject> diagnostics = new DiagnosticCollector<>();
        final List<Path> paths = batch.stream().map(SourceFile::path).toList();
        final Iterable<? extends JavaFileObject> files = fileManager.getJavaFileObjectsFromPaths(paths);
        final JavacTask task = (JavacTask) compiler.getTask(
                null, fileManager, diagnostics, List.of("-proc:none"), null, files);
        final DocTrees docTrees = DocTrees.instance(task);
        final Map<URI, CompilationUnitTree> units = new HashMap<>();
        for (final CompilationUnitTree unit : task.parse()) {
            units.put(unit.getSourceFile().toUri(), unit);
        }
        for (final SourceFile source : batch) {
            final CompilationUnitTree unit = units.get(source.path().toUri());
            if (unit != null) {
                action.accept(new ParsedSource(source, unit, docTrees));
            }
        }
        final Map<URI, SourceFile> sources = new HashMap<>();
        for (final SourceFile source : batch) {
            sources.put(source.path().toUri(), source);
        }
        final List<String> errors = new ArrayList<>();
        for (final Diagnostic<? extends JavaFileObject> diagnostic : diagnostics.getDiagnostics()) {
            if (diagnostic.getKind() != Diagnostic.Kind.ERROR) {
                continue;
            }
            final JavaFileObject diagnosticSource = diagnostic.getSource();
            final SourceFile source = diagnosticSource == null ? null : sources.get(diagnosticSource.toUri());
            final String location = source == null ? "<unknown>" : source.relativePath();
            errors.add(location + ":" + diagnostic.getLineNumber() + ": " + diagnostic.getMessage(Locale.ROOT));
        }
        errors.sort(String::compareTo);
        if (!errors.isEmpty()) {
            throw new AssertionError(String.join("\n", errors));
        }
    }
}
