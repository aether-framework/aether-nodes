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
package de.splatgames.aether.nodes.ide.hints;

import de.splatgames.aether.nodes.ide.internal.OneLine;
import de.splatgames.aether.nodes.ide.navigation.Markup;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.CheckReturnValue;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;

import java.util.Objects;

/**
 * Describes one text that an editor shows between the characters of a file.
 *
 * <p>The text is not part of the file. It stands in front of the character at the offset, so a type hint uses the end
 * of the name it belongs to:
 *
 * <!-- @formatter:off -->
 * {@snippet lang=java id=inlayHintForms :
 * // let speed = 5minute      let speed: int = 5minute = 300 s
 * final InlayHint type = InlayHint.type(9, ": int");
 * final InlayHint unit = InlayHint.of(19, "= 300 s").withPaddingBefore();
 * // clamp(3, 9)              clamp(value: 3, limit: 9)
 * final InlayHint parameter = InlayHint.parameter(6, "value:");
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Tooltip</h2>
 * A tooltip that costs nothing is given with {@link #withTooltip}. One that has to be computed is left to
 * {@link InlayHintProvider#resolve}: the hint then carries {@linkplain #withData data} that names what it is about. A
 * hint may have both; the computed tooltip then replaces the first one when the user points at the hint.
 *
 * <h2>Thread safety</h2>
 * Instances are immutable and thread-safe. Every {@code with} method returns a copy.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 * @see InlayHintProvider
 */
@ApiStatus.Experimental
public final class InlayHint {

    /**
     * Largest length of a label in UTF-16 units; a longer one is shortened.
     */
    private static final int MAX_LABEL_LENGTH = 120;

    /**
     * Largest length of the data in UTF-16 units.
     */
    @ApiStatus.Internal
    public static final int MAX_DATA_LENGTH = 4_096;

    /**
     * Last character of a shortened label.
     */
    private static final char ELLIPSIS = '\u2026';

    /**
     * Offset of the character that the text stands in front of.
     */
    private final int offset;

    /**
     * Text to show.
     */
    @NotNull
    private final String label;

    /**
     * What the text shows.
     */
    @NotNull
    private final InlayHintKind kind;

    /**
     * Whether a gap separates the text from the character in front of it.
     */
    private final boolean paddingBefore;

    /**
     * Whether a gap separates the text from the character behind it.
     */
    private final boolean paddingAfter;

    /**
     * Tooltip that is known already, or {@code null}.
     */
    @Nullable
    private final Markup tooltip;

    /**
     * What a tooltip can be computed from, or {@code null}.
     */
    @Nullable
    private final String data;

    /**
     * Retains validated parts.
     *
     * @param offset the offset of the character that the text stands in front of
     * @param label the text to show
     * @param kind what the text shows
     * @param paddingBefore whether there is a gap in front of the text
     * @param paddingAfter whether there is a gap behind the text
     * @param tooltip the known tooltip, or {@code null}
     * @param data the data for a computed tooltip, or {@code null}
     */
    private InlayHint(final int offset, @NotNull final String label, @NotNull final InlayHintKind kind,
                      final boolean paddingBefore, final boolean paddingAfter,
                      @Nullable final Markup tooltip, @Nullable final String data) {
        this.offset = offset;
        this.label = label;
        this.kind = kind;
        this.paddingBefore = paddingBefore;
        this.paddingAfter = paddingAfter;
        this.tooltip = tooltip;
        this.data = data;
    }

    /**
     * Creates a hint of the kind {@link InlayHintKind#OTHER} without padding.
     *
     * <p>A label is one line. Line breaks and other control characters become a space; those at the end are dropped.
     * A label with more than 120 units is shortened and ends with an ellipsis. Neither is a
     * mistake of the caller, because the label often depends on the code of the user, such as the type of a large
     * structure.
     *
     * @param offset the offset of the character that the text stands in front of, or the length of the text
     * @param label the text to show
     * @return a hint without tooltip and data
     * @throws NullPointerException if {@code label} is {@code null}
     * @throws IllegalArgumentException if {@code offset} is negative or {@code label} has no visible text
     */
    @NotNull
    @Contract(value = "_, _ -> new", pure = true)
    public static InlayHint of(@Range(from = 0, to = Integer.MAX_VALUE) final int offset,
                               @NotNull final String label) {
        return create(offset, label, InlayHintKind.OTHER, false);
    }

    /**
     * Creates a hint that shows the type of something written without one.
     *
     * <p>The label holds everything the user sees, so for most languages it starts with the separator, for example
     * {@code ": int"}. It becomes one short line like that of {@link #of}.
     *
     * @param offset the offset of the character that the text stands in front of, mostly the end of a name
     * @param label the text to show
     * @return a hint without padding, tooltip and data
     * @throws NullPointerException if {@code label} is {@code null}
     * @throws IllegalArgumentException if {@code offset} is negative or {@code label} has no visible text
     */
    @NotNull
    @Contract(value = "_, _ -> new", pure = true)
    public static InlayHint type(@Range(from = 0, to = Integer.MAX_VALUE) final int offset,
                                 @NotNull final String label) {
        return create(offset, label, InlayHintKind.TYPE, false);
    }

    /**
     * Creates a hint that shows the name of the parameter an argument belongs to.
     *
     * <p>It has padding behind it, so that the name does not touch the argument. The label becomes one short line like
     * that of {@link #of}.
     *
     * @param offset the start of the argument
     * @param label the text to show, for example {@code "value:"}
     * @return a hint without tooltip and data
     * @throws NullPointerException if {@code label} is {@code null}
     * @throws IllegalArgumentException if {@code offset} is negative or {@code label} has no visible text
     */
    @NotNull
    @Contract(value = "_, _ -> new", pure = true)
    public static InlayHint parameter(@Range(from = 0, to = Integer.MAX_VALUE) final int offset,
                                      @NotNull final String label) {
        return create(offset, label, InlayHintKind.PARAMETER, true);
    }

    /**
     * Copies the hint to another place.
     *
     * @param place the offset of the character that the text stands in front of, or the length of the text
     * @return a copy at this place
     * @throws IllegalArgumentException if {@code place} is negative
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "_ -> new", pure = true)
    public InlayHint withOffset(@Range(from = 0, to = Integer.MAX_VALUE) final int place) {
        return new InlayHint(requireOffset(place), this.label, this.kind, this.paddingBefore, this.paddingAfter,
                this.tooltip, this.data);
    }

    /**
     * Copies the hint with a gap between its text and the character in front of it.
     *
     * <p>A gap has the colour of the editor and not that of the hint, unlike a space in the label.
     *
     * @return a copy with this gap; a gap behind the text stays
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "-> new", pure = true)
    public InlayHint withPaddingBefore() {
        return new InlayHint(this.offset, this.label, this.kind, true, this.paddingAfter, this.tooltip, this.data);
    }

    /**
     * Copies the hint with a gap between its text and the character behind it.
     *
     * <p>A gap has the colour of the editor and not that of the hint, unlike a space in the label.
     *
     * @return a copy with this gap; a gap in front of the text stays
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "-> new", pure = true)
    public InlayHint withPaddingAfter() {
        return new InlayHint(this.offset, this.label, this.kind, this.paddingBefore, true, this.tooltip, this.data);
    }

    /**
     * Copies the hint with a tooltip that is sent together with it.
     *
     * <p>Use this for a text that is at hand. The tooltips of all visible hints are sent again after every change, so
     * a long or costly one belongs into {@link InlayHintProvider#resolve}.
     *
     * @param markup the tooltip
     * @return a copy with the tooltip
     * @throws NullPointerException if {@code markup} is {@code null}
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "_ -> new", pure = true)
    public InlayHint withTooltip(@NotNull final Markup markup) {
        return new InlayHint(this.offset, this.label, this.kind, this.paddingBefore, this.paddingAfter,
                Objects.requireNonNull(markup, "markup"), this.data);
    }

    /**
     * Copies the hint with the data that {@link InlayHintProvider#resolve} gets.
     *
     * <p>An editor keeps the data and sends it back, so it holds no secret. It may hold an offset, because it comes
     * back only while the file has exactly the text the hint was made for. Use an offset or another short key, not a
     * text of the file: that can be longer than the data may be, and the exception ends the whole request.
     *
     * @param value what the tooltip can be computed from
     * @return a copy with the data
     * @throws NullPointerException if {@code value} is {@code null}
     * @throws IllegalArgumentException if {@code value} has more than {@value #MAX_DATA_LENGTH} units
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "_ -> new", pure = true)
    public InlayHint withData(@NotNull final String value) {
        Objects.requireNonNull(value, "value");
        if (value.length() > MAX_DATA_LENGTH) {
            throw new IllegalArgumentException("the data of an inlay hint has " + value.length()
                    + " units, more than " + MAX_DATA_LENGTH);
        }
        return new InlayHint(this.offset, this.label, this.kind, this.paddingBefore, this.paddingAfter,
                this.tooltip, value);
    }

    /**
     * Validates the offset and makes the label one short line.
     *
     * @param offset the offset of the hint
     * @param label the text to show
     * @param kind what the text shows
     * @param paddingAfter whether there is a gap behind the text
     * @return a new hint
     * @throws NullPointerException if {@code label} is {@code null}
     * @throws IllegalArgumentException if the offset is negative or the label has no visible text
     */
    @NotNull
    private static InlayHint create(final int offset, @NotNull final String label, @NotNull final InlayHintKind kind,
                                    final boolean paddingAfter) {
        requireOffset(offset);
        final String line = OneLine.joined(Objects.requireNonNull(label, "label"));
        return new InlayHint(offset, shortened(OneLine.require("the label of an inlay hint", line)), kind,
                false, paddingAfter, null, null);
    }

    /**
     * Accepts the offset of a hint.
     *
     * @param offset the offset to check
     * @return the same offset
     * @throws IllegalArgumentException if the offset is negative
     */
    private static int requireOffset(final int offset) {
        if (offset < 0) {
            throw new IllegalArgumentException("the offset of an inlay hint is not negative, but it is " + offset);
        }
        return offset;
    }

    /**
     * Cuts a long label without splitting a surrogate pair.
     *
     * @param label the label, one line
     * @return the label itself, or its start with an ellipsis, at most {@value #MAX_LABEL_LENGTH} units
     */
    @NotNull
    private static String shortened(@NotNull final String label) {
        if (label.length() <= MAX_LABEL_LENGTH) {
            return label;
        }
        int end = MAX_LABEL_LENGTH - 1;
        if (Character.isHighSurrogate(label.charAt(end - 1)) && Character.isLowSurrogate(label.charAt(end))) {
            end--;
        }
        return label.substring(0, end) + ELLIPSIS;
    }

    /**
     * Returns the place of the hint.
     *
     * @return the offset of the character that the text stands in front of, or the length of the text
     */
    @Contract(pure = true)
    public @Range(from = 0, to = Integer.MAX_VALUE) int offset() {
        return this.offset;
    }

    /**
     * Returns the text to show.
     *
     * @return one line with at most {@value #MAX_LABEL_LENGTH} units
     */
    @NotNull
    @Contract(pure = true)
    public String label() {
        return this.label;
    }

    /**
     * Returns what the text shows.
     *
     * @return the kind of the hint
     */
    @NotNull
    @Contract(pure = true)
    public InlayHintKind kind() {
        return this.kind;
    }

    /**
     * Reports whether a gap separates the text from the character in front of it.
     *
     * @return whether there is a gap in front of the text
     */
    @Contract(pure = true)
    public boolean hasPaddingBefore() {
        return this.paddingBefore;
    }

    /**
     * Reports whether a gap separates the text from the character behind it.
     *
     * @return whether there is a gap behind the text
     */
    @Contract(pure = true)
    public boolean hasPaddingAfter() {
        return this.paddingAfter;
    }

    /**
     * Returns the tooltip that is sent together with the hint.
     *
     * @return the tooltip, or {@code null} for none
     */
    @Nullable
    @Contract(pure = true)
    public Markup tooltip() {
        return this.tooltip;
    }

    /**
     * Returns what a tooltip can be computed from.
     *
     * @return the data for {@link InlayHintProvider#resolve}, or {@code null} when there is nothing to compute
     */
    @Nullable
    @Contract(pure = true)
    public String data() {
        return this.data;
    }

    /**
     * Compares all parts.
     *
     * @param object the value to compare
     * @return {@code true} when both show the same text at the same place in the same way
     */
    @Override
    @Contract(value = "null -> false", pure = true)
    public boolean equals(@Nullable final Object object) {
        return this == object || (object instanceof InlayHint other
                && this.offset == other.offset
                && this.label.equals(other.label)
                && this.kind == other.kind
                && this.paddingBefore == other.paddingBefore
                && this.paddingAfter == other.paddingAfter
                && Objects.equals(this.tooltip, other.tooltip)
                && Objects.equals(this.data, other.data));
    }

    /**
     * Hashes offset, label, tooltip and data, which tell apart the hints of one file.
     *
     * @return a deterministic hash
     */
    @Override
    @Contract(pure = true)
    public int hashCode() {
        return ((this.offset * 31 + this.label.hashCode()) * 31 + Objects.hashCode(this.tooltip)) * 31
                + Objects.hashCode(this.data);
    }

    /**
     * Returns offset and kind, never a text, because it can repeat the text of the file.
     *
     * @return a description such as {@code InlayHint[TYPE at 9]}
     */
    @NotNull
    @Override
    @Contract(pure = true)
    public String toString() {
        return "InlayHint[" + this.kind + " at " + this.offset + "]";
    }
}
