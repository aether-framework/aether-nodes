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

package de.splatgames.aether.nodes.examples.signatures;

import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import de.splatgames.aether.nodes.diagnostic.render.ShortRenderer;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.kit.jvmsig.CompiledMethod;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.lang.constant.MethodTypeDesc;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Tests the literal, reusable-compiler and host-embedded signature examples.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class HandlerSignaturesTest {

    /**
     * Expected short diagnostic for the intentionally misspelled standalone type.
     */
    private static final String STRIN_ERROR =
            "<signature>:1:15: error[AN1075]: cannot resolve type `Strin`\n";

    @Test
    @DisplayName("compiles and reverses the fixed handler descriptor")
    void compilesFixedHandlerDescriptor() {
        assertAll(
                () -> assertEquals("(Ljava/lang/String;[B)V", HandlerSignatures.ON_PACKET.descriptorString()),
                () -> assertEquals("void (String, byte[])",
                        HandlerSignatures.describe(HandlerSignatures.ON_PACKET)));
    }

    @Test
    @DisplayName("compiles fully qualified standalone text without writing diagnostics")
    void compilesStandaloneHandler() throws IOException {
        final StringBuilder errors = new StringBuilder();
        final MethodTypeDesc descriptor = HandlerSignatures.parseHandler(
                "java.nio.ByteBuffer read(java.nio.file.Path file)", errors);

        assertAll(
                () -> assertNotNull(descriptor),
                () -> assertEquals("(Ljava/nio/file/Path;)Ljava/nio/ByteBuffer;", descriptor.descriptorString()),
                () -> assertEquals("", errors.toString()));
    }

    @Test
    @DisplayName("renders unresolved standalone types with exact short positions")
    void rendersUnknownStandaloneTypes() throws IOException {
        final StringBuilder typoErrors = new StringBuilder();
        final MethodTypeDesc typo = HandlerSignatures.parseHandler(
                "void onPacket(Strin channel, byte[] payload)", typoErrors);
        final StringBuilder importErrors = new StringBuilder();
        final MethodTypeDesc missingImport = HandlerSignatures.parseHandler(
                "ByteBuffer read(Path file)", importErrors);

        assertAll(
                () -> assertNull(typo),
                () -> assertEquals(STRIN_ERROR, typoErrors.toString()),
                () -> assertNull(missingImport),
                () -> assertEquals("<signature>:1:17: error[AN1075]: cannot resolve type `Path`\n",
                        importErrors.toString()));
    }

    @Test
    @DisplayName("resolves imported nested generic classes to their binary name")
    void resolvesNestedGenericClass() throws IOException {
        final StringBuilder errors = new StringBuilder();
        final MethodTypeDesc descriptor = HandlerSignatures.parseHandler(
                "void f(Map.Entry<String, Integer> e)", errors);

        assertAll(
                () -> assertNotNull(descriptor),
                () -> assertEquals("(Ljava/util/Map$Entry;)V", descriptor.descriptorString()),
                () -> assertEquals("", errors.toString()));
    }

    @Test
    @DisplayName("preserves host provenance for embedded signature diagnostics")
    void preservesEmbeddedHostProvenance() throws IOException {
        final String text = "handler \"void onPacket(Strin channel, byte[] payload)\";\n";
        final SourceMap sources = SourceMap.create();
        final SourceUnit host = sources.addRoot(SourceText.of("plugin.manifest", text));
        final int start = text.indexOf('"') + 1;
        final int end = text.lastIndexOf('"');
        final Diagnostics diagnostics = Diagnostics.create();

        final CompiledMethod method = HandlerSignatures.embedded(sources, host, start, end, diagnostics.asSink());
        final DiagnosticList reported = diagnostics.finish();

        assertAll(
                () -> assertNull(method),
                () -> assertEquals("plugin.manifest:1:24: error[AN1075]: cannot resolve type `Strin`\n",
                        ShortRenderer.standard().renderToString(reported, sources)));
    }

    @Test
    @DisplayName("returns a compiled value for a valid embedded range")
    void compilesEmbeddedRange() {
        final String text = "handler \"void onPacket(String channel, byte[] payload)\";\n";
        final SourceMap sources = SourceMap.create();
        final SourceUnit host = sources.addRoot(SourceText.of("plugin.manifest", text));
        final int start = text.indexOf('"') + 1;
        final int end = text.lastIndexOf('"');
        final Diagnostics diagnostics = Diagnostics.create();

        final CompiledMethod method = HandlerSignatures.embedded(sources, host, start, end, diagnostics.asSink());

        assertAll(
                () -> assertNotNull(method),
                () -> assertEquals("onPacket", method.name()),
                () -> assertTrue(diagnostics.finish().isEmpty()));
    }

    @Test
    @DisplayName("rejects a host from another map and ranges outside the host")
    void validatesEmbeddedSourceAndRange() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit host = sources.addRoot(SourceText.of("host", "void f()"));
        final Diagnostics diagnostics = Diagnostics.create();

        assertAll(
                () -> assertThrows(IllegalArgumentException.class,
                        () -> HandlerSignatures.embedded(SourceMap.create(), host, 0, host.length(),
                                diagnostics.asSink())),
                () -> assertThrows(IndexOutOfBoundsException.class,
                        () -> HandlerSignatures.embedded(sources, host, 0, host.length() + 1,
                                diagnostics.asSink())));
    }

    @Test
    @DisplayName("accepts CRLF after a complete standalone signature")
    void acceptsTrailingCrLf() throws IOException {
        final StringBuilder errors = new StringBuilder();
        final MethodTypeDesc descriptor = HandlerSignatures.parseHandler("void f()\r\n", errors);

        assertAll(
                () -> assertNotNull(descriptor),
                () -> assertEquals("()V", descriptor.descriptorString()),
                () -> assertEquals("", errors.toString()));
    }

    @Test
    @DisplayName("validates every public reference argument")
    void validatesReferenceArguments() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit host = sources.addRoot(SourceText.of("host", "void f()"));
        final Diagnostics diagnostics = Diagnostics.create();

        assertAll(
                () -> assertEquals("signature",
                        assertThrows(NullPointerException.class,
                                () -> HandlerSignatures.parseHandler(null, new StringBuilder())).getMessage()),
                () -> assertEquals("errors",
                        assertThrows(NullPointerException.class,
                                () -> HandlerSignatures.parseHandler("void f()", null)).getMessage()),
                () -> assertEquals("sources",
                        assertThrows(NullPointerException.class,
                                () -> HandlerSignatures.embedded(null, host, 0, host.length(),
                                        diagnostics.asSink())).getMessage()),
                () -> assertEquals("host",
                        assertThrows(NullPointerException.class,
                                () -> HandlerSignatures.embedded(sources, null, 0, 0,
                                        diagnostics.asSink())).getMessage()),
                () -> assertEquals("hostReport",
                        assertThrows(NullPointerException.class,
                                () -> HandlerSignatures.embedded(sources, host, 0, host.length(), null)).getMessage()),
                () -> assertEquals("descriptor",
                        assertThrows(NullPointerException.class,
                                () -> HandlerSignatures.describe(null)).getMessage()));
    }

    @Test
    @DisplayName("propagates appendable failures from the diagnostic path")
    void propagatesAppendableFailure() {
        final IOException expected = new IOException("closed");
        final Appendable errors = new Appendable() {
            @Override
            @NotNull
            public Appendable append(@Nullable final CharSequence value) throws IOException {
                throw expected;
            }

            @Override
            @NotNull
            public Appendable append(@Nullable final CharSequence value, final int start, final int end)
                    throws IOException {
                throw expected;
            }

            @Override
            @NotNull
            public Appendable append(final char value) throws IOException {
                throw expected;
            }
        };

        final IOException actual = assertThrows(IOException.class,
                () -> HandlerSignatures.parseHandler("void f(Strin x)", errors));

        assertSame(expected, actual);
    }

    @Test
    @DisplayName("shares the compiler safely across concurrent callers")
    void supportsConcurrentCompilation() throws InterruptedException {
        final CountDownLatch start = new CountDownLatch(1);
        final AtomicReference<Throwable> failure = new AtomicReference<>();
        final List<Thread> threads = new ArrayList<>();
        for (int threadIndex = 0; threadIndex < 4; threadIndex++) {
            final int worker = threadIndex;
            threads.add(Thread.ofPlatform().name("handler-signature-" + worker).unstarted(() -> {
                try {
                    if (!start.await(60, TimeUnit.SECONDS)) {
                        throw new AssertionError("start latch timed out");
                    }
                    for (int iteration = 0; iteration < 50; iteration++) {
                        final boolean good = (iteration & 1) == 0;
                        final StringBuilder errors = new StringBuilder();
                        final MethodTypeDesc descriptor = HandlerSignatures.parseHandler(good
                                ? "void onPacket(String channel, byte[] payload)"
                                : "void onPacket(Strin channel, byte[] payload)", errors);
                        if (good) {
                            if (descriptor == null
                                    || !"(Ljava/lang/String;[B)V".equals(descriptor.descriptorString())
                                    || !errors.isEmpty()) {
                                throw new AssertionError("wrong successful result in worker " + worker);
                            }
                        } else if (descriptor != null || !STRIN_ERROR.contentEquals(errors)) {
                            throw new AssertionError("wrong failed result in worker " + worker);
                        }
                    }
                } catch (final Throwable throwable) {
                    failure.compareAndSet(null, throwable);
                }
            }));
        }
        for (final Thread thread : threads) {
            thread.start();
        }
        start.countDown();
        for (final Thread thread : threads) {
            assertTrue(thread.join(Duration.ofSeconds(60)), () -> thread.getName() + " did not terminate");
            assertFalse(thread.isAlive(), () -> thread.getName() + " is still alive");
        }

        if (failure.get() != null) {
            throw assertInstanceOf(AssertionError.class, failure.get());
        }
    }
}
