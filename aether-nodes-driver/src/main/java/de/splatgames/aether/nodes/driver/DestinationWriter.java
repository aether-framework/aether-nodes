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

package de.splatgames.aether.nodes.driver;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.Flushable;
import java.io.IOException;
import java.io.PrintStream;
import java.io.Writer;
import java.nio.CharBuffer;
import java.util.Objects;

/**
 * Adapts caller-owned appendables and owned file writers to a never-throwing diagnostic destination.
 *
 * <p>The first failure is sticky and represented as an {@link IOException}. An unchecked exception from an appendable
 * is retained as that exception's cause, and a {@link PrintStream} error indicator is retained as an I/O failure. Once
 * a failure occurs, later output is ignored so report writers shared with the build engine cannot turn a broken
 * diagnostics stream into an internal compiler error. Closing a caller-owned appendable only flushes it; closing an
 * owned writer closes it exactly once.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class DestinationWriter extends Writer {

    /**
     * Stores the underlying append target.
     */
    @NotNull
    private final Appendable target;

    /**
     * Stores whether closing this adapter owns and closes the target.
     */
    private final boolean owned;

    /**
     * Stores the stable destination text used by failure diagnostics.
     */
    @NotNull
    private final String display;

    /**
     * Stores the first destination failure in I/O form.
     */
    @Nullable
    private IOException failure;

    /**
     * Records completion so close is idempotent.
     */
    private boolean closed;

    /**
     * Creates a destination around a caller-owned appendable.
     *
     * @param target appendable that remains caller-owned
     * @param display non-empty diagnostic destination name
     * @return never-throwing writer adapter
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code display} is empty
     */
    @NotNull
    static DestinationWriter appendable(@NotNull final Appendable target, @NotNull final String display) {
        return new DestinationWriter(target, false, display);
    }

    /**
     * Creates a destination that owns and closes a file writer.
     *
     * @param target writer owned by the adapter
     * @param display non-empty diagnostic destination name
     * @return never-throwing writer adapter
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code display} is empty
     */
    @NotNull
    static DestinationWriter owned(@NotNull final Writer target, @NotNull final String display) {
        return new DestinationWriter(target, true, display);
    }

    /**
     * Stores one destination and ownership policy.
     *
     * @param target append target
     * @param owned whether close owns the target
     * @param display destination display text
     * @throws NullPointerException if {@code target} or {@code display} is {@code null}
     * @throws IllegalArgumentException if {@code display} is empty
     */
    private DestinationWriter(@NotNull final Appendable target,
            final boolean owned,
            @NotNull final String display) {
        this.target = Objects.requireNonNull(target, "target");
        this.owned = owned;
        this.display = Objects.requireNonNull(display, "display");
        if (display.isEmpty()) {
            throw new IllegalArgumentException("display must not be empty");
        }
    }

    /**
     * Appends a character range unless an earlier I/O failure made the destination unusable.
     *
     * @param characters source buffer
     * @param offset first source index
     * @param length character count
     * @throws IndexOutOfBoundsException if the range is outside the buffer
     */
    @Override
    public void write(@NotNull final char[] characters, final int offset, final int length) {
        Objects.checkFromIndexSize(offset, length, characters.length);
        if (!this.canWrite()) {
            return;
        }
        try {
            this.target.append(CharBuffer.wrap(characters, offset, length));
            this.recordPrintStreamFailure();
        } catch (final IOException exception) {
            this.record(exception);
        } catch (final RuntimeException exception) {
            this.record(uncheckedFailure(exception));
        }
    }

    /**
     * Appends a string range unless an earlier I/O failure made the destination unusable.
     *
     * @param text source text
     * @param offset first source index
     * @param length character count
     * @throws NullPointerException if {@code text} is {@code null}
     * @throws IndexOutOfBoundsException if the range is outside the text
     */
    @Override
    public void write(@NotNull final String text, final int offset, final int length) {
        Objects.requireNonNull(text, "text");
        Objects.checkFromIndexSize(offset, length, text.length());
        if (!this.canWrite()) {
            return;
        }
        try {
            this.target.append(text, offset, offset + length);
            this.recordPrintStreamFailure();
        } catch (final IOException exception) {
            this.record(exception);
        } catch (final RuntimeException exception) {
            this.record(uncheckedFailure(exception));
        }
    }

    /**
     * Flushes a flushable target and records its first destination failure.
     */
    @Override
    public void flush() {
        if (this.failure != null || this.closed) {
            return;
        }
        try {
            if (this.target instanceof Flushable flushable) {
                flushable.flush();
            }
            this.recordPrintStreamFailure();
        } catch (final IOException exception) {
            this.record(exception);
        } catch (final RuntimeException exception) {
            this.record(uncheckedFailure(exception));
        }
    }

    /**
     * Finishes the adapter exactly once and closes only an owned writer.
     */
    @Override
    public void close() {
        if (this.closed) {
            return;
        }
        this.closed = true;
        try {
            if (this.owned) {
                ((Writer) this.target).close();
            } else if (this.failure == null && this.target instanceof Flushable flushable) {
                flushable.flush();
            }
            this.recordPrintStreamFailure();
        } catch (final IOException exception) {
            this.record(exception);
        } catch (final RuntimeException exception) {
            this.record(uncheckedFailure(exception));
        }
    }

    /**
     * Returns the first destination failure observed by any operation.
     *
     * @return sticky I/O-form failure, or {@code null} while all destination operations have succeeded
     */
    @Nullable
    IOException failure() {
        return this.failure;
    }

    /**
     * Returns text suitable for a destination-failure diagnostic.
     *
     * @return configured non-empty destination name
     */
    @NotNull
    String display() {
        return this.display;
    }

    /**
     * Records a {@link PrintStream}'s deferred error indication when the target is one.
     *
     * <p>Print streams swallow I/O exceptions, so their failure is visible only through
     * {@link PrintStream#checkError()}.
     */
    private void recordPrintStreamFailure() {
        if (this.target instanceof PrintStream stream && stream.checkError()) {
            this.record(new IOException("print stream reported an error"));
        }
    }

    /**
     * Converts an unchecked appendable failure into the adapter's I/O failure representation.
     *
     * @param exception unchecked exception from a destination operation
     * @return failure retaining {@code exception} as its cause
     */
    @NotNull
    private static IOException uncheckedFailure(@NotNull final RuntimeException exception) {
        return new IOException("destination operation failed", exception);
    }

    /**
     * Indicates whether output may still reach the destination.
     *
     * @return {@code true} before close and before the first failure
     */
    private boolean canWrite() {
        return !this.closed && this.failure == null;
    }

    /**
     * Stores only the first I/O-form destination failure, including one declared by a renderer around this writer.
     *
     * @param exception observed failure
     */
    void record(@NotNull final IOException exception) {
        if (this.failure == null) {
            this.failure = exception;
        }
    }
}
