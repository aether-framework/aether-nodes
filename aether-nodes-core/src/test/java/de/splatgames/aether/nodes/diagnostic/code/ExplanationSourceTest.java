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

package de.splatgames.aether.nodes.diagnostic.code;

import de.splatgames.aether.nodes.diagnostic.Severity;
import java.io.IOException;
import java.io.InputStream;
import java.net.URISyntaxException;
import java.nio.charset.MalformedInputException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Objects;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies explanation-source identities, resource paths and strict bounded class-path decoding.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ExplanationSourceTest {

    @Test
    @DisplayName("none is shared deterministic and never finds content")
    void suppliesNoExplanations() {
        final DiagnosticCode code = CodeSpace.numeric("MC").build().declare("MC2004", Severity.ERROR, "invalid");

        assertAll(
                () -> assertThat(ExplanationSource.none()).isSameAs(ExplanationSource.none()),
                () -> assertThat(ExplanationSource.none().find(code)).isNull(),
                () -> assertThat(ExplanationSource.none().toString()).isEqualTo("ExplanationSource.none()"),
                () -> assertThatNullPointerException().isThrownBy(() -> ExplanationSource.none().find(null))
                        .withMessage("code"));
    }

    @Test
    @DisplayName("resource paths use the numeric prefix or identifier namespace directory")
    void derivesResourcePaths() {
        assertAll(
                () -> assertThat(ExplanationSource.resourcePath(ZzCodes.PLAIN))
                        .isEqualTo("META-INF/aether-nodes/explain/ZZ/ZZ0001.md"),
                () -> assertThat(ExplanationSource.resourcePath(IdentifierCodes.BAD_PORT))
                        .isEqualTo("META-INF/aether-nodes/explain/zz-kit/BAD_PORT.md"),
                () -> assertThatNullPointerException().isThrownBy(() -> ExplanationSource.resourcePath(null))
                        .withMessage("code"),
                () -> assertThatIllegalArgumentException().isThrownBy(() ->
                                ExplanationSource.resourcePath(BrokenCode.TRAVERSAL))
                        .withMessage("code ../evil does not belong to space ZZ"));
    }

    @Test
    @DisplayName("classpath is shared distinct from none and has a stable string form")
    void suppliesClasspathSource() {
        assertAll(
                () -> assertThat(ExplanationSource.classpath()).isSameAs(ExplanationSource.classpath()),
                () -> assertThat(ExplanationSource.classpath()).isNotSameAs(ExplanationSource.none()),
                () -> assertThat(ExplanationSource.classpath().toString())
                        .isEqualTo("ExplanationSource.classpath()"),
                () -> assertThatNullPointerException().isThrownBy(() -> ExplanationSource.classpath().find(null))
                        .withMessage("code"));
    }

    @Test
    @DisplayName("classpath reads numeric identifier and class-body resources verbatim")
    void readsClasspathResources() {
        final DiagnosticCode declared = CodeSpace.numeric("QX").build()
                .declare("QX0001", Severity.ERROR, "runtime declaration");

        assertAll(
                () -> assertThat(ExplanationSource.classpath().find(ZzCodes.PLAIN)).isEqualTo("""
                        # ZZ0001

                        Plain explanation.
                        """),
                () -> assertThat(ExplanationSource.classpath().find(ZzCodes.BODY)).isEqualTo("""
                        # ZZ0002

                        Body explanation.
                        """),
                () -> assertThat(ExplanationSource.classpath().find(IdentifierCodes.BAD_PORT)).isEqualTo("""
                        # zz-kit:BAD_PORT

                        Bad port explanation.
                        """),
                () -> assertThat(ExplanationSource.classpath().find(ZzCodes.MISSING)).isNull(),
                () -> assertThat(ExplanationSource.classpath().find(declared)).isNull());
    }

    @Test
    @DisplayName("classpath preserves a byte-order mark")
    void preservesClasspathByteOrderMark() {
        final String explanation = ExplanationSource.classpath().find(ZzCodes.BOM);

        assertThat(explanation).startsWith("﻿# ZZ0004");
    }

    @Test
    @DisplayName("classpath reports malformed UTF-8 with the resource path and decoder cause")
    void rejectsMalformedClasspathResource() {
        assertThatThrownBy(() -> ExplanationSource.classpath().find(ZzCodes.MALFORMED))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("META-INF/aether-nodes/explain/ZZ/ZZ0005.md")
                .hasCauseInstanceOf(MalformedInputException.class);
    }

    @Test
    @DisplayName("decode preserves empty ASCII CRLF and byte-order-mark content")
    void decodesValidBytesVerbatim() {
        assertAll(
                () -> assertThat(ClasspathExplanations.decode(new byte[0], "empty")).isEmpty(),
                () -> assertThat(ClasspathExplanations.decode(
                        "# ZZ0001".getBytes(StandardCharsets.UTF_8), "ascii")).isEqualTo("# ZZ0001"),
                () -> assertThat(ClasspathExplanations.decode(
                        new byte[]{'#', ' ', 'Z', 'Z', '\r', '\n'}, "crlf")).isEqualTo("# ZZ\r\n"),
                () -> assertThat(ClasspathExplanations.decode(
                        new byte[]{(byte) 0xEF, (byte) 0xBB, (byte) 0xBF, '#'}, "bom"))
                        .isEqualTo("﻿#"));
    }

    @Test
    @DisplayName("decode rejects null inputs with their parameter names")
    void rejectsNullDecodeInputs() {
        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> ClasspathExplanations.decode(null, "path"))
                        .withMessage("bytes"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> ClasspathExplanations.decode(new byte[0], null))
                        .withMessage("resourcePath"));
    }

    @Test
    @DisplayName("decode rejects malformed overlong surrogate truncated and out-of-range UTF-8")
    void rejectsInvalidUtf8Forms() {
        assertAll(
                () -> assertInvalidUtf8(new byte[]{(byte) 0xC3, 0x28}),
                () -> assertInvalidUtf8(new byte[]{(byte) 0xED, (byte) 0xA0, (byte) 0x80}),
                () -> assertInvalidUtf8(new byte[]{(byte) 0xC0, (byte) 0x80}),
                () -> assertInvalidUtf8(new byte[]{(byte) 0xF8, (byte) 0x88, (byte) 0x80,
                        (byte) 0x80, (byte) 0x80}),
                () -> assertInvalidUtf8(new byte[]{(byte) 0xF4, (byte) 0x90, (byte) 0x80, (byte) 0x80}),
                () -> assertInvalidUtf8(new byte[]{(byte) 0xC3}));
    }

    @Test
    @DisplayName("decode accepts the byte limit and rejects one byte beyond it")
    void enforcesMaximumResourceSize() {
        assertAll(
                () -> assertThat(ClasspathExplanations.decode(
                        new byte[ClasspathExplanations.MAXIMUM_BYTES], "limit"))
                        .hasSize(65_536),
                () -> assertThatThrownBy(() -> ClasspathExplanations.decode(
                        new byte[ClasspathExplanations.MAXIMUM_BYTES + 1], "over"))
                        .isInstanceOf(IllegalStateException.class)
                        .hasMessage("explanation resource over exceeds 65536 bytes"));
    }

    @Test
    @DisplayName("classpath rejects an oversized resource after reading beyond the byte limit")
    void rejectsOversizedClasspathResource() throws IOException, URISyntaxException {
        final String resourcePath = "META-INF/aether-nodes/explain/ZZ/ZZ0006.md";
        final Path resource = classpathRoot().resolve(resourcePath);
        Files.createDirectories(resource.getParent());
        Files.write(resource, new byte[ClasspathExplanations.MAXIMUM_BYTES + 1]);

        try {
            assertThatThrownBy(() -> ExplanationSource.classpath().find(ZzCodes.OVERSIZED))
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessage("explanation resource " + resourcePath + " exceeds 65536 bytes");
        } finally {
            Files.deleteIfExists(resource);
        }
    }

    @Test
    @DisplayName("classpath wraps an explanation resource I/O failure with its path")
    void wrapsClasspathReadFailure() throws IOException {
        final FailingResourceClassLoader loader =
                new FailingResourceClassLoader(isolatedClassBytes(IdentifierCodes.class));
        final Class<?> isolatedType = loader.isolatedType();
        final Object[] constants = Objects.requireNonNull(isolatedType.getEnumConstants(), "constants");
        final DiagnosticCode code = (DiagnosticCode) constants[0];

        assertThatThrownBy(() -> ExplanationSource.classpath().find(code))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("cannot read explanation resource META-INF/aether-nodes/explain/zz-kit/BAD_PORT.md")
                .hasCauseInstanceOf(IOException.class);
    }

    @Test
    @DisplayName("shared classpath source supports concurrent reads")
    void readsConcurrently() throws Exception {
        final CountDownLatch ready = new CountDownLatch(2);
        final CountDownLatch start = new CountDownLatch(1);
        try (final ExecutorService executor = Executors.newFixedThreadPool(2)) {
            final Future<String> plain = executor.submit(() -> readRepeatedly(ready, start, ZzCodes.PLAIN));
            final Future<String> body = executor.submit(() -> readRepeatedly(ready, start, ZzCodes.BODY));

            try {
                assertThat(ready.await(60, TimeUnit.SECONDS)).isTrue();
                start.countDown();
                assertAll(
                        () -> assertThat(plain.get()).startsWith("# ZZ0001"),
                        () -> assertThat(body.get()).startsWith("# ZZ0002"));
            } finally {
                start.countDown();
            }
        }
    }

    /**
     * Locates the test class-path directory that Maven places ahead of production classes.
     *
     * @return the test class-path root
     * @throws URISyntaxException if the test class-path URL is not a file-system URI
     */
    @NotNull
    private static Path classpathRoot() throws URISyntaxException {
        final java.net.URL root =
                Objects.requireNonNull(ExplanationSourceTest.class.getResource("/"), "test classes root");
        return Path.of(root.toURI());
    }

    /**
     * Reads a resource repeatedly after both test tasks reach the same start barrier.
     *
     * @param ready records that this task is ready to read
     * @param start releases both tasks together
     * @param code the code whose resource is read
     * @return the final decoded explanation
     * @throws InterruptedException if the test thread is interrupted while awaiting the barrier
     */
    @NotNull
    private static String readRepeatedly(@NotNull final CountDownLatch ready,
            @NotNull final CountDownLatch start,
            @NotNull final DiagnosticCode code)
            throws InterruptedException {
        ready.countDown();
        start.await();
        for (final int ignored : new int[512]) {
            ExplanationSource.classpath().find(code);
        }
        return ExplanationSource.classpath().find(code);
    }

    /**
     * Reads bytecode for a simple nested fixture without asking the loader under test for a resource.
     *
     * @param type the fixture class whose bytecode is isolated
     * @return the complete fixture bytecode
     * @throws IOException if the compiled fixture cannot be read
     */
    @NotNull
    private static byte[] isolatedClassBytes(@NotNull final Class<?> type) throws IOException {
        final String resourceName = "/" + type.getName().replace('.', '/') + ".class";
        try (final InputStream stream = Objects.requireNonNull(
                ExplanationSourceTest.class.getResourceAsStream(resourceName), "fixture class bytes")) {
            return stream.readAllBytes();
        }
    }

    /**
     * Asserts that strict decoding reports a malformed sequence without accepting replacement characters.
     *
     * @param bytes the malformed UTF-8 bytes
     */
    private static void assertInvalidUtf8(@NotNull final byte[] bytes) {
        assertThatThrownBy(() -> ClasspathExplanations.decode(bytes, "broken"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("explanation resource broken is not valid UTF-8")
                .hasCauseInstanceOf(MalformedInputException.class);
    }

    /**
     * Loads a fixture code through a resource source that fails only for its expected explanation path.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class FailingResourceClassLoader extends ClassLoader {

        /**
         * Path whose stream fails while the production lookup reads it.
         */
        @NotNull
        private static final String RESOURCE_PATH = "META-INF/aether-nodes/explain/zz-kit/BAD_PORT.md";

        /**
         * Bytecode for the fixture type defined by this loader.
         */
        @NotNull
        private final byte[] fixtureBytes;

        /**
         * Creates a loader that isolates the fixture type while delegating all dependencies to the test loader.
         *
         * @param fixtureBytes the compiled fixture bytecode
         */
        private FailingResourceClassLoader(@NotNull final byte[] fixtureBytes) {
            super(ExplanationSourceTest.class.getClassLoader());
            this.fixtureBytes = fixtureBytes;
        }

        /**
         * Defines the fixture type with this loader so its class-relative lookup reaches {@link #getResourceAsStream}.
         *
         * @return the isolated fixture type
         */
        @NotNull
        private Class<?> isolatedType() {
            return this.defineClass(IdentifierCodes.class.getName(), this.fixtureBytes, 0, this.fixtureBytes.length);
        }

        /**
         * Returns a stream that fails while the production code reads the isolated fixture's explanation resource.
         *
         * @param name the requested absolute resource name without a leading slash
         * @return a failing stream for the fixture resource, or {@code null} for every other resource
         */
        @Nullable
        @Override
        public InputStream getResourceAsStream(@NotNull final String name) {
            if (!RESOURCE_PATH.equals(name)) {
                return null;
            }
            return new FailingInputStream();
        }
    }

    /**
     * Fails every read so the class-path lookup reaches its {@link IOException} conversion path.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class FailingInputStream extends InputStream {

        /**
         * Refuses the first byte read.
         *
         * @return never returns normally
         * @throws IOException always, to model a failing resource stream
         */
        @Override
        public int read() throws IOException {
            throw new IOException("synthetic resource read failure");
        }

        /**
         * Refuses a bulk read without falling back to {@link #read()} for every byte.
         *
         * @param bytes destination bytes, which are never written
         * @param offset first destination offset, which is never read
         * @param length maximum requested byte count, which is never read
         * @return never returns normally
         * @throws IOException always, to model a failing resource stream
         */
        @Override
        public int read(@NotNull final byte[] bytes, final int offset, final int length) throws IOException {
            throw new IOException("synthetic resource bulk read failure");
        }
    }

    /**
     * Supplies numeric ids whose resources cover plain, class-body, missing, BOM and malformed content.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @SuppressWarnings("ImmutableEnumChecker")
    private enum ZzCodes implements DiagnosticCode {

        /**
         * Code backed by an ordinary explanation file.
         */
        PLAIN("ZZ0001"),

        /**
         * Code with an anonymous constant body backed by an explanation file.
         */
        BODY("ZZ0002") {
            /**
             * Keeps the constant-specific subclass observable without changing its code contract.
             *
             * @return the inherited stable id
             */
            @NotNull
            @Override
            public String summary() {
                return super.summary();
            }
        },

        /**
         * Code with no explanation file.
         */
        MISSING("ZZ0003"),

        /**
         * Code backed by a file beginning with a UTF-8 byte-order mark.
         */
        BOM("ZZ0004"),

        /**
         * Code backed by malformed UTF-8.
         */
        MALFORMED("ZZ0005"),

        /**
         * Code whose oversized resource is created in the test class path.
         */
        OVERSIZED("ZZ0006");

        /**
         * Shared numeric space initialized after the constants.
         */
        @NotNull
        private static final CodeSpace SPACE = CodeSpace.numeric("ZZ").build();

        /**
         * Stable wire id.
         */
        @NotNull
        private final String id;

        /**
         * Stores an id without dereferencing the later-initialized space.
         *
         * @param id the stable wire id
         */
        ZzCodes(@NotNull final String id) {
            this.id = id;
        }

        /**
         * Returns the fixture id.
         *
         * @return the stable wire id
         */
        @NotNull
        @Override
        public String id() {
            return this.id;
        }

        /**
         * Returns the numeric fixture space.
         *
         * @return the shared fixture space
         */
        @NotNull
        @Override
        public CodeSpace space() {
            return SPACE;
        }

        /**
         * Returns the error severity used by every fixture.
         *
         * @return {@link Severity#ERROR}
         */
        @NotNull
        @Override
        public Severity defaultSeverity() {
            return Severity.ERROR;
        }

        /**
         * Returns a stable test summary.
         *
         * @return {@code test explanation}
         */
        @NotNull
        @Override
        public String summary() {
            return "test explanation";
        }

        /**
         * Returns the wire id.
         *
         * @return the same value as {@link #id()}
         */
        @NotNull
        @Override
        public String toString() {
            return this.id;
        }
    }

    /**
     * Supplies one identifier-form fixture with a committed explanation.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @SuppressWarnings("ImmutableEnumChecker")
    private enum IdentifierCodes implements DiagnosticCode {

        /**
         * Identifier code backed by a resource.
         */
        BAD_PORT;

        /**
         * Shared identifier space initialized after the constant.
         */
        @NotNull
        private static final CodeSpace SPACE = CodeSpace.identifier("zz-kit").build();

        /**
         * Returns the identifier fixture id.
         *
         * @return {@code zz-kit:BAD_PORT}
         */
        @NotNull
        @Override
        public String id() {
            return "zz-kit:BAD_PORT";
        }

        /**
         * Returns the identifier fixture space.
         *
         * @return the shared fixture space
         */
        @NotNull
        @Override
        public CodeSpace space() {
            return SPACE;
        }

        /**
         * Returns the error severity.
         *
         * @return {@link Severity#ERROR}
         */
        @NotNull
        @Override
        public Severity defaultSeverity() {
            return Severity.ERROR;
        }

        /**
         * Returns the fixture summary.
         *
         * @return {@code bad port}
         */
        @NotNull
        @Override
        public String summary() {
            return "bad port";
        }

        /**
         * Returns the wire id.
         *
         * @return the same value as {@link #id()}
         */
        @NotNull
        @Override
        public String toString() {
            return this.id();
        }
    }

    /**
     * Supplies an invalid SPI implementation for path-traversal rejection.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @SuppressWarnings("ImmutableEnumChecker")
    private enum BrokenCode implements DiagnosticCode {

        /**
         * Invalid id containing path traversal syntax.
         */
        TRAVERSAL;

        /**
         * Real space that deliberately rejects the invalid id.
         */
        @NotNull
        private static final CodeSpace SPACE = CodeSpace.numeric("ZZ").build();

        /**
         * Returns the deliberately invalid id.
         *
         * @return {@code ../evil}
         */
        @NotNull
        @Override
        public String id() {
            return "../evil";
        }

        /**
         * Returns the real numeric space used for validation.
         *
         * @return the rejecting fixture space
         */
        @NotNull
        @Override
        public CodeSpace space() {
            return SPACE;
        }

        /**
         * Returns the fixture severity.
         *
         * @return {@link Severity#ERROR}
         */
        @NotNull
        @Override
        public Severity defaultSeverity() {
            return Severity.ERROR;
        }

        /**
         * Returns the fixture summary.
         *
         * @return {@code broken}
         */
        @NotNull
        @Override
        public String summary() {
            return "broken";
        }

        /**
         * Returns the deliberately invalid wire id.
         *
         * @return the same value as {@link #id()}
         */
        @NotNull
        @Override
        public String toString() {
            return this.id();
        }
    }
}
