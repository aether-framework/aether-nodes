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

package de.splatgames.aether.nodes.json;

import de.splatgames.aether.nodes.json.internal.JsonEscapes;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Prints arbitrarily deep JSON models with an explicit container-frame stack.
 *
 * <p>Frames retain one iterator or index per open container and never enqueue all children. Capped printing appends
 * only
 * enough scalar text to cross the cap and therefore bounds both work and retained frames for value string forms.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class JsonPrinter {

    /**
     * Maximum complete prefix retained by a value's bounded string form.
     */
    private static final int STRING_FORM_LIMIT = 256;

    /**
     * Prevents utility-class construction.
     */
    private JsonPrinter() {
    }

    /**
     * Returns compact JSON or a surrogate-safe bounded prefix with three ASCII dots.
     *
     * @param value the non-null value to print
     * @return complete compact JSON up to 256 units, otherwise at most 259 units
     * @throws NullPointerException if {@code value} is {@code null}
     */
    @NotNull
    static String bounded(@NotNull final JsonValue value) {
        Objects.requireNonNull(value, "value");
        final StringBuilder out = new StringBuilder(STRING_FORM_LIMIT + 8);
        final boolean complete = print(value, out, false, 0, STRING_FORM_LIMIT);
        if (complete && out.length() <= STRING_FORM_LIMIT) {
            return out.toString();
        }
        int end = Math.min(STRING_FORM_LIMIT, out.length());
        if (end > 0 && end < out.length()
                && Character.isHighSurrogate(out.charAt(end - 1))
                && Character.isLowSurrogate(out.charAt(end))) {
            end--;
        }
        return out.substring(0, end) + "...";
    }

    /**
     * Appends one value in compact or two-space indented form.
     *
     * @param value the non-null root value
     * @param out the destination receiving JSON text
     * @param pretty whether to insert newlines and two-space indentation
     * @param baseDepth the indentation depth already established by a surrounding writer
     * @param cap the destination length after which printing stops
     * @return {@code true} when the complete value was appended, or {@code false} after crossing {@code cap}
     * @throws NullPointerException if {@code value} or {@code out} is {@code null}
     * @throws IllegalArgumentException if {@code baseDepth} or {@code cap} is negative
     */
    static boolean print(@NotNull final JsonValue value,
            @NotNull final StringBuilder out,
            final boolean pretty,
            final int baseDepth,
            final int cap) {
        Objects.requireNonNull(value, "value");
        Objects.requireNonNull(out, "out");
        if (baseDepth < 0) {
            throw new IllegalArgumentException("baseDepth must be at least 0, but was " + baseDepth);
        }
        if (cap < 0) {
            throw new IllegalArgumentException("cap must be at least 0, but was " + cap);
        }
        final List<Frame> frames = new ArrayList<>();
        JsonValue current = value;
        while (out.length() <= cap) {
            if (current != null) {
                if (!appendValueStart(current, out, frames, pretty, baseDepth, cap)) {
                    return false;
                }
                current = null;
            }
            boolean selectedChild = false;
            while (!frames.isEmpty()) {
                final Frame frame = frames.getLast();
                if (frame.hasNext()) {
                    frame.appendPrefix(out, pretty, cap);
                    if (out.length() > cap) {
                        return false;
                    }
                    current = frame.takeNext(out, cap);
                    if (out.length() > cap) {
                        return false;
                    }
                    if (frame.lastWasDirect()) {
                        continue;
                    }
                    selectedChild = true;
                    break;
                }
                frame.appendClose(out, pretty);
                frames.removeLast();
                if (out.length() > cap) {
                    return false;
                }
            }
            if (selectedChild) {
                continue;
            }
            if (frames.isEmpty() && current == null) {
                return true;
            }
        }
        return false;
    }

    /**
     * Appends a scalar or opens one container and optionally pushes its frame.
     *
     * @param value the next value
     * @param out the destination
     * @param frames the open container stack
     * @param pretty whether indentation is enabled
     * @param baseDepth surrounding indentation depth
     * @param cap output cap
     * @return {@code false} when the cap was crossed
     */
    private static boolean appendValueStart(@NotNull final JsonValue value,
            @NotNull final StringBuilder out,
            @NotNull final List<Frame> frames,
            final boolean pretty,
            final int baseDepth,
            final int cap) {
        switch (value) {
            case final JsonString string -> JsonEscapes.appendQuoted(out, string.value(), cap);
            case final JsonNumber number -> appendCapped(out, number.lexeme(), cap);
            case JsonBoolean.TRUE -> appendCapped(out, "true", cap);
            case JsonBoolean.FALSE -> appendCapped(out, "false", cap);
            case JsonNull.INSTANCE -> appendCapped(out, "null", cap);
            case final JsonArray array -> {
                out.append('[');
                if (array.isEmpty()) {
                    out.append(']');
                } else {
                    frames.add(new Frame(array, baseDepth + frames.size()));
                }
            }
            case final JsonObject object -> {
                out.append('{');
                if (object.isEmpty()) {
                    out.append('}');
                } else {
                    frames.add(new Frame(object, baseDepth + frames.size()));
                }
            }
        }
        return out.length() <= cap;
    }

    /**
     * Appends at most one UTF-16 unit beyond the cap from scalar text.
     *
     * @param out the destination
     * @param text the scalar text
     * @param cap output cap
     */
    private static void appendCapped(@NotNull final StringBuilder out, @NotNull final String text, final int cap) {
        final long room = (long) cap - out.length() + 1;
        if (room <= 0) {
            return;
        }
        final int count = (int) Math.min(text.length(), room);
        out.append(text, 0, count);
    }

    /**
     * Appends two-space indentation without locale-sensitive formatting.
     *
     * @param out the destination
     * @param depth the non-negative nesting depth
     */
    private static void indent(@NotNull final StringBuilder out, final int depth) {
        out.append("  ".repeat(depth));
    }

    /**
     * Retains sequential print state for one non-empty array or object.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Frame {

        /**
         * Reference array storage, or {@code null}.
         */
        @Nullable
        private final List<JsonValue> arrayValues;

        /**
         * Primitive array storage, or {@code null}.
         */
        private final int @Nullable [] intValues;

        /**
         * Object member iterator, or {@code null}.
         */
        @Nullable
        private final Iterator<Map.Entry<String, JsonValue>> members;

        /**
         * Whether the frame represents an object.
         */
        private final boolean object;

        /**
         * Absolute indentation level of this container's opening bracket.
         */
        private final int depth;

        /**
         * Number of elements or members already emitted.
         */
        private int index;

        /**
         * Whether the last item was emitted directly rather than returned.
         */
        private boolean lastWasDirect;

        /**
         * Pending object entry selected while emitting its prefix.
         */
        @Nullable
        private Map.Entry<String, JsonValue> pendingEntry;

        /**
         * Creates a sequential frame for a non-empty array.
         *
         * @param array the array to print
         * @param depth the opening bracket's indentation depth
         */
        private Frame(@NotNull final JsonArray array, final int depth) {
            this.arrayValues = array.list();
            this.intValues = array.ints();
            this.members = null;
            this.object = false;
            this.depth = depth;
        }

        /**
         * Creates a sequential frame for a non-empty object.
         *
         * @param object the object to print
         * @param depth the opening brace's indentation depth
         */
        private Frame(@NotNull final JsonObject object, final int depth) {
            this.arrayValues = null;
            this.intValues = null;
            this.members = object.members().entrySet().iterator();
            this.object = true;
            this.depth = depth;
        }

        /**
         * Reports whether another child remains.
         *
         * @return {@code true} until every sequential child is emitted
         */
        private boolean hasNext() {
            if (this.members != null) {
                return this.members.hasNext();
            }
            final int size = this.arrayValues == null ? this.intValues.length : this.arrayValues.size();
            return this.index < size;
        }

        /**
         * Appends the comma, indentation and optional object name before one child.
         *
         * @param out the destination
         * @param pretty whether indentation is enabled
         * @param cap output cap applied while escaping an object name
         */
        private void appendPrefix(@NotNull final StringBuilder out, final boolean pretty, final int cap) {
            if (this.index > 0) {
                out.append(',');
            }
            if (pretty) {
                out.append('\n');
                indent(out, this.depth + 1);
            }
            if (this.object) {
                this.pendingEntry = this.members.next();
                JsonEscapes.appendQuoted(out, this.pendingEntry.getKey(), cap);
                out.append(pretty ? ": " : ":");
            }
        }

        /**
         * Emits a primitive integer directly or returns the selected reference child.
         *
         * @param out the destination for direct integer text
         * @param cap output cap
         * @return a reference child, or {@code null} after direct integer emission
         */
        @Nullable
        private JsonValue takeNext(@NotNull final StringBuilder out, final int cap) {
            this.lastWasDirect = false;
            if (this.object) {
                this.index++;
                final JsonValue result = this.pendingEntry.getValue();
                this.pendingEntry = null;
                return result;
            }
            if (this.intValues != null) {
                appendCapped(out, Integer.toString(this.intValues[this.index++]), cap);
                this.lastWasDirect = true;
                return null;
            }
            return this.arrayValues.get(this.index++);
        }

        /**
         * Reports whether {@link #takeNext(StringBuilder, int)} emitted a primitive child itself.
         *
         * @return {@code true} only for an int-backed array item
         */
        private boolean lastWasDirect() {
            return this.lastWasDirect;
        }

        /**
         * Appends the closing bracket with matching indentation.
         *
         * @param out the destination
         * @param pretty whether indentation is enabled
         */
        private void appendClose(@NotNull final StringBuilder out, final boolean pretty) {
            if (pretty) {
                out.append('\n');
                indent(out, this.depth);
            }
            out.append(this.object ? '}' : ']');
        }
    }
}
