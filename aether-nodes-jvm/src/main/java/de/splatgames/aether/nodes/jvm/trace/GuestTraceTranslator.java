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

package de.splatgames.aether.nodes.jvm.trace;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.TraceFrame;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.diagnostic.message.MessageTemplate;
import de.splatgames.aether.nodes.jvm.JvmCodes;
import de.splatgames.aether.nodes.jvm.define.DefinedBatch;
import de.splatgames.aether.nodes.jvm.define.DefinedClass;
import de.splatgames.aether.nodes.jvm.internal.ClassFileFailures;
import de.splatgames.aether.nodes.jvm.line.JvmLineMap;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.regex.Pattern;

/**
 * Translates registered generated JVM frames back to stable class names and guest source spans.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=translateTrace :
 * final SourceMap sources = SourceMap.create();
 * final SourceUnit unit = sources.addRoot(SourceText.of("guest.g", "boom"));
 * final Span marked = unit.span(0, 4);
 * final LineMapper lines = LineMapper.synthetic();
 * final ClassDesc name = ClassDesc.of("example.trace.Throwing");
 * final ClassDesc exception = ClassDesc.of("java.lang.IllegalStateException");
 * final EmittedClass emitted = JvmEmitter.defaults().emit(
 *         name, lines, classBuilder -> classBuilder
 *                 .withFlags(ClassFile.ACC_PUBLIC | ClassFile.ACC_FINAL)
 *                 .withMethodBody(
 *                         "run", MethodTypeDesc.of(ConstantDescs.CD_void),
 *                         ClassFile.ACC_PUBLIC | ClassFile.ACC_STATIC, code -> {
 *                             lines.mark(code, marked);
 *                             code.new_(exception).dup().ldc("generated boom").invokespecial(
 *                                     exception, "<init>", MethodTypeDesc.of(
 *                                             ConstantDescs.CD_void, ConstantDescs.CD_String)).athrow();
 *                         })).emittedOrThrow();
 * final DefinedClass defined = ClassDefiner.isolatedLoader(JvmDefineSnippets.class.getClassLoader())
 *         .define(emitted, null);
 * final GuestTraceTranslator translator = GuestTraceTranslator.create();
 * translator.register(defined);
 * try {
 *     defined.findStatic("run", MethodTypeDesc.of(ConstantDescs.CD_void)).invokeExact();
 *     return false;
 * } catch (final Throwable failure) {
 *     final List<MappedFrame> frames = translator.translate(failure);
 *     return !frames.isEmpty() && marked.equals(frames.getFirst().span());
 * }
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Registration</h2>
 * <p>{@link #register(DefinedClass)} retains only a weak class key plus the stable binary name, line map and hidden
 * bit. It does not retain the class, its loader, its definition value or class bytes. Registering therefore does not
 * prevent a non-strong hidden class or an isolated loader from unloading. Re-registering the same class is idempotent.
 *
 * <h2>Capturing and translating</h2>
 * <p>{@link #captureCurrent()} uses a stack walker configured to reveal hidden frames and retain class references. It
 * is suitable for generated code that captures before throwing. {@link #translate(Throwable)} reads ordinary throwable
 * traces and returns frames from the deepest cause that contains at least one registered class. Ordinary traces omit
 * hidden frames unless the VM was started with {@code -XX:+ShowHiddenFrames}; use current capture inside generated code
 * or an isolated-loader definer when throwable translation must retain generated frames.
 *
 * <p>Both operations preserve innermost-first order and return at most 4,096 mapped frames. Cause traversal is
 * iterative, identity-cycle-safe and limited to 64 throwables. Unregistered framework, JDK and method-handle frames are
 * omitted.
 * Line numbers {@code -1}, {@code -2} and any absent mapping are retained with a null guest span.
 *
 * <h2>Thread safety</h2>
 * <p>Instances are thread-safe. One private lock protects both weak indexes; frame walks and list construction occur
 * outside the lock, with one short critical section per lookup. Concurrent registration, capture and translation are
 * supported.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see MappedFrame
 */
public final class GuestTraceTranslator {

    /**
     * Maximum mapped frames returned by one operation.
     */
    private static final int MAX_FRAMES = 4_096;

    /**
     * Maximum distinct throwables visited in one cause chain.
     */
    private static final int MAX_CAUSES = 64;

    /**
     * Maximum nested-cause notes attached to a generated-code failure.
     */
    private static final int MAX_CAUSE_NOTES = 8;

    /**
     * Maximum VM message text retained in one diagnostic item.
     */
    private static final int MAX_TEXT_UNITS = 512;

    /**
     * JDK initializer-failure suffix that names the thread that first triggered class initialization.
     */
    @NotNull
    private static final Pattern INITIALIZER_THREAD = Pattern.compile(" \\[in thread \\\".*\\\"\\]$");

    /**
     * Description shape rendered with the diagnostic renderer's own {@code in } prefix.
     */
    @NotNull
    private static final MessageTemplate METHOD = MessageTemplate.of("{method}");

    /**
     * Stack walker that reveals hidden frames and permits identity-based registration lookup.
     */
    @NotNull
    private static final StackWalker WALKER = StackWalker.getInstance(Set.of(
            StackWalker.Option.RETAIN_CLASS_REFERENCE,
            StackWalker.Option.SHOW_HIDDEN_FRAMES));

    /**
     * Guards both registration indexes and the purge threshold.
     */
    @NotNull
    private final Object lock = new Object();

    /**
     * Weak identity-equivalent class keys mapped to metadata that never references the class.
     */
    @NotNull
    private final Map<Class<?>, Registration> byClass = new WeakHashMap<>();

    /**
     * Throwable-frame names mapped back to weak class identities.
     */
    @NotNull
    private final Map<FrameKey, WeakReference<Class<?>>> byName = new HashMap<>();

    /**
     * Index size at which registration next purges cleared weak references.
     */
    private int purgeThreshold = 64;

    /**
     * Creates an empty translator.
     */
    private GuestTraceTranslator() {
    }

    /**
     * Creates an empty independent generated-frame registry.
     *
     * @return a new thread-safe translator
     */
    @NotNull
    @Contract(value = "-> new", pure = true)
    public static GuestTraceTranslator create() {
        return new GuestTraceTranslator();
    }

    /**
     * Registers one defined class without retaining its class or loader strongly.
     *
     * <p>The stable emitted binary name is used in mapped output; a hidden class's {@code /0x...} VM suffix never
     * leaks. Re-registering replaces the metadata and weak name entry atomically.
     *
     * @param defined the generated class and emitted line map to register
     * @throws NullPointerException if {@code defined} is {@code null}
     */
    public void register(@NotNull final DefinedClass defined) {
        Objects.requireNonNull(defined, "defined");
        final Class<?> type = defined.type();
        final ClassLoader loader = Objects.requireNonNull(type.getClassLoader(), "defined class loader");
        final Registration registration = new Registration(
                ClassFileFailures.binaryName(defined.emitted().name()), defined.emitted().lineMap(), type.isHidden());
        final FrameKey key = new FrameKey(loader.getName(), type.getName());
        synchronized (this.lock) {
            if (this.byName.size() >= this.purgeThreshold) {
                this.purgeClearedNames();
            }
            this.byClass.put(type, registration);
            this.byName.put(key, new WeakReference<>(type));
        }
    }

    /**
     * Registers every class in one completed batch in ascending batch order.
     *
     * @param batch the batch whose classes and line maps to register
     * @throws NullPointerException if {@code batch} is {@code null}
     */
    public void register(@NotNull final DefinedBatch batch) {
        Objects.requireNonNull(batch, "batch");
        for (final DefinedClass defined : batch.classes()) {
            this.register(defined);
        }
    }

    /**
     * Captures registered frames on the current thread, including hidden classes.
     *
     * <p>Frames are innermost first. Unregistered frames do not count against the 4,096-result limit. A hidden frame is
     * available only while the generated class is still active on the current stack.
     *
     * @return a new unmodifiable mapped-frame list
     */
    @NotNull
    @Unmodifiable
    @Contract(value = "-> new", pure = true)
    public List<MappedFrame> captureCurrent() {
        final List<MappedFrame> mapped = WALKER.walk(stream -> {
            final List<MappedFrame> result = new ArrayList<>();
            final Iterator<StackWalker.StackFrame> frames = stream.iterator();
            while (frames.hasNext() && result.size() < MAX_FRAMES) {
                final MappedFrame frame = this.map(frames.next());
                if (frame != null) {
                    result.add(frame);
                }
            }
            return result;
        });
        return Collections.unmodifiableList(mapped);
    }

    /**
     * Translates the deepest cause whose ordinary throwable trace contains a registered class.
     *
     * <p>At most 64 distinct causes are considered. Suppressed exceptions are ignored. Cause cycles terminate without
     * an exception, and outer wrappers are not concatenated because they repeat shared frames below the throw site.
     * Hidden classes are visible only when the VM included them in the throwable trace.
     *
     * @param throwable the failure whose cause chain to inspect
     * @return a new unmodifiable mapped-frame list, possibly empty
     * @throws NullPointerException if {@code throwable} is {@code null}
     */
    @NotNull
    @Unmodifiable
    @Contract(value = "_ -> new", pure = true)
    public List<MappedFrame> translate(@NotNull final Throwable throwable) {
        Objects.requireNonNull(throwable, "throwable");
        final List<Throwable> causes = causeChain(throwable);
        for (int causeIndex = causes.size() - 1; causeIndex >= 0; causeIndex--) {
            final List<MappedFrame> mapped = new ArrayList<>();
            final StackTraceElement[] elements = causes.get(causeIndex).getStackTrace();
            for (final StackTraceElement element : elements) {
                if (mapped.size() == MAX_FRAMES) {
                    break;
                }
                final MappedFrame frame = this.map(element);
                if (frame != null) {
                    mapped.add(frame);
                }
            }
            if (!mapped.isEmpty()) {
                return Collections.unmodifiableList(mapped);
            }
        }
        return Collections.unmodifiableList(new ArrayList<>());
    }

    /**
     * Converts mapped frames to diagnostic trace frames without duplicating the renderer's {@code in } prefix.
     *
     * <p>Input order and optional spans are preserved. The renderer displays a method named {@code run} as
     * {@code in `run`}, not {@code in in `run`}.
     *
     * @param frames mapped frames in the desired trace order
     * @return a new unmodifiable diagnostic-frame list in the same order
     * @throws NullPointerException if {@code frames} or an element is {@code null}
     */
    @NotNull
    @Unmodifiable
    @Contract(value = "_ -> new", pure = true)
    public static List<TraceFrame> toTraceFrames(@NotNull final List<MappedFrame> frames) {
        final List<MappedFrame> copy = List.copyOf(Objects.requireNonNull(frames, "frames"));
        final List<TraceFrame> trace = new ArrayList<>(copy.size());
        for (final MappedFrame frame : copy) {
            trace.add(new TraceFrame(METHOD.bind(Arg.code("method", frame.methodName())), frame.span()));
        }
        return Collections.unmodifiableList(trace);
    }

    /**
     * Converts a generated-code failure to a locationless {@code AN0730} diagnostic.
     *
     * <p>The first linkage error in the first 64 causes supplies the headline; when no linkage error exists, the
     * supplied failure does. Up to eight subsequent causes become bounded notes: a cause with a message is prefixed
     * {@code caused by }, while a cause without a message is represented by its bare exception type. Mapped trace
     * frames come from {@link #translate(Throwable)}. When hidden frames are absent, {@code entered} supplies the
     * stable class name. Run-specific hidden-class addresses and JDK initializer-thread suffixes are removed from VM
     * messages.
     *
     * @param entered the generated class whose handle was entered
     * @param failure the throwable escaping generated execution or initialization
     * @return an immutable locationless linkage diagnostic with mapped trace frames
     * @throws NullPointerException if {@code entered} or {@code failure} is {@code null}
     */
    @NotNull
    public Diagnostic generatedCodeFailure(@NotNull final DefinedClass entered,
                                           @NotNull final Throwable failure) {
        Objects.requireNonNull(entered, "entered");
        Objects.requireNonNull(failure, "failure");
        final List<MappedFrame> frames = this.translate(failure);
        final List<Throwable> chain = causeChain(failure);
        Throwable reported = failure;
        int reportedIndex = 0;
        for (int index = 0; index < chain.size(); index++) {
            if (chain.get(index) instanceof LinkageError) {
                reported = chain.get(index);
                reportedIndex = index;
                break;
            }
        }
        final String className = frames.isEmpty()
                ? ClassFileFailures.binaryName(entered.emitted().name())
                : frames.getFirst().className();
        final String reportText = describe(reported, false);
        Diagnostic.Builder builder = Diagnostic.builder(
                JvmCodes.LINKAGE_FAILED,
                JvmCodes.LINKAGE_FAILED.template().bind(
                        Arg.code("class", className), Arg.text("message", reportText)));
        int noteCount = 0;
        for (int index = reportedIndex + 1; index < chain.size() && noteCount < MAX_CAUSE_NOTES; index++) {
            builder = builder.note(describe(chain.get(index), true));
            noteCount++;
        }
        for (final TraceFrame frame : toTraceFrames(frames)) {
            builder = builder.trace(frame);
        }
        return builder.build();
    }

    /**
     * Maps one live stack-walker frame through the weak class index.
     *
     * @param frame the current live JVM frame
     * @return a stable mapped frame, or {@code null} when unregistered
     */
    @Nullable
    private MappedFrame map(@NotNull final StackWalker.StackFrame frame) {
        final Registration registration;
        synchronized (this.lock) {
            registration = this.byClass.get(frame.getDeclaringClass());
        }
        if (registration == null) {
            return null;
        }
        final int line = frame.getLineNumber();
        return new MappedFrame(
                registration.binaryName(), frame.getMethodName(), line, registration.lineMap().spanOf(line),
                registration.hidden());
    }

    /**
     * Maps one throwable frame by loader name and exact VM class name.
     *
     * @param element the immutable throwable frame
     * @return a stable mapped frame, or {@code null} when unregistered or unloaded
     */
    @Nullable
    private MappedFrame map(@NotNull final StackTraceElement element) {
        final Class<?> type;
        final Registration registration;
        synchronized (this.lock) {
            final WeakReference<Class<?>> reference = this.byName.get(
                    new FrameKey(element.getClassLoaderName(), element.getClassName()));
            type = reference == null ? null : reference.get();
            registration = type == null ? null : this.byClass.get(type);
        }
        if (registration == null) {
            return null;
        }
        final int line = element.getLineNumber();
        return new MappedFrame(
                registration.binaryName(), element.getMethodName(), line, registration.lineMap().spanOf(line),
                registration.hidden());
    }

    /**
     * Collects a bounded cause chain while rejecting identity cycles.
     *
     * @param first the outermost failure
     * @return a mutable list ordered outermost to deepest
     */
    @NotNull
    private static List<Throwable> causeChain(@NotNull final Throwable first) {
        final List<Throwable> chain = new ArrayList<>();
        final Set<Throwable> seen = Collections.newSetFromMap(new IdentityHashMap<>());
        Throwable current = first;
        while (current != null && chain.size() < MAX_CAUSES && seen.add(current)) {
            chain.add(current);
            current = current.getCause();
        }
        return chain;
    }

    /**
     * Produces one bounded deterministic throwable description.
     *
     * @param throwable the throwable to describe
     * @param causePrefix whether a non-null message receives the {@code caused by } prefix
     * @return the exception type and optional first message line
     */
    @NotNull
    private static String describe(@NotNull final Throwable throwable, final boolean causePrefix) {
        final String type = ClassFileFailures.withoutHiddenClassAddresses(throwable.getClass().getName());
        final String message = throwable.getMessage();
        if (message == null) {
            return type;
        }
        final String addressFreeDetail = ClassFileFailures.withoutHiddenClassAddresses(
                ClassFileFailures.firstLine(message, MAX_TEXT_UNITS));
        final String detail = throwable instanceof ExceptionInInitializerError
                ? withoutInitializerThreadName(addressFreeDetail)
                : addressFreeDetail;
        return (causePrefix ? "caused by " : "") + type + ": " + detail;
    }

    /**
     * Removes JDK's run-specific initializer-thread suffix from a second-use initialization failure.
     *
     * @param message the bounded address-free initializer failure text
     * @return the message without its optional JDK thread suffix
     */
    @NotNull
    private static String withoutInitializerThreadName(@NotNull final String message) {
        return INITIALIZER_THREAD.matcher(message).replaceFirst("");
    }

    /**
     * Removes cleared class-name entries and derives the next amortized purge threshold.
     */
    private void purgeClearedNames() {
        this.byName.values().removeIf(reference -> reference.get() == null);
        this.purgeThreshold = Math.max(64, this.byName.size() * 2);
    }

    /**
     * Returns a bounded snapshot of the currently reachable registration count.
     *
     * @return the live weak-key count enclosed in {@code GuestTraceTranslator[...]}
     */
    @NotNull
    @Override
    public String toString() {
        synchronized (this.lock) {
            return "GuestTraceTranslator[" + this.byClass.size() + " registered]";
        }
    }

    /**
     * Stores mapping metadata without a back-reference to the defined class or loader.
     *
     * @param binaryName stable emitted binary name
     * @param lineMap immutable generated-line mapping
     * @param hidden whether the VM class is hidden
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Registration(@NotNull String binaryName, @NotNull JvmLineMap lineMap, boolean hidden) {

        /**
         * Rejects null metadata that would otherwise fail during a later stack walk.
         *
         * @throws NullPointerException if {@code binaryName} or {@code lineMap} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        private Registration {
            Objects.requireNonNull(binaryName, "binaryName");
            Objects.requireNonNull(lineMap, "lineMap");
        }
    }

    /**
     * Identifies one throwable-frame class without retaining its loader.
     *
     * @param loaderName VM loader name, or {@code null} for an unnamed loader
     * @param className exact VM class name, including a hidden suffix when present
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record FrameKey(@Nullable String loaderName, @NotNull String className) {

        /**
         * Rejects a null VM class name while permitting an unnamed loader.
         *
         * @throws NullPointerException if {@code className} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        private FrameKey {
            Objects.requireNonNull(className, "className");
        }
    }
}
