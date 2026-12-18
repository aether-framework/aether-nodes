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

package de.splatgames.aether.nodes.kit.jvmsig;

import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;

import java.util.Objects;

/**
 * Selects standalone text or a range of an existing source unit as signature compiler input.
 *
 * <p>Standalone text is compiled in a private source map whose unit is named {@code <signature>}. A unit input retains
 * host offsets and provenance; its selected range is validated without materializing the unit text. Values are
 * immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see SignatureCompiler
 */
public final class SignatureInput {

    /**
     * Existing source map, or {@code null} for standalone text.
     */
    @Nullable
    private final SourceMap sourceMap;

    /**
     * Existing source unit, or {@code null} for standalone text.
     */
    @Nullable
    private final SourceUnit unit;

    /**
     * Standalone text, or {@code null} for a unit range.
     */
    @Nullable
    private final String text;

    /**
     * Inclusive unit-relative start.
     */
    private final int start;

    /**
     * Exclusive unit-relative end.
     */
    private final int end;

    /**
     * Creates an already validated input value.
     *
     * @param sourceMap existing map or {@code null}
     * @param unit existing unit or {@code null}
     * @param text standalone text or {@code null}
     * @param start inclusive offset
     * @param end exclusive offset
     */
    private SignatureInput(@Nullable final SourceMap sourceMap,
            @Nullable final SourceUnit unit,
            @Nullable final String text,
            final int start,
            final int end) {
        this.sourceMap = sourceMap;
        this.unit = unit;
        this.text = text;
        this.start = start;
        this.end = end;
    }

    /**
     * Creates a standalone signature input.
     *
     * @param text the complete signature text
     * @return a new immutable input spanning the complete text
     * @throws NullPointerException if {@code text} is {@code null}
     */
    @Contract("_ -> new")
    @NotNull
    public static SignatureInput of(@NotNull final String text) {
        final String checked = Objects.requireNonNull(text, "text");
        return new SignatureInput(null, null, checked, 0, checked.length());
    }

    /**
     * Creates an input over a half-open range of an existing source unit.
     *
     * @param map the map that owns {@code unit}
     * @param unit the source unit containing the signature
     * @param start inclusive unit-relative offset
     * @param end exclusive unit-relative offset
     * @return a new immutable range input
     * @throws NullPointerException if {@code map} or {@code unit} is {@code null}
     * @throws IllegalArgumentException if {@code unit.map() != map}
     * @throws IndexOutOfBoundsException if {@code 0 <= start <= end <= unit.length()} does not hold
     */
    @Contract("_, _, _, _ -> new")
    @NotNull
    public static SignatureInput of(@NotNull final SourceMap map,
            @NotNull final SourceUnit unit,
            @Range(from = 0, to = Integer.MAX_VALUE) final int start,
            @Range(from = 0, to = Integer.MAX_VALUE) final int end) {
        final SourceMap checkedMap = Objects.requireNonNull(map, "map");
        final SourceUnit checkedUnit = Objects.requireNonNull(unit, "unit");
        if (checkedUnit.map() != checkedMap) {
            throw new IllegalArgumentException("unit is not owned by the supplied source map: " + checkedUnit.name());
        }
        Objects.checkFromToIndex(start, end, checkedUnit.length());
        return new SignatureInput(checkedMap, checkedUnit, null, start, end);
    }

    /**
     * Returns the existing source unit used by a range input.
     *
     * @return the source unit, or {@code null} for standalone text
     */
    @Nullable
    public SourceUnit unit() {
        return this.unit;
    }

    /**
     * Returns the existing source map used by a range input.
     *
     * @return the source map, or {@code null} for standalone text
     */
    @Nullable
    public SourceMap sourceMap() {
        return this.sourceMap;
    }

    /**
     * Returns standalone signature text.
     *
     * @return the exact text, or {@code null} for a unit range
     */
    @Nullable
    public String text() {
        return this.text;
    }

    /**
     * Returns the inclusive source-unit offset.
     *
     * @return zero for standalone text, otherwise the configured unit offset
     */
    public int start() {
        return this.start;
    }

    /**
     * Returns the exclusive source-unit offset.
     *
     * @return text length for standalone text, otherwise the configured unit offset
     */
    public int end() {
        return this.end;
    }

    /**
     * Returns the selected UTF-16 length.
     *
     * @return {@code end() - start()}
     */
    @Range(from = 0, to = Integer.MAX_VALUE)
    public int length() {
        return this.end - this.start;
    }

    /**
     * Returns a bounded rendering of input identity and range without materializing unit text.
     *
     * @return text no longer than 256 UTF-16 code units
     */
    @Override
    @NotNull
    @Contract(pure = true)
    public String toString() {
        final String name = this.unit == null ? "<signature>" : this.unit.name();
        final String bounded = name.length() <= 200 ? name : name.substring(0, 199) + "…";
        return "SignatureInput[" + bounded + " " + this.start + ".." + this.end + "]";
    }
}
