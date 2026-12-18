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

package de.splatgames.aether.nodes.emit.literal;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import javax.tools.Diagnostic;
import javax.tools.DiagnosticCollector;
import javax.tools.FileObject;
import javax.tools.ForwardingJavaFileManager;
import javax.tools.JavaCompiler;
import javax.tools.JavaFileManager;
import javax.tools.JavaFileObject;
import javax.tools.SimpleJavaFileObject;
import javax.tools.StandardJavaFileManager;
import javax.tools.ToolProvider;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Compiles one generated literal-oracle source unit and captures every class file in memory.
 *
 * <p>The JVM-signature module keeps an equivalent test-only harness at
 * {@code de.splatgames.aether.nodes.kit.jvmsig.differential.InMemoryJavac}. The copies avoid a test dependency between
 * otherwise independent modules and are kept structurally aligned.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class InMemoryJavac {

    /**
     * Fixed javac options used by the differential harness.
     */
    @NotNull
    private static final List<String> OPTIONS = List.of(
            "-proc:none", "-Xlint:none", "--release", "25", "-encoding", "UTF-8");

    /**
     * Prevents instantiation of the compiler harness.
     */
    private InMemoryJavac() {
    }

    /**
     * Compiles {@code de.splatgames.aether.nodes.emit.literal.LiteralProbe} and captures its class bytes.
     *
     *
     * @param source the complete source unit
     * @return an unmodifiable map containing every generated class
     * @throws NullPointerException if {@code source} is {@code null}
     * @throws IllegalStateException if the running image has no system Java compiler
     * @throws AssertionError if javac rejects the generated source
     */
    @NotNull
    static Map<String, byte[]> compile(@NotNull final String source) {
        final JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        if (compiler == null) {
            throw new IllegalStateException("the running Java image has no system compiler");
        }
        final DiagnosticCollector<JavaFileObject> diagnostics = new DiagnosticCollector<>();
        try (StandardJavaFileManager standard = compiler.getStandardFileManager(
                diagnostics, Locale.ROOT, StandardCharsets.UTF_8);
                MemoryFileManager files = new MemoryFileManager(standard)) {
            final JavaFileObject sourceFile = new SourceFile(source);
            final JavaCompiler.CompilationTask task = compiler.getTask(
                    null, files, diagnostics, OPTIONS, null, List.of(sourceFile));
            final Boolean success = task.call();
            if (!Boolean.TRUE.equals(success)) {
                throw new AssertionError(renderDiagnostics(diagnostics, source));
            }
            return files.classBytes();
        } catch (final IOException exception) {
            throw new UncheckedIOException("cannot close in-memory javac file manager", exception);
        }
    }

    /**
     * Renders javac diagnostics together with the source that caused them.
     *
     * @param diagnostics the collected compiler diagnostics
     * @param source the generated source text
     * @return a deterministic failure message
     */
    @NotNull
    private static String renderDiagnostics(@NotNull final DiagnosticCollector<JavaFileObject> diagnostics,
            @NotNull final String source) {
        final StringBuilder message = new StringBuilder("generated source did not compile:\n");
        for (final Diagnostic<? extends JavaFileObject> diagnostic : diagnostics.getDiagnostics()) {
            message.append(diagnostic.getKind())
                    .append(" at ")
                    .append(diagnostic.getLineNumber())
                    .append(':')
                    .append(diagnostic.getColumnNumber())
                    .append(' ')
                    .append(diagnostic.getMessage(Locale.ROOT))
                    .append('\n');
        }
        return message.append("--- source ---\n").append(source).toString();
    }

    /**
     * Presents generated source text as a compiler input file.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class SourceFile extends SimpleJavaFileObject {

        /**
         * The complete source text.
         */
        @NotNull
        private final String source;

        /**
         * Creates the fixed {@code LiteralProbe} source object.
         *
         * @param source the complete source text
         */
        private SourceFile(@NotNull final String source) {
            super(URI.create("string:///de/splatgames/aether/nodes/emit/literal/LiteralProbe.java"), Kind.SOURCE);
            this.source = source;
        }

        /**
         * Returns the source content to javac.
         *
         * @param ignoreEncodingErrors ignored because the source is already a Java string
         * @return the complete source text
         */
        @Override
        @NotNull
        public CharSequence getCharContent(final boolean ignoreEncodingErrors) {
            return this.source;
        }
    }

    /**
     * Captures one compiler output class file.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class ClassBytes extends SimpleJavaFileObject {

        /**
         * The byte destination returned to javac.
         */
        @NotNull
        private final ByteArrayOutputStream bytes = new ByteArrayOutputStream();

        /**
         * Creates an output object for one binary name.
         *
         * @param binaryName the generated binary class name
         */
        private ClassBytes(@NotNull final String binaryName) {
            super(URI.create("mem:///" + binaryName.replace('.', '/') + Kind.CLASS.extension), Kind.CLASS);
        }

        /**
         * Returns the stream into which javac writes the class file.
         *
         * @return the persistent in-memory byte stream
         */
        @Override
        @NotNull
        public OutputStream openOutputStream() {
            return this.bytes;
        }

        /**
         * Returns a defensive copy of generated class bytes.
         *
         * @return the complete class file bytes
         */
        @NotNull
        private byte[] toByteArray() {
            return this.bytes.toByteArray();
        }
    }

    /**
     * Routes compiler class outputs to {@link ClassBytes} instances.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class MemoryFileManager extends ForwardingJavaFileManager<StandardJavaFileManager> {

        /**
         * Captured outputs in javac request order.
         */
        @NotNull
        private final Map<String, ClassBytes> outputs = new LinkedHashMap<>();

        /**
         * Wraps javac's standard file manager.
         *
         * @param standard the standard manager
         */
        private MemoryFileManager(@NotNull final StandardJavaFileManager standard) {
            super(standard);
        }

        /**
         * Allocates and records one output class file.
         *
         * @param location the compiler output location
         * @param className the generated binary class name
         * @param kind the requested file kind
         * @param sibling the originating source file, when supplied
         * @return the in-memory output file
         */
        @Override
        @NotNull
        public JavaFileObject getJavaFileForOutput(@NotNull final JavaFileManager.Location location,
                @NotNull final String className,
                @NotNull final JavaFileObject.Kind kind,
                @Nullable final FileObject sibling) {
            final ClassBytes output = new ClassBytes(className);
            this.outputs.put(className, output);
            return output;
        }

        /**
         * Copies all captured class bytes into an unmodifiable result map.
         *
         * @return class bytes keyed by binary name
         */
        @NotNull
        private Map<String, byte[]> classBytes() {
            final Map<String, byte[]> result = new LinkedHashMap<>();
            for (final Map.Entry<String, ClassBytes> entry : this.outputs.entrySet()) {
                result.put(entry.getKey(), entry.getValue().toByteArray());
            }
            return Map.copyOf(result);
        }
    }
}
