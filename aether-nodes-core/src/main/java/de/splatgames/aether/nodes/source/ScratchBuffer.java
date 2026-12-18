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

package de.splatgames.aether.nodes.source;

import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;

import java.util.Objects;

/**
 * Collects session-local spellings under a source id reserved before their text exists.
 *
 * <p>A scratch buffer supports pasted, stringized and otherwise synthesized spellings that later expansion segments
 * reference one-to-one. {@link #unit()} is stable from opening through sealing, so spans returned by {@link #append}
 * remain valid after {@link #seal()} registers the unit as synthetic text. Scratch units are never interned: two equal
 * buffers always seal to distinct units.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=scratchSpelling :
 * final SourceMap sources = SourceMap.create();
 * final SourceUnit root = sources.addRoot(SourceText.of("input", "value"));
 * final Span spelling;
 * final SourceUnit expanded;
 * try (ScratchBuffer scratch = sources.openScratch("pasted tokens", root.span(0, 5))) {
 *     spelling = scratch.append("joined");
 *     expanded = sources.beginExpansion(root.span(), "PASTE", ExpansionKind.FUNCTION_MACRO)
 *             .appendSpelled(spelling)
 *             .finish();
 * }
 * return expanded.text().asString();
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Lifecycle</h2>
 * {@link #seal()} and {@link #close()} are idempotent. A limit failure leaves the buffer open and retryable, while an
 * append after successful sealing fails. If a sweep removed the optional cause before sealing, sealing still succeeds
 * and registers an unanchored synthetic unit. A buffer that is abandoned without sealing leaves a permanent
 * allocated-id hole; callers therefore seal in a {@code finally} block or use try-with-resources.
 *
 * <h2>Thread safety</h2>
 * Instances are confined to the thread that opened them. Spans into an unsealed buffer may be consumed only on that
 * thread. The sealed {@link SourceUnit} is immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see SourceMap#openScratch(String, Span)
 * @see ExpansionBuilder#appendSpelled(Span)
 */
public final class ScratchBuffer implements AutoCloseable {

    /**
     * Lineage that reserved and eventually registers the unit id.
     */
    @NotNull
    private final SourceMap map;

    /**
     * Stable id consumed when the buffer was opened.
     */
    @NotNull
    private final SourceId unit;

    /**
     * User-facing reason recorded in the synthetic origin and text name.
     */
    @NotNull
    private final String description;

    /**
     * Optional location that caused the scratch text.
     */
    @Nullable
    private final Span cause;

    /**
     * Mutable spelling storage retained after sealing for direct span reads.
     */
    @NotNull
    private final StringBuilder contents = new StringBuilder();

    /**
     * Registered unit after successful sealing, or {@code null} while open.
     */
    @Nullable
    private SourceUnit sealedUnit;

    /**
     * Creates an open buffer for an id already reserved by its map.
     *
     * @param map the owning source map
     * @param unit the reserved id
     * @param description the synthetic-text description
     * @param cause the optional source cause
     */
    ScratchBuffer(@NotNull final SourceMap map, @NotNull final SourceId unit,
                  @NotNull final String description, @Nullable final Span cause) {
        this.map = map;
        this.unit = unit;
        this.description = description;
        this.cause = cause;
    }

    /**
     * Returns the id reserved when the buffer was opened.
     *
     * @return the same lineage-local id before and after sealing
     */
    @NotNull
    @Contract(pure = true)
    public SourceId unit() {
        return this.unit;
    }

    /**
     * Returns the current number of UTF-16 code units.
     *
     * @return the accumulated spelling length
     */
    @Contract(pure = true)
    public @Range(from = 0, to = Integer.MAX_VALUE) int length() {
        return this.contents.length();
    }

    /**
     * Appends spelling text and returns its exact span in the reserved unit.
     *
     * <p>An empty string returns an empty span at the current end without changing the buffer. A unit-length failure
     * leaves the buffer unchanged.
     *
     * @param text the spelling text to append
     * @return the span covering exactly the appended text
     * @throws NullPointerException if {@code text} is {@code null}
     * @throws IllegalStateException if the buffer is sealed
     * @throws SourceLimitException if the proposed length exceeds the map's unit-length limit
     */
    @NotNull
    public Span append(@NotNull final String text) {
        Objects.requireNonNull(text, "text");
        this.requireOpen();
        final long proposed = (long) this.contents.length() + text.length();
        if (proposed > this.map.limits().maxUnitLength()) {
            throw new SourceLimitException(
                    SourceLimit.UNIT_LENGTH, this.map.limits().maxUnitLength(), proposed, this.cause);
        }
        final int start = this.contents.length();
        this.contents.append(text);
        return Span.of(this.unit, start, this.contents.length());
    }

    /**
     * Returns the exact substring identified by a span in this buffer.
     *
     * <p>The operation reads the retained buffer directly and works before and after sealing.
     *
     * @param span a span in {@link #unit()}
     * @return the exact buffered substring
     * @throws NullPointerException if {@code span} is {@code null}
     * @throws IllegalArgumentException if the span identifies another unit
     * @throws IndexOutOfBoundsException if the span end exceeds {@link #length()}
     */
    @NotNull
    @Contract(pure = true)
    public String text(@NotNull final Span span) {
        Objects.requireNonNull(span, "span");
        this.requireOwnUnit(span);
        Objects.checkFromToIndex(span.start(), span.end(), this.contents.length());
        return this.contents.substring(span.start(), span.end());
    }

    /**
     * Reports whether the reserved source unit has been registered.
     *
     * @return {@code true} after the first successful seal
     */
    @Contract(pure = true)
    public boolean isSealed() {
        return this.sealedUnit != null;
    }

    /**
     * Registers the accumulated text as a non-interned synthetic unit.
     *
     * <p>Repeated calls return the identical unit. Limits are checked in {@link SourceLimit} declaration order. A
     * failure publishes no unit and leaves the buffer open for a later retry. When a sweep has removed the optional
     * cause, sealing records an unanchored synthetic unit rather than retaining a stale source reference.
     *
     * @return the registered source unit
     * @throws SourceLimitException if live-unit, unit-length or total-length limits reject registration
     * @throws IllegalStateException if called from the owning map's sweep predicate
     */
    @NotNull
    public SourceUnit seal() {
        if (this.sealedUnit == null) {
            this.sealedUnit = this.map.sealScratch(this);
        }
        return this.sealedUnit;
    }

    /**
     * Seals the buffer if it is still open.
     *
     * @throws SourceLimitException if a source limit rejects sealing
     * @throws IllegalStateException if called from the owning map's sweep predicate
     */
    @Override
    public void close() {
        if (this.sealedUnit == null) {
            this.seal();
        }
    }

    /**
     * Returns a bounded state summary without spelling contents.
     *
     * @return the reserved id, length and open or sealed state
     */
    @NotNull
    @Override
    @Contract(pure = true)
    public String toString() {
        return "ScratchBuffer[" + this.unit + ", " + this.contents.length() + " chars, "
                + (this.sealedUnit == null ? "open" : "sealed") + "]";
    }

    /**
     * Returns the synthetic description retained for registration.
     *
     * @return the non-null description
     */
    @NotNull
    String description() {
        return this.description;
    }

    /**
     * Returns the optional source cause retained for registration.
     *
     * @return the cause span, or {@code null}
     */
    @Nullable
    Span cause() {
        return this.cause;
    }

    /**
     * Copies the complete current contents for immutable source-text registration.
     *
     * @return a string containing every appended spelling
     */
    @NotNull
    String contents() {
        return this.contents.toString();
    }

    /**
     * Appends one validated subrange directly into an expansion text builder.
     *
     * @param span the validated span in the reserved unit
     * @param out the destination builder
     * @throws NullPointerException if {@code span} or {@code out} is {@code null}
     * @throws IllegalArgumentException if the span identifies another unit
     * @throws IndexOutOfBoundsException if the span exceeds current contents
     */
    void appendText(@NotNull final Span span, @NotNull final StringBuilder out) {
        Objects.requireNonNull(span, "span");
        Objects.requireNonNull(out, "out");
        this.requireOwnUnit(span);
        Objects.checkFromToIndex(span.start(), span.end(), this.contents.length());
        out.append(this.contents, span.start(), span.end());
    }

    /**
     * Rejects a mutating operation after successful sealing.
     *
     * @throws IllegalStateException if the buffer is sealed
     */
    private void requireOpen() {
        if (this.sealedUnit != null) {
            throw new IllegalStateException("scratch buffer is sealed");
        }
    }

    /**
     * Verifies that a span identifies the buffer's reserved unit.
     *
     * @param span the span to inspect
     * @throws IllegalArgumentException if its unit differs
     */
    private void requireOwnUnit(@NotNull final Span span) {
        if (!this.unit.equals(span.unit())) {
            throw new IllegalArgumentException(
                    "span " + span + " does not belong to scratch source unit " + this.unit);
        }
    }
}
