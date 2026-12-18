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
import de.splatgames.aether.nodes.diagnostic.report.DiagnosticSink;
import de.splatgames.aether.nodes.kit.jvmsig.CompiledMethod;
import de.splatgames.aether.nodes.kit.jvmsig.FeaturePolicy;
import de.splatgames.aether.nodes.kit.jvmsig.Imports;
import de.splatgames.aether.nodes.kit.jvmsig.SignatureCompiler;
import de.splatgames.aether.nodes.kit.jvmsig.SignatureContext;
import de.splatgames.aether.nodes.kit.jvmsig.SignatureFeature;
import de.splatgames.aether.nodes.kit.jvmsig.SignatureInput;
import de.splatgames.aether.nodes.kit.jvmsig.SignatureResult;
import de.splatgames.aether.nodes.kit.jvmsig.UnknownClassPolicy;
import de.splatgames.aether.nodes.kit.jvmsig.oracle.ClassBytesSource;
import de.splatgames.aether.nodes.kit.jvmsig.oracle.ClassOracle;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;
import org.jetbrains.annotations.Unmodifiable;

import java.lang.classfile.ClassFile;
import java.lang.classfile.ClassSignature;
import java.lang.classfile.attribute.ExceptionsAttribute;
import java.lang.classfile.attribute.MethodParameterInfo;
import java.lang.classfile.attribute.MethodParametersAttribute;
import java.lang.classfile.attribute.SignatureAttribute;
import java.lang.constant.ClassDesc;
import java.lang.reflect.AccessFlag;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Compiles handler signatures embedded in host-file string literals against project class bytes.
 *
 * <h2>Resolution context</h2>
 * The compiler resolves the current package {@code com.acme.net}, on-demand types from {@code java.util}, and the
 * single imported interface {@code com.acme.net.codec.Frame}. The declaring handler class contributes the class type
 * parameter {@code M extends Frame}, which the emitted interface declares in its generic class signature. Project
 * classes are read lazily from the supplied {@link ClassBytesSource}; the platform oracle is the fallback. Unknown
 * classes are errors and annotations are rejected.
 *
 * <h2>Host scanning</h2>
 * {@link #compileAll(SourceMap, SourceUnit, DiagnosticSink)} treats each pair of double quotes on one line as one
 * signature literal. Quotes have no escape syntax. An unterminated opening quote reports one host diagnostic through
 * the supplied sink, and scanning resumes on the following line.
 *
 * <h2>Emission</h2>
 * {@link #emitHandlerInterface(List)} emits a public abstract interface with one abstract method per compiled value.
 * Generic signatures, declared exceptions and parameter names are retained through standard class-file attributes.
 *
 * <p>Instances are immutable and thread-safe when the supplied byte source is thread-safe and deterministic. The oracle
 * cache retains at most 10,000 class-name answers. Compilation and host scanning are linear in their input sizes within
 * the signature compiler's configured limits.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see HandlerSignatures
 * @see SignatureCompiler
 */
public final class EmbeddedSignatures {

    /**
     * Binary descriptor of the interface emitted by {@link #emitHandlerInterface(List)}.
     */
    @NotNull
    public static final ClassDesc HANDLER = ClassDesc.of("com.acme.net.Session$Handler");

    /**
     * Declaring-class context that makes the class type parameter {@code M extends Frame} visible.
     */
    // @formatter:off
    // @start region="embeddedSignaturesContext"
    @NotNull
    public static final SignatureContext HANDLER_CONTEXT = SignatureContext.builder()
            .declaringClass(HANDLER)
            .classTypeParameters("<M extends Frame>")
            .build();
    // @end
    // @formatter:on

    /**
     * Generic class-file signature declaring the handler's {@code M} interface bound.
     */
    @NotNull
    private static final ClassSignature HANDLER_SIGNATURE =
            ClassSignature.parseFrom("<M::Lcom/acme/net/codec/Frame;>Ljava/lang/Object;");

    /**
     * Compiler configured with project and platform class knowledge.
     */
    @NotNull
    private final SignatureCompiler compiler;

    /**
     * Creates an immutable embedder around one configured compiler.
     *
     * @param compiler configured compiler to retain
     * @throws NullPointerException if {@code compiler} is {@code null}
     */
    private EmbeddedSignatures(@NotNull final SignatureCompiler compiler) {
        this.compiler = Objects.requireNonNull(compiler, "compiler");
    }

    /**
     * Creates an embedder whose class oracle reads project output lazily and falls back to platform classes.
     *
     * <p>The source is invoked only when a compilation needs a class-name answer. Exceptions from the source propagate
     * unchanged. Malformed returned bytes are treated as an unknown class and produce {@code AN1075} when used. When
     * emitting handlers, the source must define {@code com/acme/net/codec/Frame} as an interface: the handler class
     * signature uses the JVM interface-bound form for {@code M extends Frame}.
     *
     * @param projectOutput source of class-file bytes by internal JVM name
     * @return a new independently cached embedder
     * @throws NullPointerException if {@code projectOutput} is {@code null}
     */
    @NotNull
    @Contract("_ -> new")
    public static EmbeddedSignatures of(@NotNull final ClassBytesSource projectOutput) {
        // @formatter:off
        // @start region="embeddedSignaturesCompiler"
        Objects.requireNonNull(projectOutput, "projectOutput");
        final ClassOracle oracle = ClassOracle.caching(
                ClassOracle.fromClassBytes(projectOutput).orElse(ClassOracle.platform()), 10_000);
        final Imports imports = Imports.builder()
                .currentPackage("com.acme.net")
                .onDemand("java.util")
                .single("com.acme.net.codec.Frame")
                .build();
        final SignatureCompiler compiler = SignatureCompiler.builder()
                .imports(imports)
                .oracle(oracle)
                .unknownClasses(UnknownClassPolicy.ERROR)
                .feature(SignatureFeature.ANNOTATIONS, FeaturePolicy.REJECT)
                .build();
        return new EmbeddedSignatures(compiler);
        // @end
        // @formatter:on
    }

    /**
     * Returns the immutable compiler used by this embedder.
     *
     * @return the configured shared compiler
     */
    @NotNull
    public SignatureCompiler compiler() {
        return this.compiler;
    }

    /**
     * Compiles one method signature stored in a host source range.
     *
     * <p>Diagnostics retain host provenance and are forwarded to {@code hostReport} in source order. Malformed
     * signature text returns {@code null}. A project output exception propagates unchanged, while malformed class bytes
     * behave as an unknown class.
     *
     * @param sources source map that owns {@code host}
     * @param host host source unit containing the signature
     * @param start inclusive UTF-16 start offset of the signature
     * @param end exclusive UTF-16 end offset of the signature
     * @param hostReport destination for diagnostics with host provenance
     * @return the compiled method, or {@code null} if signature compilation reports an error
     * @throws NullPointerException if {@code sources}, {@code host}, or {@code hostReport} is {@code null}
     * @throws IllegalArgumentException if {@code host} does not belong to {@code sources}, or if the configured class
     *                                  type-parameter context cannot be parsed or resolved
     * @throws IndexOutOfBoundsException if the range lies outside {@code host}, or start exceeds end
     */
    @Nullable
    public CompiledMethod compile(@NotNull final SourceMap sources, @NotNull final SourceUnit host,
                                  @Range(from = 0, to = Integer.MAX_VALUE) final int start,
                                  @Range(from = 0, to = Integer.MAX_VALUE) final int end,
                                  @NotNull final DiagnosticSink hostReport) {
        // @formatter:off
        // @start region="embeddedSignaturesCompile"
        Objects.requireNonNull(sources, "sources");
        Objects.requireNonNull(host, "host");
        Objects.requireNonNull(hostReport, "hostReport");
        final SignatureResult<CompiledMethod> result = this.compiler.method(
                SignatureInput.of(sources, host, start, end), HANDLER_CONTEXT);
        for (final Diagnostic diagnostic : result.diagnostics()) {
            hostReport.accept(diagnostic);
        }
        return result.value();
        // @end
        // @formatter:on
    }

    /**
     * Compiles every unescaped, same-line double-quoted signature literal in one host unit.
     *
     * <p>Scanning proceeds left to right. Successful methods are returned in source order; failed literals contribute
     * diagnostics only. A quote without a matching quote before LF, CR or end of text reports an un-coded error
     * spanning from the opening quote to the line end. Empty text returns an empty list without reporting anything.
     *
     * @param sources source map that owns {@code host}
     * @param host host source unit to scan
     * @param hostReport destination for scanner and compiler diagnostics in source order
     * @return an unmodifiable list of successfully compiled methods in source order
     * @throws NullPointerException if {@code sources}, {@code host}, or {@code hostReport} is {@code null}
     * @throws IllegalArgumentException if {@code host} does not belong to {@code sources}, or if the configured context
     *                                  cannot be resolved
     */
    @NotNull
    public @Unmodifiable List<CompiledMethod> compileAll(@NotNull final SourceMap sources,
                                                          @NotNull final SourceUnit host,
                                                          @NotNull final DiagnosticSink hostReport) {
        Objects.requireNonNull(sources, "sources");
        Objects.requireNonNull(host, "host");
        Objects.requireNonNull(hostReport, "hostReport");
        if (host.map() != sources) {
            throw new IllegalArgumentException("host does not belong to sources");
        }
        final SourceText text = host.text();
        final List<CompiledMethod> compiled = new ArrayList<>();
        for (int offset = 0; offset < text.length();) {
            if (text.charAt(offset) != '"') {
                offset++;
                continue;
            }
            final int open = offset;
            final int[] cursor = {open + 1};
            while (cursor[0] < text.length()
                    && text.charAt(cursor[0]) != '"'
                    && text.charAt(cursor[0]) != '\n'
                    && text.charAt(cursor[0]) != '\r') {
                cursor[0]++;
            }
            if (cursor[0] < text.length() && text.charAt(cursor[0]) == '"') {
                @Nullable final CompiledMethod method =
                        this.compile(sources, host, open + 1, cursor[0], hostReport);
                if (method != null) {
                    compiled.add(method);
                }
                offset = cursor[0] + 1;
            } else {
                hostReport.accept(Diagnostic.error(host.span(open, cursor[0]), "unterminated signature literal"));
                if (cursor[0] < text.length() && text.charAt(cursor[0]) == '\r'
                        && cursor[0] + 1 < text.length() && text.charAt(cursor[0] + 1) == '\n') {
                    offset = cursor[0] + 2;
                } else if (cursor[0] < text.length()) {
                    offset = cursor[0] + 1;
                } else {
                    offset = cursor[0];
                }
            }
        }
        return List.copyOf(compiled);
    }

    /**
     * Emits the configured handler interface with one abstract method for each compiled signature.
     *
     * <p>Input order becomes class-file method order. Equal inputs produce equal bytes. The interface declares
     * {@code M extends Frame} in its generic class signature; method generic signatures, declared exceptions, parameter
     * names and varargs flags are included when present. The returned byte array is fresh. An empty list emits a valid
     * interface without methods.
     *
     * @param handlers compiled handler methods in emission order
     * @return fresh deterministic class-file bytes for {@link #HANDLER}
     * @throws NullPointerException if {@code handlers} or one of its elements is {@code null}
     * @throws IllegalArgumentException if two methods have the same name and descriptor
     */
    @NotNull
    public static byte[] emitHandlerInterface(@NotNull final List<CompiledMethod> handlers) {
        final List<CompiledMethod> copied = List.copyOf(Objects.requireNonNull(handlers, "handlers"));
        final Set<String> seen = new LinkedHashSet<>();
        for (final CompiledMethod handler : copied) {
            final String key = handler.name() + handler.descriptor();
            if (!seen.add(key)) {
                throw new IllegalArgumentException("duplicate handler: " + key);
            }
        }
        return ClassFile.of().build(HANDLER, classBuilder -> {
            classBuilder.withFlags(AccessFlag.PUBLIC, AccessFlag.INTERFACE, AccessFlag.ABSTRACT);
            classBuilder.with(SignatureAttribute.of(HANDLER_SIGNATURE));
            for (final CompiledMethod handler : copied) {
                // @formatter:off
                // @start region="embeddedSignaturesEmit"
                final int flags = ClassFile.ACC_PUBLIC | ClassFile.ACC_ABSTRACT
                        | (handler.isVarargs() ? ClassFile.ACC_VARARGS : 0);
                classBuilder.withMethod(handler.name(), handler.methodTypeDesc(), flags, methodBuilder -> {
                            if (handler.signatureAttribute() != null) {
                                methodBuilder.with(SignatureAttribute.of(handler.methodSignature()));
                            }
                            if (!handler.exceptionTypes().isEmpty()) {
                                methodBuilder.with(ExceptionsAttribute.ofSymbols(handler.exceptionTypes()));
                            }
                            final List<MethodParameterInfo> parameters = handler.parameterNames().stream()
                                    .map((@Nullable final String name) -> MethodParameterInfo.ofParameter(
                                            Optional.ofNullable(name), 0))
                                    .toList();
                            methodBuilder.with(MethodParametersAttribute.of(parameters));
                        });
                // @end
                // @formatter:on
            }
        });
    }

    /**
     * Returns a bounded description of the retained compiler configuration.
     *
     * @return text beginning with {@code EmbeddedSignatures[}
     */
    @Override
    @NotNull
    public String toString() {
        return "EmbeddedSignatures[" + this.compiler + "]";
    }
}
