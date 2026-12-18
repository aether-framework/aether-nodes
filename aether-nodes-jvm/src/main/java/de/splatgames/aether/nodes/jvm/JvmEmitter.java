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

package de.splatgames.aether.nodes.jvm;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.Note;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.jvm.internal.ClassFileFailures;
import de.splatgames.aether.nodes.jvm.internal.LineAbort;
import de.splatgames.aether.nodes.jvm.internal.LineSession;
import de.splatgames.aether.nodes.jvm.internal.LineSessions;
import de.splatgames.aether.nodes.jvm.internal.LineTables;
import de.splatgames.aether.nodes.jvm.internal.ResolverChain;
import de.splatgames.aether.nodes.jvm.line.JvmLineMap;
import de.splatgames.aether.nodes.jvm.line.LineMapper;
import de.splatgames.aether.nodes.source.Span;
import org.jetbrains.annotations.CheckReturnValue;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;

import java.io.IOException;
import java.lang.classfile.Attributes;
import java.lang.classfile.ClassBuilder;
import java.lang.classfile.ClassFile;
import java.lang.classfile.ClassHierarchyResolver;
import java.lang.classfile.ClassModel;
import java.lang.classfile.CodeElement;
import java.lang.classfile.FieldModel;
import java.lang.classfile.MethodModel;
import java.lang.classfile.TypeKind;
import java.lang.classfile.attribute.CodeAttribute;
import java.lang.classfile.attribute.SourceFileAttribute;
import java.lang.classfile.instruction.DiscontinuedInstruction;
import java.lang.classfile.instruction.IncrementInstruction;
import java.lang.classfile.instruction.LoadInstruction;
import java.lang.classfile.instruction.StoreInstruction;
import java.lang.constant.ClassDesc;
import java.lang.constant.MethodTypeDesc;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileSystemException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.SortedMap;
import java.util.TreeMap;
import java.util.function.Consumer;

/**
 * Emits deterministic JVM class files through the Java 25 class-file API.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=emitClass :
 * final JvmEmitResult result = JvmEmitter.defaults().emit(
 *         ClassDesc.of("com.example.Answer"), LineMapper.none(), classBuilder ->
 *                 classBuilder.withMethodBody(
 *                         "answer", MethodTypeDesc.of(ConstantDescs.CD_int),
 *                         ClassFile.ACC_PUBLIC | ClassFile.ACC_STATIC,
 *                         code -> code.bipush(42).ireturn()));
 * return switch (result) {
 *     case JvmEmitResult.Emitted success -> success.emitted().classFilePath() + " "
 *             + success.emitted().methods().getFirst().codeLength();
 *     case JvmEmitResult.Failed failure -> failure.diagnostic().message().toPlainString();
 * };
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Contract</h2>
 * <p>The emitter fixes the configured major version and minor version zero before invoking the body. The default is
 * major 69 ({@link ClassFile#JAVA_25_VERSION}). Stack maps are generated when required against a resolver chain ordered
 * as declared generated types, user resolvers, a resource-parsing fallback and a terminal missing-type recorder. The
 * resolved superclass graph must be acyclic; an answer that closes an observed cycle becomes an {@code AN0727} failure
 * after the body returns. A cache belongs to one emission call and is never shared between concurrent calls.
 *
 * <p>The caller receives the JDK {@link ClassBuilder} unchanged. Exceptions thrown by the body, synchronous class-file
 * builder misuse inside the body, and exceptions or errors from a user resolver propagate with their original identity.
 * Every class-file problem detected after the body returns becomes a {@link JvmEmitResult.Failed} value. The emitter
 * guards the method-code, constant-pool, parameter-slot, local-slot and operand-stack limits that the class-file format
 * or JVM imposes. A read-back walk catches malformed member and attribute counts and unloadable line tables. Callers
 * that directly construct exception tables or local-variable tables remain responsible for keeping each such table
 * within 65,535 entries.
 *
 * <p>Synthetic and direct mapping write an initial {@code SourceFile} attribute. A body may replace it, and the
 * resulting {@link JvmLineMap#sourceFileName()} always reports the non-empty value read from the completed class.
 * A body can write a source file while using {@link LineMapper#none()}; an absent or empty written value is reported
 * as {@code null}.
 *
 * <h2>Failures</h2>
 * <p>{@code AN0720} reports method bytecode above 65,535 bytes; {@code AN0722} reports constant-pool overflow;
 * {@code AN0723}, {@code AN0724} and {@code AN0725} report mapping limits at the marked span; and {@code AN0731}
 * reports oversized method frames or descriptors. Writer rejection, hierarchy lookup and optional verification use
 * {@code AN0727}, {@code AN0728} and {@code AN0726}. A method-size warning ({@code AN0721}) and frame failure
 * ({@code AN0731}) carry that method's first mapped span. A line-table {@code AN0727} carries the rejected entry's
 * mapped span when available. Other failures remain locationless. A method whose bytecode length is strictly greater
 * than the configured warning threshold contributes one {@code AN0721} warning in class-file order.
 *
 * <p>Whole-class verification is disabled by default. {@link VerifyPolicy#ALWAYS} retains complete JDK verifier message
 * text while bounding diagnostic headlines and notes. Classes below major version 50 cannot use that policy. Operand
 * stack overflow detection for a method of at least 32,768 bytes uses a one-method verification copy for major versions
 * 51 and later; older versions retain the JDK verifier's documented limitation.
 *
 * <p>Failure dumps are disabled by default. When enabled, the emitter replaces a problem text file. When bytecode is
 * available, it also replaces a class file under an escaped internal-name path. A failure without bytes removes any
 * stale same-name class file. Dump
 * I/O never replaces the emission result; a write failure adds a bounded note containing the exception type and any
 * non-path filesystem reason, never a dump path, to the diagnostic.
 *
 * <h2>Thread safety</h2>
 * <p>Instances are immutable and thread-safe. {@link #emit(ClassDesc, LineMapper, Consumer)} may run concurrently. The
 * body runs synchronously on the calling thread and the emitter performs no synchronization. A {@link Builder} is
 * reusable but confined to one thread; each {@link Builder#build()} call snapshots its state.
 *
 * <h2>Performance</h2>
 * <p>Each call writes once, parses once and walks all members and instructions linearly. Methods contain at most 65,535
 * bytecode bytes. Only methods of at least 32,768 bytes require a one-method verification copy; the {@code ALWAYS}
 * policy adds one whole-class verification. Resource hierarchy information is parsed at most once per type and emit
 * call. The work walks a class the caller has just built in memory and therefore has no cancellation overload.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see JvmEmitResult
 */
public final class JvmEmitter {

    /**
     * Default class-file major version, fixed to Java 25.
     */
    public static final int DEFAULT_CLASS_FILE_VERSION = ClassFile.JAVA_25_VERSION;

    /**
     * Default bytecode size above which a method receives {@code AN0721}.
     */
    public static final int DEFAULT_METHOD_SIZE_WARNING = 8_000;

    /**
     * Largest bytecode length representable by a method {@code Code} attribute.
     */
    public static final int MAX_CODE_LENGTH = 65_535;

    /**
     * Lowest class-file version accepted by the JDK class-file builder.
     */
    private static final int MIN_CLASS_FILE_VERSION = ClassFile.JAVA_1_VERSION;

    /**
     * Lowest class-file version supported by the JDK verifier.
     */
    private static final int MIN_VERIFY_VERSION = ClassFile.JAVA_6_VERSION;

    /**
     * Lowest version for which the one-method operand-stack check is reliable.
     */
    private static final int MIN_STACK_VERIFY_VERSION = ClassFile.JAVA_7_VERSION;

    /**
     * Code length at which an operand stack can first overflow an unsigned 16-bit count.
     */
    private static final int MIN_STACK_OVERFLOW_CODE_LENGTH = 32_768;

    /**
     * Maximum method parameter slots, including an instance receiver.
     */
    private static final int MAX_PARAMETER_SLOTS = 255;

    /**
     * Maximum local-variable or operand-stack slots.
     */
    private static final int MAX_FRAME_SLOTS = 65_535;

    /**
     * Maximum diagnostic headline retained from JDK text.
     */
    private static final int MAX_DIAGNOSTIC_TEXT = 512;

    /**
     * Shared default emitter.
     */
    @NotNull
    private static final JvmEmitter DEFAULTS = builder().build();

    /**
     * Configured class-file major version.
     */
    private final int classFileVersion;

    /**
     * Immutable generated-class declarations in insertion order.
     */
    @NotNull
    private final Map<ClassDesc, ClassDesc> declaredClasses;

    /**
     * Immutable generated-interface declarations in insertion order.
     */
    @NotNull
    private final Set<ClassDesc> declaredInterfaces;

    /**
     * Read-only resolver built from generated declarations.
     */
    @NotNull
    private final ClassHierarchyResolver declaredResolver;

    /**
     * User hierarchy resolvers in configured call order.
     */
    @NotNull
    private final List<ClassHierarchyResolver> userResolvers;

    /**
     * Loader whose class resources form the fallback hierarchy source.
     */
    @NotNull
    private final ClassLoader hierarchyLoader;

    /**
     * Whole-class verification policy.
     */
    @NotNull
    private final VerifyPolicy verifyPolicy;

    /**
     * Strict bytecode size above which a method warning is emitted.
     */
    private final int methodSizeWarning;

    /**
     * Optional root for best-effort failure dumps.
     */
    @Nullable
    private final Path failureDumpDirectory;

    /**
     * Stores one immutable builder snapshot.
     *
     * @param classFileVersion configured class-file major version
     * @param declaredClasses generated classes and direct superclasses
     * @param declaredInterfaces generated interfaces
     * @param userResolvers user hierarchy resolvers in call order
     * @param hierarchyLoader resource-parsing fallback loader
     * @param verifyPolicy whole-class verification policy
     * @param methodSizeWarning strict bytecode warning threshold
     * @param failureDumpDirectory optional dump root
     */
    private JvmEmitter(final int classFileVersion,
            @NotNull final Map<ClassDesc, ClassDesc> declaredClasses,
            @NotNull final Set<ClassDesc> declaredInterfaces,
            @NotNull final List<ClassHierarchyResolver> userResolvers,
            @NotNull final ClassLoader hierarchyLoader,
            @NotNull final VerifyPolicy verifyPolicy,
            final int methodSizeWarning,
            @Nullable final Path failureDumpDirectory) {
        this.classFileVersion = classFileVersion;
        this.declaredClasses = Collections.unmodifiableMap(new LinkedHashMap<>(declaredClasses));
        this.declaredInterfaces = Collections.unmodifiableSet(new LinkedHashSet<>(declaredInterfaces));
        this.declaredResolver = ClassHierarchyResolver.of(this.declaredInterfaces, this.declaredClasses);
        this.userResolvers = List.copyOf(userResolvers);
        this.hierarchyLoader = hierarchyLoader;
        this.verifyPolicy = verifyPolicy;
        this.methodSizeWarning = methodSizeWarning;
        this.failureDumpDirectory = failureDumpDirectory;
    }

    /**
     * Returns the shared emitter with Java 25 output, no whole-class verification and an 8,000-byte warning threshold.
     *
     * @return the immutable shared default emitter
     */
    @NotNull
    @Contract(pure = true)
    public static JvmEmitter defaults() {
        return DEFAULTS;
    }

    /**
     * Starts a reusable single-threaded emitter builder.
     *
     * @return a new builder with the defaults described by {@link #defaults()}
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "-> new", pure = true)
    public static Builder builder() {
        return new Builder();
    }

    /**
     * Emits one class without source-line metadata.
     *
     * @param name the class-or-interface descriptor used as {@code this_class}
     * @param body the synchronous class body callback
     * @return a complete emitted class or one diagnosed failure
     * @throws NullPointerException if {@code name} or {@code body} is {@code null}
     * @throws IllegalArgumentException if {@code name} is primitive or an array
     * @throws RuntimeException if the body or a user resolver throws one
     * @throws Error if the body, class-file API or a user resolver throws one
     */
    @NotNull
    @CheckReturnValue
    public JvmEmitResult emit(@NotNull final ClassDesc name,
                              @NotNull final Consumer<? super ClassBuilder> body) {
        return this.emit(name, LineMapper.none(), body);
    }

    /**
     * Emits one class with an explicit source-line strategy.
     *
     * <p>The mapper is dispatched as a closed exhaustive strategy before the body runs. Synthetic and direct strategies
     * write an initial {@code SourceFile} and accept marks at exact instruction boundaries. The no-line strategy adds
     * no class attribute of its own. A stateful mapper is claimed before class building and finished on every return or
     * throw path; it cannot be reused for another class. A recorded user-resolver exception propagates unchanged even
     * when a line-mapping failure was also recorded.
     *
     * @param name the class-or-interface descriptor used as {@code this_class}
     * @param lines the line-mapping strategy for the generated class
     * @param body the synchronous class body callback
     * @return a complete emitted class or one diagnosed failure
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code name} is primitive or an array, or {@code lines} was already used for
     *         an emission
     * @throws RuntimeException if the body or a user resolver throws one
     * @throws Error if the body, class-file API or a user resolver throws one
     */
    @NotNull
    @CheckReturnValue
    public JvmEmitResult emit(@NotNull final ClassDesc name, @NotNull final LineMapper lines,
                              @NotNull final Consumer<? super ClassBuilder> body) {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(lines, "lines");
        Objects.requireNonNull(body, "body");
        if (!name.isClassOrInterface()) {
            throw new IllegalArgumentException("name must be a class-or-interface descriptor: " + name);
        }

        final LineSession lineSession = LineSessions.of(lines);
        if (lineSession != null) {
            lineSession.bind(name);
        }
        final ResolverChain resolvers = new ResolverChain(
                this.declaredResolver,
                this.userResolvers,
                ClassHierarchyResolver.ofResourceParsing(this.hierarchyLoader));
        final ClassFile classFile = ClassFile.of(
                ClassFile.StackMapsOption.STACK_MAPS_WHEN_REQUIRED,
                ClassFile.ClassHierarchyResolverOption.of(resolvers.resolver()));
        final boolean[] bodyReturned = {false};
        final SortedMap<Integer, Span> lineEntries = new TreeMap<>();
        final byte[] bytes;
        try {
            bytes = classFile.build(name, classBuilder -> {
                classBuilder.withVersion(this.classFileVersion, 0);
                switch (lines) {
                    case LineMapper.Synthetic ignored -> {
                        final LineSession session = Objects.requireNonNull(lineSession, "synthetic line session");
                        session.attach(classBuilder.constantPool());
                        classBuilder.with(SourceFileAttribute.of(session.sourceFileName()));
                    }
                    case LineMapper.Direct ignored -> {
                        final LineSession session = Objects.requireNonNull(lineSession, "direct line session");
                        session.attach(classBuilder.constantPool());
                        classBuilder.with(SourceFileAttribute.of(session.sourceFileName()));
                    }
                    case LineMapper.None ignored -> {
                        // No class-level source attribute belongs to the no-line strategy.
                    }
                }
                body.accept(classBuilder);
                bodyReturned[0] = true;
            });
        } catch (final RuntimeException exception) {
            if (!bodyReturned[0]) {
                if (lineSession != null && exception == lineSession.failure()) {
                    resolvers.rethrowUserFailure();
                    return this.lineFailure(name, Objects.requireNonNull(lineSession.failure(), "line failure"));
                }
                throw exception;
            }
            if (lineSession != null && lineSession.failure() != null) {
                resolvers.rethrowUserFailure();
                return this.lineFailure(name, lineSession.failure());
            }
            resolvers.rethrowUserFailure();
            return this.failedAfterWrite(name, exception, resolvers);
        } finally {
            if (lineSession != null) {
                lineEntries.putAll(lineSession.finish());
            }
        }

        if (lineSession != null && lineSession.failure() != null) {
            resolvers.rethrowUserFailure();
            return this.lineFailure(name, lineSession.failure());
        }
        resolvers.rethrowUserFailure();
        final ClassModel model;
        try {
            model = classFile.parse(bytes);
            walkModel(model);
        } catch (final RuntimeException exception) {
            resolvers.rethrowUserFailure();
            final String detail = ClassFileFailures.message(exception);
            final Diagnostic diagnostic = invalidClassDiagnostic(name, detail, true);
            return this.finishFailure(
                    name, JvmEmitFailure.INVALID_CLASS, diagnostic, bytes, List.of(), detail);
        }

        try {
            final JvmLineMap lineMap = JvmLineMap.of(LineTables.writtenSourceFile(model), lineEntries);
            final String hierarchyMismatch = this.declaredHierarchyMismatch(name, model);
            if (hierarchyMismatch != null) {
                final Diagnostic diagnostic = invalidClassDiagnostic(name, hierarchyMismatch, false);
                return this.finishFailure(
                        name, JvmEmitFailure.INVALID_CLASS, diagnostic, bytes, List.of(), hierarchyMismatch);
            }

            final LineTables.Problem lineProblem = LineTables.problem(model);
            if (lineProblem != null) {
                final Diagnostic diagnostic = lineTableDiagnostic(name, lineProblem, lineMap);
                return this.finishFailure(
                        name, JvmEmitFailure.INVALID_CLASS, diagnostic, bytes, List.of(), lineProblem.message());
            }

            final FrameProblem frameProblem = frameProblem(classFile, model, resolvers, lineMap);
            if (frameProblem != null) {
                final Diagnostic diagnostic = frameDiagnostic(name, frameProblem);
                return this.finishFailure(
                        name, JvmEmitFailure.FRAME_TOO_LARGE, diagnostic, bytes, List.of(), null);
            }

            final List<MethodMetrics> metrics = collectMetrics(model);
            final List<@Nullable Span> methodSpans = collectMethodSpans(model, lineMap);
            if (this.verifyPolicy == VerifyPolicy.ALWAYS) {
                final List<VerifyError> errors = classFile.verify(model);
                resolvers.rethrowUserFailure();
                if (!errors.isEmpty()) {
                    final List<String> messages = verifyMessages(errors);
                    final ClassDesc unresolved = resolvers.unresolvedType();
                    if (unresolved != null) {
                        final Diagnostic diagnostic = unresolvedDiagnostic(name, unresolved, resolvers);
                        return this.finishFailure(
                                name, JvmEmitFailure.UNRESOLVED_TYPE, diagnostic, bytes, messages, null);
                    }
                    final Diagnostic diagnostic = verificationDiagnostic(name, messages);
                    return this.finishFailure(
                            name, JvmEmitFailure.VERIFICATION_FAILED, diagnostic, bytes, messages, null);
                }
            }

            final List<Diagnostic> warnings = this.collectWarnings(name, metrics, methodSpans);
            return new JvmEmitResult.Emitted(
                    new EmittedClass(name, bytes, lineMap, metrics, warnings));
        } catch (final RuntimeException exception) {
            resolvers.rethrowUserFailure();
            final String detail = ClassFileFailures.message(exception);
            final Diagnostic diagnostic = invalidClassDiagnostic(name, detail, false);
            return this.finishFailure(
                    name, JvmEmitFailure.INVALID_CLASS, diagnostic, bytes, List.of(), detail);
        }
    }

    /**
     * Returns the configured class-file major version.
     *
     * @return a value in {@code 45..69}
     */
    @Contract(pure = true)
    public int classFileVersion() {
        return this.classFileVersion;
    }

    /**
     * Returns the whole-class verification policy.
     *
     * @return the immutable configured policy
     */
    @NotNull
    @Contract(pure = true)
    public VerifyPolicy verifyPolicy() {
        return this.verifyPolicy;
    }

    /**
     * Returns the strict method bytecode warning threshold.
     *
     * @return a byte count in {@code 1..65535}
     */
    @Contract(pure = true)
    public int methodSizeWarning() {
        return this.methodSizeWarning;
    }

    /**
     * Returns the optional root for failure dumps.
     *
     * @return the configured path, or {@code null} when dumping is disabled
     */
    @Nullable
    @Contract(pure = true)
    public Path failureDumpDirectory() {
        return this.failureDumpDirectory;
    }

    /**
     * Returns a bounded configuration summary.
     *
     * @return version, verification policy, warning threshold and declaration count
     */
    @NotNull
    @Override
    public String toString() {
        return "JvmEmitter[version=" + this.classFileVersion + ", verify=" + this.verifyPolicy
                + ", sizeWarning=" + this.methodSizeWarning + ", declared="
                + (this.declaredClasses.size() + this.declaredInterfaces.size()) + "]";
    }

    /**
     * Converts a sticky mapper abort into a value failure without retaining incomplete bytes.
     *
     * @param name emitted nominal class name
     * @param abort the first sticky line-mapping abort
     * @return the diagnosed line-mapping failure
     */
    @NotNull
    private JvmEmitResult.Failed lineFailure(@NotNull final ClassDesc name,
            @NotNull final LineAbort abort) {
        return this.finishFailure(
                name, abort.failure(), abort.diagnostic(), null, List.of(), null);
    }

    /**
     * Converts a serialization-phase exception into the matching failure value.
     *
     * @param name emitted nominal class name
     * @param exception writer exception after the body returned
     * @param resolvers per-emission resolver observations
     * @return a classified failure with no partial bytes
     * @throws IllegalStateException if the classifier returns a failure kind that cannot result from serialization
     */
    @NotNull
    private JvmEmitResult.Failed failedAfterWrite(@NotNull final ClassDesc name,
            @NotNull final RuntimeException exception,
            @NotNull final ResolverChain resolvers) {
        final ClassFileFailures.Classification classification =
                ClassFileFailures.classify(exception, resolvers.unresolvedType());
        final Diagnostic diagnostic = switch (classification.failure()) {
            case CODE_TOO_LARGE -> codeTooLargeDiagnostic(name, classification.method(), classification.size());
            case CONSTANT_POOL_OVERFLOW -> constantPoolDiagnostic(name);
            case UNRESOLVED_TYPE -> unresolvedDiagnostic(name, resolvers.unresolvedType(), resolvers);
            case INVALID_CLASS -> invalidClassDiagnostic(name, classification.headline(), false);
            default -> throw new IllegalStateException(
                    "unexpected write failure classification: " + classification.failure());
        };
        return this.finishFailure(
                name,
                classification.failure(),
                diagnostic,
                null,
                List.of(),
                ClassFileFailures.message(exception));
    }

    /**
     * Completes a failed result and adds a non-throwing dump note when configured output fails.
     *
     * @param name emitted nominal class name
     * @param failure failure classification
     * @param diagnostic base diagnostic
     * @param partialBytes complete written bytes, or {@code null}
     * @param verifyErrors complete verifier messages
     * @param detail complete underlying detail for a problem file, or {@code null}
     * @return the immutable failed result
     */
    @NotNull
    private JvmEmitResult.Failed finishFailure(@NotNull final ClassDesc name,
            @NotNull final JvmEmitFailure failure,
            @NotNull final Diagnostic diagnostic,
            @Nullable final byte[] partialBytes,
            @NotNull final List<String> verifyErrors,
            @Nullable final String detail) {
        Diagnostic resultDiagnostic = diagnostic;
        if (this.failureDumpDirectory != null) {
            final String dumpFailure = this.writeFailureDump(
                    name, failure, diagnostic, partialBytes, verifyErrors, detail);
            if (dumpFailure != null) {
                resultDiagnostic = diagnostic.withNote(Note.note(dumpFailure));
            }
        }
        return new JvmEmitResult.Failed(failure, resultDiagnostic, partialBytes, verifyErrors);
    }

    /**
     * Writes best-effort problem and class files below the configured dump root.
     *
     * <p>A failure without written bytes removes a same-name class dump left by an earlier failure, so the files always
     * describe the current result.
     *
     * @param name emitted nominal class name
     * @param failure failure classification
     * @param diagnostic base diagnostic before a possible dump note
     * @param partialBytes complete written bytes, or {@code null}
     * @param verifyErrors complete verifier messages
     * @param detail complete underlying detail, or {@code null}
     * @return a diagnostic note when writing failed, or {@code null} on success
     */
    @Nullable
    private String writeFailureDump(@NotNull final ClassDesc name,
            @NotNull final JvmEmitFailure failure,
            @NotNull final Diagnostic diagnostic,
            @Nullable final byte[] partialBytes,
            @NotNull final List<String> verifyErrors,
            @Nullable final String detail) {
        try {
            Files.createDirectories(this.failureDumpDirectory);
            final String descriptor = name.descriptorString();
            final String internalName = descriptor.substring(1, descriptor.length() - 1);
            final String escaped = ClassFileFailures.escapeDumpName(internalName);
            final Path problemPath = this.failureDumpDirectory.resolve(escaped + ".problem.txt");
            final Path parent = problemPath.getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }
            Files.writeString(
                    problemPath,
                    dumpText(name, failure, diagnostic, verifyErrors, detail),
                    StandardCharsets.UTF_8);
            final Path classPath = this.failureDumpDirectory.resolve(escaped + ".class");
            if (partialBytes == null) {
                Files.deleteIfExists(classPath);
            } else {
                Files.write(classPath, partialBytes);
            }
            return null;
        } catch (final IOException | RuntimeException exception) {
            final String type = exception.getClass().getSimpleName();
            final String reason = exception instanceof FileSystemException fileSystemException
                    ? fileSystemException.getReason()
                    : null;
            if (reason == null) {
                return "failure dump could not be written: " + type;
            }
            return "failure dump could not be written: " + type + ": "
                    + ClassFileFailures.firstLine(reason, MAX_DIAGNOSTIC_TEXT);
        }
    }

    /**
     * Formats one failure dump using UTF-8-safe LF separators.
     *
     * @param name emitted nominal class name
     * @param failure failure classification
     * @param diagnostic base failure diagnostic
     * @param verifyErrors complete verifier messages
     * @param detail complete underlying detail, or {@code null}
     * @return complete problem-file text ending in LF
     */
    @NotNull
    private static String dumpText(@NotNull final ClassDesc name,
            @NotNull final JvmEmitFailure failure,
            @NotNull final Diagnostic diagnostic,
            @NotNull final List<String> verifyErrors,
            @Nullable final String detail) {
        final StringBuilder text = new StringBuilder();
        text.append("class: ").append(ClassFileFailures.binaryName(name)).append('\n');
        text.append("failure: ").append(failure).append('\n');
        text.append("diagnostic: ").append(diagnostic.message().toPlainString()).append('\n');
        if (detail != null) {
            text.append("detail:\n").append(normalizeLf(detail)).append('\n');
        }
        if (!verifyErrors.isEmpty()) {
            text.append("verify:\n");
            for (final String verifyError : verifyErrors) {
                text.append(normalizeLf(verifyError)).append('\n');
            }
        }
        return text.toString();
    }

    /**
     * Normalizes CRLF and CR separators without treating other Unicode characters as line endings.
     *
     * @param text source text
     * @return text containing LF separators only
     */
    @NotNull
    private static String normalizeLf(@NotNull final String text) {
        return text.replace("\r\n", "\n").replace('\r', '\n');
    }

    /**
     * Reports a declaration that differs from the class hierarchy written by the body.
     *
     * @param name emitted nominal class name
     * @param model parsed written class
     * @return complete mismatch detail, or {@code null} when no declaration exists or it agrees
     */
    @Nullable
    private String declaredHierarchyMismatch(@NotNull final ClassDesc name, @NotNull final ClassModel model) {
        final boolean writtenInterface = (model.flags().flagsMask() & ClassFile.ACC_INTERFACE) != 0;
        if (this.declaredInterfaces.contains(name)) {
            if (writtenInterface) {
                return null;
            }
            return "declared hierarchy of " + ClassFileFailures.binaryName(name)
                    + " (interface) differs from the written class (" + writtenHierarchy(model) + ")";
        }
        final ClassDesc declaredSuperclass = this.declaredClasses.get(name);
        if (declaredSuperclass == null) {
            return null;
        }
        final ClassDesc writtenSuperclass = model.superclass().map(entry -> entry.asSymbol()).orElse(null);
        if (!writtenInterface && declaredSuperclass.equals(writtenSuperclass)) {
            return null;
        }
        return "declared hierarchy of " + ClassFileFailures.binaryName(name) + " (superclass "
                + ClassFileFailures.binaryName(declaredSuperclass) + ") differs from the written class ("
                + writtenHierarchy(model) + ")";
    }

    /**
     * Describes a parsed class hierarchy for declaration mismatch text.
     *
     * @param model parsed written class
     * @return {@code interface}, a superclass description, or {@code no superclass}
     */
    @NotNull
    private static String writtenHierarchy(@NotNull final ClassModel model) {
        if ((model.flags().flagsMask() & ClassFile.ACC_INTERFACE) != 0) {
            return "interface";
        }
        return model.superclass()
                .map(entry -> "superclass " + ClassFileFailures.binaryName(entry.asSymbol()))
                .orElse("no superclass");
    }

    /**
     * Finds the first parameter, local or operand-stack limit failure in class-file method order.
     *
     * @param classFile configured class-file service
     * @param model parsed class model
     * @param resolvers per-emission resolver observations
     * @param lineMap reverse line mapping used to attribute the affected method
     * @return the first frame problem, or {@code null}
     */
    @Nullable
    private static FrameProblem frameProblem(@NotNull final ClassFile classFile,
            @NotNull final ClassModel model,
            @NotNull final ResolverChain resolvers,
            @NotNull final JvmLineMap lineMap) {
        for (final MethodModel method : model.methods()) {
            final MethodTypeDesc methodType = method.methodTypeSymbol();
            int parameterSlots = (method.flags().flagsMask() & ClassFile.ACC_STATIC) == 0 ? 1 : 0;
            for (final ClassDesc parameter : methodType.parameterList()) {
                parameterSlots += TypeKind.from(parameter).slotSize();
                if (parameterSlots > MAX_PARAMETER_SLOTS) {
                    return new FrameProblem(
                            LineTables.methodDisplay(method), "parameter slots", MAX_PARAMETER_SLOTS,
                            LineTables.firstSpan(method, lineMap));
                }
            }
            final CodeAttribute code = codeAttribute(method);
            if (code == null) {
                continue;
            }
            for (final CodeElement element : code) {
                final int neededSlots = switch (element) {
                    case LoadInstruction load -> load.slot() + load.typeKind().slotSize();
                    case StoreInstruction store -> store.slot() + store.typeKind().slotSize();
                    case IncrementInstruction increment -> increment.slot() + 1;
                    case DiscontinuedInstruction.RetInstruction ret -> ret.slot() + 1;
                    default -> 0;
                };
                if (neededSlots > MAX_FRAME_SLOTS) {
                    return new FrameProblem(
                            LineTables.methodDisplay(method), "local variable slots", MAX_FRAME_SLOTS,
                            LineTables.firstSpan(method, lineMap));
                }
            }
            if (code.codeLength() >= MIN_STACK_OVERFLOW_CODE_LENGTH
                    && model.majorVersion() >= MIN_STACK_VERIFY_VERSION
                    && operandStackOverflows(classFile, model, method, resolvers)) {
                return new FrameProblem(
                        LineTables.methodDisplay(method), "operand stack slots", MAX_FRAME_SLOTS,
                        LineTables.firstSpan(method, lineMap));
            }
        }
        return null;
    }

    /**
     * Uses a one-method verification copy to detect a silently truncated {@code max_stack} value.
     *
     * @param classFile configured class-file service
     * @param model parsed complete class
     * @param method candidate large method
     * @param resolvers per-emission resolver observations
     * @return {@code true} when the verifier reports operand stack overflow
     */
    private static boolean operandStackOverflows(@NotNull final ClassFile classFile,
            @NotNull final ClassModel model,
            @NotNull final MethodModel method,
            @NotNull final ResolverChain resolvers) {
        resolvers.clearLookupObservations();
        final byte[] oneMethod = classFile.build(model.thisClass().asSymbol(), classBuilder -> {
            classBuilder.withVersion(model.majorVersion(), model.minorVersion());
            classBuilder.withFlags(model.flags().flagsMask());
            model.superclass().ifPresent(classBuilder::withSuperclass);
            classBuilder.with(method);
        });
        resolvers.rethrowUserFailure();
        final List<VerifyError> errors = classFile.verify(oneMethod);
        resolvers.rethrowUserFailure();
        for (final VerifyError error : errors) {
            final String message = error.getMessage();
            if (message != null && message.startsWith("Operand stack overflow")) {
                return true;
            }
        }
        return false;
    }

    /**
     * Collects validated method-body metrics in class-file order.
     *
     * @param model parsed complete class
     * @return mutable local list consumed immediately by {@link EmittedClass}
     */
    @NotNull
    private static List<MethodMetrics> collectMetrics(@NotNull final ClassModel model) {
        final List<MethodMetrics> metrics = new ArrayList<>();
        for (final MethodModel method : model.methods()) {
            final CodeAttribute code = codeAttribute(method);
            if (code != null) {
                metrics.add(new MethodMetrics(
                        method.methodName().stringValue(),
                        method.methodTypeSymbol(),
                        code.codeLength(),
                        code.maxStack(),
                        code.maxLocals()));
            }
        }
        return metrics;
    }

    /**
     * Collects each code-bearing method's first mapped span in metrics order.
     *
     * @param model parsed complete class
     * @param lineMap reverse source mapping read from the completed emission
     * @return mutable local list aligned one-to-one with {@link #collectMetrics(ClassModel)}
     */
    @NotNull
    private static List<@Nullable Span> collectMethodSpans(@NotNull final ClassModel model,
            @NotNull final JvmLineMap lineMap) {
        final List<@Nullable Span> spans = new ArrayList<>();
        for (final MethodModel method : model.methods()) {
            if (codeAttribute(method) != null) {
                spans.add(LineTables.firstSpan(method, lineMap));
            }
        }
        return spans;
    }

    /**
     * Returns a parsed method's {@code Code} attribute.
     *
     * @param method parsed method
     * @return the code attribute, or {@code null} for abstract and native methods
     */
    @Nullable
    private static CodeAttribute codeAttribute(@NotNull final MethodModel method) {
        return method.findAttribute(Attributes.code()).orElse(null);
    }

    /**
     * Forces lazy parsing of every class, field, method, attribute and instruction element.
     *
     * @param model parsed class model
     */
    private static void walkModel(@NotNull final ClassModel model) {
        model.forEach(Objects::requireNonNull);
        model.attributes().forEach(Objects::requireNonNull);
        for (final FieldModel field : model.fields()) {
            field.forEach(Objects::requireNonNull);
            field.attributes().forEach(Objects::requireNonNull);
        }
        for (final MethodModel method : model.methods()) {
            method.forEach(Objects::requireNonNull);
            method.attributes().forEach(Objects::requireNonNull);
            final CodeAttribute code = codeAttribute(method);
            if (code != null) {
                code.forEach(Objects::requireNonNull);
                code.attributes().forEach(Objects::requireNonNull);
            }
        }
    }

    /**
     * Converts verifier errors to complete deterministic messages in verifier order.
     *
     * @param errors JDK verifier errors
     * @return a mutable local list consumed immediately by the failed result
     */
    @NotNull
    private static List<String> verifyMessages(@NotNull final List<VerifyError> errors) {
        final List<String> messages = new ArrayList<>(errors.size());
        for (final VerifyError error : errors) {
            final String message = error.getMessage();
            messages.add(message == null ? error.toString() : message);
        }
        return messages;
    }

    /**
     * Creates warnings for methods strictly above the configured threshold.
     *
     * @param name emitted nominal class name
     * @param metrics method metrics in class-file order
     * @param spans first mapped spans aligned with {@code metrics}, possibly absent
     * @return warnings in the same order
     */
    @NotNull
    private List<Diagnostic> collectWarnings(@NotNull final ClassDesc name,
            @NotNull final List<MethodMetrics> metrics,
            @NotNull final List<@Nullable Span> spans) {
        final List<Diagnostic> warnings = new ArrayList<>();
        for (int index = 0; index < metrics.size(); index++) {
            final MethodMetrics method = metrics.get(index);
            if (method.codeLength() > this.methodSizeWarning) {
                Diagnostic.Builder warning = Diagnostic.builder(
                                JvmCodes.METHOD_TOO_LARGE_FOR_JIT,
                                JvmCodes.METHOD_TOO_LARGE_FOR_JIT.template().bind(
                                        Arg.code("method", method.display()),
                                        Arg.code("class", ClassFileFailures.binaryName(name)),
                                        Arg.number("size", method.codeLength()),
                                        Arg.number("limit", this.methodSizeWarning)))
                        .note("HotSpot does not JIT-compile methods with more than 8000 bytes of bytecode")
                        .help("split the guest function into smaller methods");
                final Span span = spans.get(index);
                if (span != null) {
                    warning = warning.primary(span, null);
                }
                warnings.add(warning.build());
            }
        }
        return warnings;
    }

    /**
     * Creates a code-size failure diagnostic.
     *
     * @param name emitted nominal class name
     * @param method JDK method display from the writer
     * @param size rejected bytecode length
     * @return a locationless {@code AN0720} diagnostic
     * @throws NullPointerException if {@code method} is {@code null}
     */
    @NotNull
    private static Diagnostic codeTooLargeDiagnostic(@NotNull final ClassDesc name,
            @Nullable final String method,
            final int size) {
        return Diagnostic.builder(
                        JvmCodes.CODE_TOO_LARGE,
                        JvmCodes.CODE_TOO_LARGE.template().bind(
                                Arg.code("method", Objects.requireNonNull(method, "method")),
                                Arg.code("class", ClassFileFailures.binaryName(name)),
                                Arg.number("size", size)))
                .help("split the guest function into smaller methods or move constant tables into class data")
                .build();
    }

    /**
     * Creates a constant-pool overflow diagnostic.
     *
     * @param name emitted nominal class name
     * @return a locationless {@code AN0722} diagnostic
     */
    @NotNull
    private static Diagnostic constantPoolDiagnostic(@NotNull final ClassDesc name) {
        return Diagnostic.builder(
                        JvmCodes.CONSTANT_POOL_OVERFLOW,
                        JvmCodes.CONSTANT_POOL_OVERFLOW.template().bind(
                                Arg.code("class", ClassFileFailures.binaryName(name))))
                .help("split the generated code into several classes or move constants into class data")
                .build();
    }

    /**
     * Creates a general writer or read-back rejection diagnostic.
     *
     * @param name emitted nominal class name
     * @param message bounded or complete rejection text
     * @param readBack whether to add the member-count read-back help
     * @return a locationless {@code AN0727} diagnostic
     */
    @NotNull
    private static Diagnostic invalidClassDiagnostic(@NotNull final ClassDesc name,
            @NotNull final String message,
            final boolean readBack) {
        Diagnostic.Builder diagnostic = Diagnostic.builder(
                JvmCodes.INVALID_CLASS,
                JvmCodes.INVALID_CLASS.template().bind(
                        Arg.code("class", ClassFileFailures.binaryName(name)),
                        Arg.text("message", ClassFileFailures.firstLine(message, MAX_DIAGNOSTIC_TEXT))));
        if (readBack) {
            diagnostic = diagnostic.help(
                    "a class may declare at most 65535 fields, methods, interfaces and attributes");
        }
        return diagnostic.build();
    }

    /**
     * Creates a read-back failure for an unloadable or truncated line-number table.
     *
     * @param name emitted nominal class name
     * @param problem first line-table problem in class-file order
     * @param lineMap reverse source mapping used to attribute a surviving line entry
     * @return an {@code AN0727} diagnostic with the repair instruction
     */
    @NotNull
    private static Diagnostic lineTableDiagnostic(@NotNull final ClassDesc name,
            @NotNull final LineTables.Problem problem,
            @NotNull final JvmLineMap lineMap) {
        Diagnostic.Builder diagnostic = Diagnostic.builder(
                        JvmCodes.INVALID_CLASS,
                        JvmCodes.INVALID_CLASS.template().bind(
                                Arg.code("class", ClassFileFailures.binaryName(name)),
                                Arg.text("message", ClassFileFailures.firstLine(
                                        problem.message(), MAX_DIAGNOSTIC_TEXT))))
                .help("mark a span before the instruction it describes; a mark after a method's last instruction "
                        + "describes no code");
        final Span span = problem.line() < 1 ? null : lineMap.spanOf(problem.line());
        if (span != null) {
            diagnostic = diagnostic.primary(span, null);
        }
        return diagnostic.build();
    }

    /**
     * Creates an unresolved hierarchy diagnostic with optional fallback-reading context.
     *
     * @param name emitted nominal class name
     * @param unresolved unresolved nominal descriptor
     * @param resolvers per-emission fallback observations
     * @return a locationless {@code AN0728} diagnostic
     * @throws NullPointerException if {@code unresolved} is {@code null}
     */
    @NotNull
    private static Diagnostic unresolvedDiagnostic(@NotNull final ClassDesc name,
            @Nullable final ClassDesc unresolved,
            @NotNull final ResolverChain resolvers) {
        final ClassDesc type = Objects.requireNonNull(unresolved, "unresolved");
        final String className = ClassFileFailures.binaryName(name);
        final String typeName = ClassFileFailures.binaryName(type);
        Diagnostic.Builder diagnostic = Diagnostic.builder(
                JvmCodes.UNRESOLVED_TYPE,
                JvmCodes.UNRESOLVED_TYPE.template().bind(
                        Arg.code("class", className), Arg.code("type", typeName)));
        if (name.descriptorString().equals(type.descriptorString())) {
            diagnostic = diagnostic.help(
                    "declare the emitted class itself with declareClass or declareInterface");
        } else {
            diagnostic = diagnostic.help(
                    "declare generated classes with declareClass or declareInterface, or configure a resolver or "
                            + "hierarchy loader");
        }
        final ResolverChain.FallbackFailure fallbackFailure = resolvers.fallbackFailure();
        if (fallbackFailure != null && fallbackFailure.type().equals(type)) {
            diagnostic = diagnostic.note("reading " + typeName + " failed: "
                    + ClassFileFailures.firstLine(
                            ClassFileFailures.message(fallbackFailure.failure()), MAX_DIAGNOSTIC_TEXT));
        }
        return diagnostic.build();
    }

    /**
     * Creates a method-frame limit diagnostic.
     *
     * @param name emitted nominal class name
     * @param problem first frame problem in class-file order
     * @return an {@code AN0731} diagnostic attributed to the method's first mapped span when available
     */
    @NotNull
    private static Diagnostic frameDiagnostic(@NotNull final ClassDesc name,
            @NotNull final FrameProblem problem) {
        Diagnostic.Builder diagnostic = Diagnostic.builder(
                JvmCodes.FRAME_TOO_LARGE,
                JvmCodes.FRAME_TOO_LARGE.template().bind(
                        Arg.code("method", problem.method()),
                        Arg.code("class", ClassFileFailures.binaryName(name)),
                        Arg.number("limit", problem.limit()),
                        Arg.text("slots", problem.slots())));
        if (problem.limit() == MAX_PARAMETER_SLOTS) {
            diagnostic = diagnostic.help("split the guest function or pass arguments in an array or object");
        } else {
            diagnostic = diagnostic.help("split the guest function into smaller methods");
        }
        if (problem.span() != null) {
            diagnostic = diagnostic.primary(problem.span(), null);
        }
        return diagnostic.build();
    }

    /**
     * Creates a bounded verification failure with at most sixteen notes.
     *
     * @param name emitted nominal class name
     * @param messages complete verifier messages in verifier order
     * @return a locationless {@code AN0726} diagnostic
     */
    @NotNull
    private static Diagnostic verificationDiagnostic(@NotNull final ClassDesc name,
            @NotNull final List<String> messages) {
        Diagnostic.Builder diagnostic = Diagnostic.builder(
                JvmCodes.VERIFICATION_FAILED,
                JvmCodes.VERIFICATION_FAILED.template().bind(
                        Arg.code("class", ClassFileFailures.binaryName(name)),
                        Arg.text("error", ClassFileFailures.firstLine(
                                messages.getFirst(), MAX_DIAGNOSTIC_TEXT))));
        final int noteCount = Math.min(15, messages.size() - 1);
        for (int index = 1; index <= noteCount; index++) {
            diagnostic = diagnostic.note(
                    ClassFileFailures.firstLine(messages.get(index), MAX_DIAGNOSTIC_TEXT));
        }
        final int omitted = messages.size() - 1 - noteCount;
        if (omitted > 0) {
            diagnostic = diagnostic.note(omitted + " more verification errors omitted");
        }
        return diagnostic.build();
    }

    /**
     * Describes one method-frame limit failure.
     *
     * @param method method display spelling
     * @param slots human-readable slot kind
     * @param limit applicable class-file or JVM limit
     * @param span first mapped span in the affected method, or {@code null}
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record FrameProblem(@NotNull String method, @NotNull String slots, int limit, @Nullable Span span) {
    }

    /**
     * Configures immutable JVM emitters.
     *
     * <h2>Usage</h2>
     * <!-- @formatter:off -->
     * {@snippet lang=java id=declareGenerated :
     * final ClassDesc base = ClassDesc.of("gen.Base");
     * final ClassDesc child = ClassDesc.of("gen.Child");
     * final JvmEmitter emitter = JvmEmitter.builder()
     *         .declareClass(base, ConstantDescs.CD_Object)
     *         .declareClass(child, base)
     *         .verify(VerifyPolicy.ALWAYS)
     *         .build();
     * final JvmEmitResult result = emitter.emit(child, classBuilder ->
     *         classBuilder.withSuperclass(base).withMethodBody(
     *                 "choose", MethodTypeDesc.of(base, ConstantDescs.CD_boolean),
     *                 ClassFile.ACC_PUBLIC | ClassFile.ACC_STATIC, code -> {
     *                     final Label useBase = code.newLabel();
     *                     final Label done = code.newLabel();
     *                     code.iload(0).ifeq(useBase).aconst_null().checkcast(child).goto_(done);
     *                     code.labelBinding(useBase).aconst_null().checkcast(base).labelBinding(done).areturn();
     *                 }));
     * return result.isEmitted();
     * }
     * <!-- @formatter:on -->
     *
     * <p>A builder starts with Java 25 output, no whole-class verification, an 8,000-byte size warning, no failure
     * dump, no generated-type declarations and no user resolvers. Declarations and resolvers retain insertion order.
     * Repeating an identical declaration is a no-op; contradictory declarations fail immediately. The resource-parsing
     * fallback uses the system class loader read at {@link #build()} time unless
     * {@link #hierarchyLoader(ClassLoader)} replaces it.
     *
     * <p>Builders are reusable and confined to one thread. Building takes immutable snapshots and does not clear or
     * otherwise mutate builder state.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     * @see JvmEmitter#builder()
     */
    public static final class Builder {

        /**
         * Configured class-file major version.
         */
        private int classFileVersion = DEFAULT_CLASS_FILE_VERSION;

        /**
         * Generated classes and direct superclasses in insertion order.
         */
        @NotNull
        private final Map<ClassDesc, ClassDesc> declaredClasses = new LinkedHashMap<>();

        /**
         * Generated interfaces in insertion order.
         */
        @NotNull
        private final Set<ClassDesc> declaredInterfaces = new LinkedHashSet<>();

        /**
         * User hierarchy resolvers in call order.
         */
        @NotNull
        private final List<ClassHierarchyResolver> userResolvers = new ArrayList<>();

        /**
         * Explicit resource-parsing loader, or {@code null} to read the system loader at build time.
         */
        @Nullable
        private ClassLoader hierarchyLoader;

        /**
         * Whole-class verification policy.
         */
        @NotNull
        private VerifyPolicy verifyPolicy = VerifyPolicy.NEVER;

        /**
         * Strict bytecode size warning threshold.
         */
        private int methodSizeWarning = DEFAULT_METHOD_SIZE_WARNING;

        /**
         * Optional failure dump root.
         */
        @Nullable
        private Path failureDumpDirectory;

        /**
         * Creates one builder with documented defaults.
         */
        private Builder() {
        }

        /**
         * Sets the class-file major version; the minor version is always zero.
         *
         * @param major class-file major version in {@code 45..69}
         * @return this reusable builder
         * @throws IllegalArgumentException if {@code major} is outside {@code 45..69}
         */
        @NotNull
        @Contract("_ -> this")
        public Builder classFileVersion(
                @Range(from = MIN_CLASS_FILE_VERSION, to = DEFAULT_CLASS_FILE_VERSION) final int major) {
            if (major < MIN_CLASS_FILE_VERSION || major > DEFAULT_CLASS_FILE_VERSION) {
                throw new IllegalArgumentException(
                        "classFileVersion must be in [" + MIN_CLASS_FILE_VERSION + ", "
                                + DEFAULT_CLASS_FILE_VERSION + "]: " + major);
            }
            this.classFileVersion = major;
            return this;
        }

        /**
         * Declares one generated class and its direct superclass for stack-map computation.
         *
         * @param type generated class descriptor
         * @param superclass direct superclass descriptor
         * @return this reusable builder
         * @throws NullPointerException if an argument is {@code null}
         * @throws IllegalArgumentException if an argument is not a class-or-interface descriptor, {@code type} was
         *         declared as an interface or with a different superclass, or the declaration forms a superclass cycle
         */
        @NotNull
        @Contract("_, _ -> this")
        public Builder declareClass(@NotNull final ClassDesc type, @NotNull final ClassDesc superclass) {
            requireClassType(type, "type");
            requireClassType(superclass, "superclass");
            if (this.declaredInterfaces.contains(type)) {
                throw new IllegalArgumentException("type is already declared as an interface: " + type.displayName());
            }
            final ClassDesc existing = this.declaredClasses.get(type);
            if (existing != null) {
                if (!existing.equals(superclass)) {
                    throw new IllegalArgumentException(
                            "type is already declared with superclass " + existing.displayName() + ": "
                                    + type.displayName());
                }
                return this;
            }
            this.requireAcyclicSuperclass(type, superclass);
            this.declaredClasses.put(type, superclass);
            return this;
        }

        /**
         * Declares one generated interface for stack-map computation.
         *
         * @param type generated interface descriptor
         * @return this reusable builder
         * @throws NullPointerException if {@code type} is {@code null}
         * @throws IllegalArgumentException if {@code type} is not a class-or-interface descriptor or was declared as a
         *         class
         */
        @NotNull
        @Contract("_ -> this")
        public Builder declareInterface(@NotNull final ClassDesc type) {
            requireClassType(type, "type");
            if (this.declaredClasses.containsKey(type)) {
                throw new IllegalArgumentException("type is already declared as a class: " + type.displayName());
            }
            this.declaredInterfaces.add(type);
            return this;
        }

        /**
         * Appends a hierarchy resolver after generated declarations and before the fallback loader.
         *
         * <p>A runtime exception or error thrown by the resolver propagates from emission with its original identity,
         * including when the JDK verifier would otherwise wrap it in a {@code VerifyError}. The combined declared,
         * user and fallback superclass answers must be acyclic; an answer closing an observed cycle produces an
         * {@link JvmEmitFailure#INVALID_CLASS} result after the body returns.
         *
         * @param resolver user hierarchy resolver
         * @return this reusable builder
         * @throws NullPointerException if {@code resolver} is {@code null}
         */
        @NotNull
        @Contract("_ -> this")
        public Builder resolver(@NotNull final ClassHierarchyResolver resolver) {
            this.userResolvers.add(Objects.requireNonNull(resolver, "resolver"));
            return this;
        }

        /**
         * Replaces the class-resource loader used by the final fallback resolver.
         *
         * <p>The resolver reads class headers through resources and never loads or initializes a class. Classes defined
         * dynamically without a resource require an explicit user resolver, such as one built from a caller-controlled
         * lookup.
         *
         * @param loader class loader whose resources supply class headers
         * @return this reusable builder
         * @throws NullPointerException if {@code loader} is {@code null}
         */
        @NotNull
        @Contract("_ -> this")
        public Builder hierarchyLoader(@NotNull final ClassLoader loader) {
            this.hierarchyLoader = Objects.requireNonNull(loader, "loader");
            return this;
        }

        /**
         * Sets the whole-class verification policy.
         *
         * @param policy verification policy
         * @return this reusable builder
         * @throws NullPointerException if {@code policy} is {@code null}
         */
        @NotNull
        @Contract("_ -> this")
        public Builder verify(@NotNull final VerifyPolicy policy) {
            this.verifyPolicy = Objects.requireNonNull(policy, "policy");
            return this;
        }

        /**
         * Sets the strict bytecode size above which a method receives {@code AN0721}.
         *
         * @param bytes warning threshold in {@code 1..65535}
         * @return this reusable builder
         * @throws IllegalArgumentException if {@code bytes} is outside {@code 1..65535}
         */
        @NotNull
        @Contract("_ -> this")
        public Builder methodSizeWarning(@Range(from = 1, to = MAX_CODE_LENGTH) final int bytes) {
            if (bytes < 1 || bytes > MAX_CODE_LENGTH) {
                throw new IllegalArgumentException(
                        "methodSizeWarning must be in [1, " + MAX_CODE_LENGTH + "]: " + bytes);
            }
            this.methodSizeWarning = bytes;
            return this;
        }

        /**
         * Configures best-effort failure dumps, or disables them with {@code null}.
         *
         * <p>A failure with written bytes replaces its same-name class dump. A failure without bytes removes a stale
         * same-name class dump, so the optional class file always represents the current failed result.
         *
         * @param directory dump root, or {@code null} to disable dumping
         * @return this reusable builder
         */
        @NotNull
        @Contract("_ -> this")
        public Builder dumpFailuresTo(@Nullable final Path directory) {
            this.failureDumpDirectory = directory;
            return this;
        }

        /**
         * Creates an immutable emitter from the current builder snapshot.
         *
         * @return a new thread-safe emitter
         * @throws IllegalStateException if verification is {@link VerifyPolicy#ALWAYS} and the configured class-file
         *         major version is below 50
         */
        @NotNull
        @CheckReturnValue
        @Contract(value = "-> new", pure = true)
        public JvmEmitter build() {
            if (this.verifyPolicy == VerifyPolicy.ALWAYS && this.classFileVersion < MIN_VERIFY_VERSION) {
                throw new IllegalStateException(
                        "verification requires classFileVersion at least " + MIN_VERIFY_VERSION + ": "
                                + this.classFileVersion);
            }
            final ClassLoader loader = this.hierarchyLoader == null
                    ? ClassLoader.getSystemClassLoader()
                    : this.hierarchyLoader;
            return new JvmEmitter(
                    this.classFileVersion,
                    this.declaredClasses,
                    this.declaredInterfaces,
                    this.userResolvers,
                    loader,
                    this.verifyPolicy,
                    this.methodSizeWarning,
                    this.failureDumpDirectory);
        }

        /**
         * Rejects a class declaration whose superclass chain reaches the declared class.
         *
         * <p>Declarations form a functional graph, so following the proposed superclass through the already declared
         * edges detects both a self declaration and every longer cycle before the JDK hierarchy resolver traverses it.
         *
         * @param type proposed generated class descriptor
         * @param superclass proposed direct superclass descriptor
         * @throws IllegalArgumentException if the proposed edge forms a superclass cycle
         */
        private void requireAcyclicSuperclass(@NotNull final ClassDesc type, @NotNull final ClassDesc superclass) {
            ClassDesc current = superclass;
            while (true) {
                if (current.equals(type)) {
                    throw new IllegalArgumentException(
                            "cyclic superclass declaration: " + type.displayName() + " -> "
                                    + superclass.displayName());
                }
                current = this.declaredClasses.get(current);
                if (current == null) {
                    return;
                }
            }
        }

        /**
         * Rejects primitive and array descriptors in generated hierarchy declarations.
         *
         * @param type descriptor to validate
         * @param parameter parameter name for exceptions
         * @throws NullPointerException if {@code type} is {@code null}
         * @throws IllegalArgumentException if {@code type} is not a class-or-interface descriptor
         */
        private static void requireClassType(@NotNull final ClassDesc type, @NotNull final String parameter) {
            Objects.requireNonNull(type, parameter);
            if (!type.isClassOrInterface()) {
                throw new IllegalArgumentException(
                        parameter + " must be a class-or-interface descriptor: " + type);
            }
        }
    }
}
