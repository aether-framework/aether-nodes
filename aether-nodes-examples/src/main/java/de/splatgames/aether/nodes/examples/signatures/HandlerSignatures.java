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

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.render.ShortRenderer;
import de.splatgames.aether.nodes.diagnostic.report.DiagnosticSink;
import de.splatgames.aether.nodes.kit.jvmsig.CompiledMethod;
import de.splatgames.aether.nodes.kit.jvmsig.Imports;
import de.splatgames.aether.nodes.kit.jvmsig.JavaSignatures;
import de.splatgames.aether.nodes.kit.jvmsig.SignatureCompiler;
import de.splatgames.aether.nodes.kit.jvmsig.SignatureContext;
import de.splatgames.aether.nodes.kit.jvmsig.SignatureInput;
import de.splatgames.aether.nodes.kit.jvmsig.SignatureResult;
import de.splatgames.aether.nodes.kit.jvmsig.UnknownClassPolicy;
import de.splatgames.aether.nodes.kit.jvmsig.oracle.ClassOracle;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;

import java.io.IOException;
import java.lang.constant.MethodTypeDesc;
import java.util.Objects;

/**
 * Demonstrates three levels of the JVM-signature kit for an application's handler methods.
 *
 * <h2>Literal shape</h2>
 * {@link #ON_PACKET} compiles a trusted source literal once during class initialization. A typo in that literal fails
 * initialization with the kit's concise diagnostic exception instead of preserving an invalid descriptor.
 *
 * <h2>User text</h2>
 * {@link #parseHandler(String, Appendable)} reuses one compiler configured for {@code java.util} and {@code java.nio}.
 * It resolves classes through the defining class loader, reports unknown classes as errors and renders every diagnostic
 * to the supplied appendable. Fully qualified names remain available when a package is not imported.
 *
 * <h2>Host-embedded text</h2>
 * {@link #embedded(SourceMap, SourceUnit, int, int, DiagnosticSink)}
 * compiles a range inside a caller-owned source unit. Diagnostics retain the host file's name and offsets and are
 * forwarded in source order.
 *
 * <p>The shared compiler and caching oracle are thread-safe. All methods are safe for concurrent calls and retain no
 * per-call state.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see JavaSignatures
 * @see SignatureCompiler
 */
public final class HandlerSignatures {

    /**
     * Descriptor of the fixed handler shape, compiled once from a readable literal.
     */
    // @formatter:off
    // @start region="handlerSignaturesLiteral"
    @NotNull
    public static final MethodTypeDesc ON_PACKET =
            JavaSignatures.methodType("void onPacket(String channel, byte[] payload)");
    // @end
    // @formatter:on

    /**
     * Compiler reused for untrusted standalone and host-embedded method text.
     */
    // @formatter:off
    // @start region="handlerSignaturesCompiler"
    @NotNull
    private static final SignatureCompiler COMPILER = SignatureCompiler.builder()
            .imports(Imports.builder().onDemand("java.util").onDemand("java.nio").build())
            .oracle(ClassOracle.caching(ClassOracle.classLoader(
                    Objects.requireNonNull(HandlerSignatures.class.getClassLoader(), "class loader")), 4_096))
            .unknownClasses(UnknownClassPolicy.ERROR)
            .build();
    // @end
    // @formatter:on

    /**
     * Prevents instantiation of the static example facade.
     *
     * @throws AssertionError always
     */
    private HandlerSignatures() {
        throw new AssertionError("no instances");
    }

    /**
     * Compiles one standalone method signature and renders every diagnostic in short form.
     *
     * <p>A successful call writes nothing and returns the erased method descriptor. Malformed text and unresolved types
     * return {@code null}; each diagnostic is written as one line ending in LF. The renderer uses one-based code-point
     * columns over the standalone source named {@code <signature>}.
     *
     * @param signature user-provided Java-like method signature
     * @param errors destination for rendered diagnostics
     * @return the method descriptor, or {@code null} if compilation reports an error
     * @throws NullPointerException if {@code signature} or {@code errors} is {@code null}
     * @throws IOException if {@code errors} rejects written diagnostic text
     */
    @Nullable
    public static MethodTypeDesc parseHandler(@NotNull final String signature, @NotNull final Appendable errors)
            throws IOException {
        // @formatter:off
        // @start region="handlerSignaturesParse"
        Objects.requireNonNull(signature, "signature");
        Objects.requireNonNull(errors, "errors");
        final SignatureResult<CompiledMethod> result =
                COMPILER.method(SignatureInput.of(signature), SignatureContext.none());
        if (!result.diagnostics().isEmpty()) {
            ShortRenderer.standard().renderAll(result.diagnostics(),
                    Objects.requireNonNull(result.sourceMap(), "diagnostic source map"), errors);
        }
        @Nullable final CompiledMethod value = result.value();
        return value == null ? null : value.methodTypeDesc();
        // @end
        // @formatter:on
    }

    /**
     * Compiles one method signature stored in a range of a host source unit.
     *
     * <p>All diagnostics are passed to {@code hostReport} in source order and retain spans into {@code host}. Bad
     * signature text returns {@code null}; invalid source ownership or offsets are caller errors and propagate.
     *
     * @param sources source map that owns {@code host}
     * @param host host source unit containing the signature text
     * @param start inclusive UTF-16 offset of the signature text
     * @param end exclusive UTF-16 offset of the signature text
     * @param hostReport destination for diagnostics with host provenance
     * @return the compiled method, or {@code null} if compilation reports an error
     * @throws NullPointerException if {@code sources}, {@code host}, or {@code hostReport} is {@code null}
     * @throws IllegalArgumentException if {@code host} does not belong to {@code sources}
     * @throws IndexOutOfBoundsException if {@code start} or {@code end} lies outside {@code host}, or start exceeds end
     */
    @Nullable
    public static CompiledMethod embedded(@NotNull final SourceMap sources, @NotNull final SourceUnit host,
                                          @Range(from = 0, to = Integer.MAX_VALUE) final int start,
                                          @Range(from = 0, to = Integer.MAX_VALUE) final int end,
                                          @NotNull final DiagnosticSink hostReport) {
        // @formatter:off
        // @start region="handlerSignaturesEmbedded"
        Objects.requireNonNull(sources, "sources");
        Objects.requireNonNull(host, "host");
        Objects.requireNonNull(hostReport, "hostReport");
        final SignatureResult<CompiledMethod> result = COMPILER.method(
                SignatureInput.of(sources, host, start, end), SignatureContext.none());
        for (final Diagnostic diagnostic : result.diagnostics()) {
            hostReport.accept(diagnostic);
        }
        return result.value();
        // @end
        // @formatter:on
    }

    /**
     * Prints an erased method descriptor as concise Java-like parameter and return types.
     *
     * <p>Method names and parameter names are not part of a {@link MethodTypeDesc}; for example, {@link #ON_PACKET}
     * renders as {@code void (String, byte[])}.
     *
     * @param descriptor descriptor to print
     * @return concise Java-like text for the descriptor
     * @throws NullPointerException if {@code descriptor} is {@code null}
     */
    @NotNull
    public static String describe(@NotNull final MethodTypeDesc descriptor) {
        // @formatter:off
        // @start region="handlerSignaturesDescribe"
        return JavaSignatures.toJavaLike(Objects.requireNonNull(descriptor, "descriptor"));
        // @end
        // @formatter:on
    }
}
