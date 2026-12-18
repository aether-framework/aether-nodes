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

package de.splatgames.aether.nodes.jvm.line;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.jvm.JvmEmitFailure;
import de.splatgames.aether.nodes.jvm.internal.ClassFileFailures;
import de.splatgames.aether.nodes.jvm.internal.LineAbort;
import de.splatgames.aether.nodes.jvm.internal.LineSession;
import de.splatgames.aether.nodes.source.Span;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.lang.classfile.CodeBuilder;
import java.lang.classfile.constantpool.ConstantPoolBuilder;
import java.lang.constant.ClassDesc;
import java.util.Objects;
import java.util.SortedMap;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Owns lifecycle checks and sticky failure state shared by the two stateful mapping strategies.
 *
 * <p>The atomic claim is separate from the emitting-thread state so two concurrent emission attempts admit exactly one.
 * Code-builder ownership is checked through the class-wide constant-pool builder because nested block builders are not
 * identical to their enclosing method builder.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
abstract class LineRecorder implements LineSession {

    /**
     * Atomic one-class claim shared by competing emitter calls.
     */
    @NotNull
    private final AtomicBoolean bound = new AtomicBoolean();

    /**
     * Validated exact source-file value requested by the strategy.
     */
    @NotNull
    private final String sourceFileName;

    /**
     * Bound class, published before a competing bind can inspect it.
     */
    @Nullable
    private ClassDesc owner;

    /**
     * Constant pool shared by every code builder belonging to the bound class.
     */
    @Nullable
    private ConstantPoolBuilder pool;

    /**
     * Whether the emitter has ended the session.
     */
    private boolean finished;

    /**
     * First line-mapping failure, retained and rethrown by identity.
     */
    @Nullable
    private LineAbort failure;

    /**
     * Creates lifecycle state for one validated source-file name.
     *
     * @param sourceFileName the exact class-file source name
     * @throws NullPointerException if {@code sourceFileName} is {@code null}
     */
    LineRecorder(@NotNull final String sourceFileName) {
        this.sourceFileName = Objects.requireNonNull(sourceFileName, "sourceFileName");
    }

    /**
     * Atomically claims the recorder for one class and retains the winner's name for reuse diagnostics.
     *
     * @param candidate the class-or-interface descriptor being emitted
     * @throws NullPointerException if {@code candidate} is {@code null}
     * @throws IllegalArgumentException if another emission already claimed the recorder
     */
    @Override
    public synchronized void bind(@NotNull final ClassDesc candidate) {
        Objects.requireNonNull(candidate, "owner");
        if (!this.bound.compareAndSet(false, true)) {
            throw new IllegalArgumentException(this.mapperDisplay() + " was already used for class "
                    + ClassFileFailures.binaryName(Objects.requireNonNull(this.owner, "bound owner")));
        }
        this.owner = candidate;
    }

    /**
     * Captures the class-wide pool used to distinguish nested builders from builders of another class.
     *
     * @param candidate the bound class's constant-pool builder
     * @throws NullPointerException if {@code candidate} is {@code null}
     * @throws IllegalStateException if the recorder has not been bound or has finished
     */
    @Override
    public final void attach(@NotNull final ConstantPoolBuilder candidate) {
        Objects.requireNonNull(candidate, "pool");
        if (!this.bound.get()) {
            throw new IllegalStateException(this.factoryDisplay() + " is not bound to an emission; pass it to "
                    + "JvmEmitter.emit and mark inside the class body");
        }
        if (this.finished) {
            throw new IllegalStateException(this.factoryDisplay() + " already finished; create one mapper per class");
        }
        this.pool = candidate;
    }

    /**
     * Returns the exact source-file value written before the body executes.
     *
     * @return the validated source-file name
     */
    @NotNull
    @Override
    public final String sourceFileName() {
        return this.sourceFileName;
    }

    /**
     * Returns the first retained line failure without altering lifecycle state.
     *
     * @return the sticky abort, or {@code null}
     */
    @Nullable
    @Override
    public final LineAbort failure() {
        return this.failure;
    }

    /**
     * Ends the recorder and returns a fresh ordered snapshot; repeated calls return fresh equal snapshots.
     *
     * @return mappings recorded before completion
     * @throws IllegalStateException if no emission ever bound the recorder
     */
    @NotNull
    @Override
    public final SortedMap<Integer, Span> finish() {
        if (!this.bound.get()) {
            throw new IllegalStateException(this.factoryDisplay() + " is not bound to an emission; pass it to "
                    + "JvmEmitter.emit and mark inside the class body");
        }
        this.finished = true;
        return this.copyEntries();
    }

    /**
     * Validates lifecycle and ownership, records one line, and emits its line-number element.
     *
     * @param code the current method or nested-block builder
     * @param span the source span being marked
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalStateException if the recorder is unbound or finished
     * @throws IllegalArgumentException if {@code code} belongs to another class
     * @throws LineAbort if line mapping cannot represent the source position
     */
    final void mark(@NotNull final CodeBuilder code, @NotNull final Span span) {
        Objects.requireNonNull(code, "code");
        Objects.requireNonNull(span, "span");
        if (!this.bound.get()) {
            throw new IllegalStateException(this.factoryDisplay() + " is not bound to an emission; pass it to "
                    + "JvmEmitter.emit and mark inside the class body");
        }
        if (this.finished) {
            throw new IllegalStateException(this.factoryDisplay() + " already finished; create one mapper per class");
        }
        if (code.constantPool() != this.pool) {
            throw new IllegalArgumentException("code belongs to another class than "
                    + ClassFileFailures.binaryName(this.owner()));
        }
        if (this.failure != null) {
            throw this.failure;
        }
        code.lineNumber(this.lineOf(code, span));
    }

    /**
     * Retains and throws the first diagnosed line failure.
     *
     * @param kind the stable emission failure classification
     * @param diagnostic the complete source-labelled diagnostic
     * @return no value; the return type lets callers use the method in expression branches
     * @throws LineAbort always, reusing the first retained instance
     */
    final int abort(@NotNull final JvmEmitFailure kind, @NotNull final Diagnostic diagnostic) {
        if (this.failure == null) {
            this.failure = new LineAbort(kind, diagnostic);
        }
        throw this.failure;
    }

    /**
     * Returns the class descriptor after a successful bind.
     *
     * @return the bound class-or-interface descriptor
     * @throws IllegalStateException if the recorder is not bound
     */
    @NotNull
    final ClassDesc owner() {
        final ClassDesc result = this.owner;
        if (result == null) {
            throw new IllegalStateException("line recorder has no bound owner");
        }
        return result;
    }

    /**
     * Converts one validated mark into its representable JVM line number and records its reverse mapping.
     *
     * @param code the already ownership-checked builder
     * @param span the non-null marked span
     * @return a line number in {@code 1..65535}
     */
    abstract int lineOf(@NotNull final CodeBuilder code, @NotNull final Span span);

    /**
     * Copies strategy-specific mappings into a fresh ascending map.
     *
     * @return a mutable fresh snapshot owned by the caller
     */
    @NotNull
    abstract SortedMap<Integer, Span> copyEntries();

    /**
     * Returns the factory spelling used by lifecycle diagnostics.
     *
     * @return a bounded factory name ending in parentheses or an ellipsis
     */
    @NotNull
    abstract String factoryDisplay();

    /**
     * Returns the complete bounded mapper spelling used by reuse diagnostics.
     *
     * @return the same spelling as the public strategy's {@code toString()}
     */
    @NotNull
    abstract String mapperDisplay();
}
