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

package de.splatgames.aether.nodes.kit.jvmsig.print;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.kit.jvmsig.KitJvmsigCodes;
import de.splatgames.aether.nodes.kit.jvmsig.SignatureResult;
import de.splatgames.aether.nodes.kit.jvmsig.model.ClassHeaderModel;
import de.splatgames.aether.nodes.kit.jvmsig.model.JvmType;
import de.splatgames.aether.nodes.kit.jvmsig.model.MethodModel;
import de.splatgames.aether.nodes.kit.jvmsig.model.Parameter;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.lang.constant.ClassDesc;
import java.lang.constant.MethodTypeDesc;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Renders JVM descriptors, resolved models, and raw method signatures as deterministic Java-like text.
 *
 * <p>The printer never consults a class oracle. Imports select the first spelling that is safe against known formal
 * type
 * variables, the declaration name, single imports, and java.lang ambiguity. A caller that needs compile-print-compile
 * equality uses the same imports for the compiler and printer, uses dollar separators when binary names can contain a
 * literal dollar sign, and supplies an oracle that knows every printed class. Classes hidden behind current-package or
 * on-demand imports must not share a printed simple name because imports do not enumerate those classes.
 *
 * <h2>Methods</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=signaturePrinterMethod :
 * final SignatureCompiler compiler = SignatureCompiler.builder()
 *         .imports(Imports.builder().onDemand("java.util").build())
 *         .build();
 * final CompiledMethod sort = compiler.method(
 *         "<T extends Comparable<? super T>> void sort(List<T> list)")
 *         .valueOrThrow();
 * final String text = SignaturePrinter.method(
 *         sort.model(), SignaturePrintOptions.defaults().withImports(compiler.imports()));
 * // text -> <T extends Comparable<? super T>> void sort(List<T> list)
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Malformed JVM signatures</h2>
 * <p>{@link #methodSignature(String, String, SignaturePrintOptions)} accepts the JVMS method-signature grammar and
 * returns {@code AN1096} rather than throwing for malformed text, invalid void placement, excessive array rank, or more
 * than 65,535 UTF-16 units. Diagnostic offsets are offsets in an unchanged private source named
 * {@code <signature>}.
 * <!-- @formatter:off -->
 * {@snippet lang=java id=signaturePrinterMalformed :
 * final SignatureResult<String> result = SignaturePrinter.methodSignature(
 *         "(TT;", null, SignaturePrintOptions.defaults());
 * final String code = result.diagnostics().codeIds().getFirst();
 * // code -> AN1096
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Performance</h2>
 * <p>Descriptor and model printing walk each caller-held model once plus one iterative shadow-name pass. For a model of
 * {@code m} nodes and {@code c} class nodes, work is proportional to {@code m + c * k * (I + 1)}, where {@code I} is
 * the number of import entries and {@code k} is the longest class or import name. Those methods have no cancellation
 * overload because the caller already holds the complete value.
 * Raw-signature printing is linear in at most 65,535 input units plus the same rendering cost. Every input-shaped
 * traversal is iterative.
 *
 * <h2>Thread safety</h2>
 * <p>The static facade is stateless and thread-safe. Every call allocates independent buffers and work stacks.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see SignaturePrintOptions
 */
public final class SignaturePrinter {

    /**
     * Maximum UTF-16 length representable by the signature entry contract.
     */
    private static final int MAX_SIGNATURE_LENGTH = 65_535;

    /**
     * Prevents instantiation of the static facade.
     */
    private SignaturePrinter() {
        throw new AssertionError("no instances");
    }

    /**
     * Renders a constant type descriptor.
     *
     * <p>Primitive and void descriptors become Java keywords; arrays append one {@code []} per dimension. Class names
     * use the configured separator and imports with no type-variable shadows.
     *
     * @param type primitive, void, array, class, or interface descriptor
     * @param options rendering options
     * @return Java-like type text
     * @throws NullPointerException if an argument is {@code null}
     */
    @Contract(pure = true)
    @NotNull
    public static String type(@NotNull final ClassDesc type,
            @NotNull final SignaturePrintOptions options) {
        return new TypeTextWriter(
                Objects.requireNonNull(options, "options"), Set.of())
                .type(Objects.requireNonNull(type, "type"));
    }

    /**
     * Renders a constant method descriptor with no parameter names.
     *
     * <p>A non-null, non-empty {@code name} is copied verbatim and is never validated. When the option's varargs flag
     * is
     * set and the final parameter is an array, only its final {@code []} becomes {@code ...}.
     *
     * @param descriptor constant method descriptor
     * @param name optional verbatim method name; {@code ""} behaves like {@code null}
     * @param options rendering options
     * @return text such as {@code void foo(String, int[])}
     * @throws NullPointerException if {@code descriptor} or {@code options} is {@code null}
     */
    @Contract(pure = true)
    @NotNull
    public static String method(@NotNull final MethodTypeDesc descriptor,
            @Nullable final String name,
            @NotNull final SignaturePrintOptions options) {
        final SignaturePrintOptions checked = Objects.requireNonNull(options, "options");
        return new TypeTextWriter(checked, Set.of())
                .method(Objects.requireNonNull(descriptor, "descriptor"), name, checked.varargs());
    }

    /**
     * Renders one resolved JVM type using every occurring type-variable name as a shortening shadow.
     *
     * @param type immutable resolved type
     * @param options rendering options
     * @return Java-like type text
     * @throws NullPointerException if an argument is {@code null}
     */
    @Contract(pure = true)
    @NotNull
    public static String type(@NotNull final JvmType type,
            @NotNull final SignaturePrintOptions options) {
        final JvmType checkedType = Objects.requireNonNull(type, "type");
        final Set<String> shadows = TypeTextWriter.shadows(List.of(checkedType));
        return new TypeTextWriter(Objects.requireNonNull(options, "options"), shadows).type(checkedType);
    }

    /**
     * Renders one resolved method or constructor declaration.
     *
     * <p>Formal parameters, parameter names, and declared exceptions preserve model order. Constructors omit their
     * result and all synthetic JVM parameters. A model prints {@code ...} exactly when
     * {@link MethodModel#isVarargs()} is true; {@link SignaturePrintOptions#varargs()} is ignored.
     *
     * @param method immutable resolved model
     * @param options rendering options
     * @return Java-like method or constructor declaration
     * @throws NullPointerException if an argument is {@code null}
     */
    @Contract(pure = true)
    @NotNull
    public static String method(@NotNull final MethodModel method,
            @NotNull final SignaturePrintOptions options) {
        final MethodModel checkedMethod = Objects.requireNonNull(method, "method");
        final List<JvmType> roots = new ArrayList<>();
        roots.add(checkedMethod.returnType());
        for (final Parameter parameter : checkedMethod.parameters()) {
            roots.add(parameter.type());
        }
        roots.addAll(checkedMethod.exceptionTypes());
        final Set<String> shadows = TypeTextWriter.shadows(roots);
        TypeTextWriter.addTypeParameterShadows(shadows, checkedMethod.typeParameters());
        return new TypeTextWriter(Objects.requireNonNull(options, "options"), shadows)
                .method(checkedMethod);
    }

    /**
     * Renders one resolved class or interface header.
     *
     * <p>Classes omit a raw {@code java.lang.Object} superclass and introduce direct interfaces with
     * {@code implements}. Interfaces never print their Object superclass and introduce direct interfaces with
     * {@code extends}. The declaration's own name may use the matching current-package route unless a declared type
     * parameter shadows that name.
     *
     * @param header immutable resolved class-header model
     * @param options rendering options
     * @return Java-like class or interface header
     * @throws NullPointerException if an argument is {@code null}
     */
    @Contract(pure = true)
    @NotNull
    public static String classHeader(@NotNull final ClassHeaderModel header,
            @NotNull final SignaturePrintOptions options) {
        final ClassHeaderModel checkedHeader = Objects.requireNonNull(header, "header");
        final List<JvmType> roots = new ArrayList<>();
        roots.add(checkedHeader.superclass());
        roots.addAll(checkedHeader.interfaces());
        final Set<String> shadows = TypeTextWriter.shadows(roots);
        TypeTextWriter.addTypeParameterShadows(shadows, checkedHeader.typeParameters());
        return new TypeTextWriter(Objects.requireNonNull(options, "options"), shadows)
                .classHeader(checkedHeader);
    }

    /**
     * Reads and renders one complete JVM method signature without cancellation.
     *
     * @param signature complete JVMS method-signature text
     * @param name optional verbatim method name; {@code ""} behaves like {@code null}
     * @param options rendering options
     * @return rendered text, or one {@code AN1096} diagnostic and no value
     * @throws NullPointerException if {@code signature} or {@code options} is {@code null}
     */
    @Contract(pure = true)
    @NotNull
    public static SignatureResult<String> methodSignature(@NotNull final String signature,
            @Nullable final String name,
            @NotNull final SignaturePrintOptions options) {
        return methodSignature(signature, name, options, Cancellation.NONE);
    }

    /**
     * Reads and renders one complete JVM method signature with cooperative cancellation.
     *
     * <p>The reader is strict about void placement and the 255-dimension array limit. Malformed text, including lone
     * surrogates and control characters, never throws. The first failure becomes {@code AN1096}; success has an empty
     * diagnostic list and no source map. Cancellation is checked before reading and every 256 consumed units.
     *
     * @param signature complete JVMS method-signature text
     * @param name optional verbatim method name; {@code ""} behaves like {@code null}
     * @param options rendering options
     * @param cancellation cancellation token
     * @return rendered text, or one {@code AN1096} diagnostic and no value
     * @throws NullPointerException if {@code signature}, {@code options}, or {@code cancellation} is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    public static SignatureResult<String> methodSignature(@NotNull final String signature,
            @Nullable final String name,
            @NotNull final SignaturePrintOptions options,
            @NotNull final Cancellation cancellation) {
        final String checkedSignature = Objects.requireNonNull(signature, "signature");
        final SignaturePrintOptions checkedOptions = Objects.requireNonNull(options, "options");
        final Cancellation checkedCancellation = Objects.requireNonNull(cancellation, "cancellation");
        checkedCancellation.checkCancelled();
        if (checkedSignature.length() > MAX_SIGNATURE_LENGTH) {
            return malformed(checkedSignature, new ReadFailure(
                    MAX_SIGNATURE_LENGTH,
                    checkedSignature.length(),
                    "a JVM signature holds at most 65,535 characters"));
        }
        final ReadResult read = SignatureReader.read(checkedSignature, checkedCancellation);
        if (read.failure() != null) {
            return malformed(checkedSignature, read.failure());
        }
        final ReadMethod method = Objects.requireNonNull(read.method(), "read method");
        final List<JvmType> roots = new ArrayList<>(method.parameters());
        roots.add(method.result());
        roots.addAll(method.exceptions());
        final Set<String> shadows = TypeTextWriter.shadows(roots);
        TypeTextWriter.addReadTypeParameterShadows(shadows, method.typeParameters());
        final String text = new TypeTextWriter(checkedOptions, shadows)
                .method(method, name, checkedOptions.varargs());
        return SignatureResult.of(text, DiagnosticList.empty(), null);
    }

    /**
     * Builds one private source map and one {@code AN1096} diagnostic.
     *
     * @param signature unchanged signature input
     * @param failure first failure range and reason
     * @return failed signature result
     */
    @SuppressWarnings("CheckReturnValue")
    @NotNull
    private static SignatureResult<String> malformed(@NotNull final String signature,
            @NotNull final ReadFailure failure) {
        final SourceMap sourceMap = SourceMap.create();
        final SourceUnit unit = sourceMap.addRoot(SourceText.of("<signature>", signature));
        final Diagnostics diagnostics = Diagnostics.create();
        final Span span = Span.of(unit.id(), failure.start(), failure.end());
        diagnostics.build(
                        KitJvmsigCodes.MALFORMED_SIGNATURE,
                        span,
                        KitJvmsigCodes.MALFORMED_SIGNATURE.template().bind(
                                Arg.code("signature", boundedSignature(signature))))
                .primaryLabel(failure.reason())
                .emitError();
        return SignatureResult.of(null, diagnostics.finish().sortedByLocation(), sourceMap);
    }

    /**
     * Bounds diagnostic message text to 64 input units without splitting a surrogate pair.
     *
     * @param signature complete input
     * @return original text or an ellipsis-marked prefix
     */
    @NotNull
    private static String boundedSignature(@NotNull final String signature) {
        if (signature.length() <= 64) {
            return signature;
        }
        int end = 64;
        if (Character.isHighSurrogate(signature.charAt(63))) {
            end = 63;
        }
        return signature.substring(0, end) + "…";
    }
}
