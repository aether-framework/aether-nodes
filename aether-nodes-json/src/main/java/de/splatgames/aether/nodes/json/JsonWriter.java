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

import de.splatgames.aether.nodes.json.internal.ContainerStack;
import de.splatgames.aether.nodes.json.internal.JsonEscapes;
import de.splatgames.aether.nodes.json.internal.NameSet;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Streams one JSON document into an in-memory string.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=streamWriter :
 * return JsonWriter.compact()
 *         .beginObject()
 *         .name("method").value("textDocument/didOpen")
 *         .name("params").beginObject()
 *         .name("version").value(1)
 *         .endObject()
 *         .endObject()
 *         .toJson();
 * }
 * <!-- @formatter:on -->
 *
 * <h2>State contract</h2>
 * One top-level value is accepted. Arrays accept values; objects alternate {@link #name(String)} and values. Closing
 * methods must match the innermost container, and every object name must receive a value. Duplicate names in one object
 * are rejected before output, so the default reader always accepts documents produced by the writer.
 *
 * <h2>Layout</h2>
 * {@link #compact()} emits no insignificant whitespace. {@link #pretty()} uses two spaces per level, line feeds, a
 * space
 * after each name colon, and no trailing line feed; empty containers remain inline. String output escapes controls and
 * unpaired surrogates but leaves solidus, U+007F, U+2028, U+2029, and valid surrogate pairs raw.
 *
 * <h2>Lifecycle, performance and thread safety</h2>
 * The writer is mutable, single-use, and confined to one thread. {@link #toJson()} and {@link #toUtf8()} become
 * available
 * only after a complete document. Model writing is iterative and linear in output size; no cancellation overload is
 * needed because it walks a model already held by the caller. Depth and output are memory-bound, and an allocation
 * beyond
 * the JDK string builder's capacity may raise {@link OutOfMemoryError}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Json#write(JsonValue)
 */
public final class JsonWriter {

    /**
     * Output text accumulated in compact string-builder storage.
     */
    @NotNull
    private final StringBuilder out = new StringBuilder();

    /**
     * Open object/array kinds at each nesting level.
     */
    @NotNull
    private final ContainerStack containers = new ContainerStack();

    /**
     * Number of completed values or members per open container.
     */
    @NotNull
    private final List<Integer> counts = new ArrayList<>();

    /**
     * Reusable duplicate-name sets indexed by nesting level.
     */
    @NotNull
    private final List<NameSet> names = new ArrayList<>();

    /**
     * Whether pretty two-space layout is enabled.
     */
    private final boolean pretty;

    /**
     * Whether a top-level value has started.
     */
    private boolean rootWritten;

    /**
     * Whether the innermost object has a name awaiting a value.
     */
    private boolean namePending;

    /**
     * Creates one empty writer with a fixed layout mode.
     *
     * @param pretty whether to emit indented layout
     */
    private JsonWriter(final boolean pretty) {
        this.pretty = pretty;
    }

    /**
     * Creates a writer that emits no insignificant whitespace.
     *
     * @return a new empty compact writer
     */
    @NotNull
    @Contract(value = "-> new", pure = true)
    public static JsonWriter compact() {
        return new JsonWriter(false);
    }

    /**
     * Creates a writer using line feeds and two-space indentation.
     *
     * @return a new empty pretty writer
     */
    @NotNull
    @Contract(value = "-> new", pure = true)
    public static JsonWriter pretty() {
        return new JsonWriter(true);
    }

    /**
     * Starts an object value.
     *
     * @return this writer
     * @throws IllegalStateException if the current position does not accept a value or the document is complete
     */
    @NotNull
    @Contract(value = "-> this", mutates = "this")
    public JsonWriter beginObject() {
        this.beforeValue();
        this.out.append('{');
        this.push(ContainerStack.OBJECT);
        return this;
    }

    /**
     * Closes the innermost object.
     *
     * @return this writer
     * @throws IllegalStateException if no object is open or a member name still needs a value
     */
    @NotNull
    @Contract(value = "-> this", mutates = "this")
    public JsonWriter endObject() {
        if (this.containers.peek() != ContainerStack.OBJECT) {
            throw new IllegalStateException(this.containers.peek() == ContainerStack.ARRAY
                    ? "endObject() does not match the open array"
                    : "endObject() requires an open object");
        }
        if (this.namePending) {
            throw new IllegalStateException("a value is required after the current object member name");
        }
        final int depth = this.containers.depth();
        if (this.pretty && this.countAt(depth) > 0) {
            this.out.append('\n');
            this.indent(depth - 1);
        }
        this.out.append('}');
        this.names.get(depth - 1).clear();
        this.pop();
        return this;
    }

    /**
     * Starts an array value.
     *
     * @return this writer
     * @throws IllegalStateException if the current position does not accept a value or the document is complete
     */
    @NotNull
    @Contract(value = "-> this", mutates = "this")
    public JsonWriter beginArray() {
        this.beforeValue();
        this.out.append('[');
        this.push(ContainerStack.ARRAY);
        return this;
    }

    /**
     * Closes the innermost array.
     *
     * @return this writer
     * @throws IllegalStateException if no array is open
     */
    @NotNull
    @Contract(value = "-> this", mutates = "this")
    public JsonWriter endArray() {
        if (this.containers.peek() != ContainerStack.ARRAY) {
            throw new IllegalStateException(this.containers.peek() == ContainerStack.OBJECT
                    ? "endArray() does not match the open object"
                    : "endArray() requires an open array");
        }
        final int depth = this.containers.depth();
        if (this.pretty && this.countAt(depth) > 0) {
            this.out.append('\n');
            this.indent(depth - 1);
        }
        this.out.append(']');
        this.pop();
        return this;
    }

    /**
     * Writes a unique member name in the innermost object.
     *
     * @param name the exact decoded member name
     * @return this writer, ready for the member value
     * @throws NullPointerException if {@code name} is {@code null}
     * @throws IllegalArgumentException if the name already occurred in the current object
     * @throws IllegalStateException if not inside an object or another name still awaits a value
     */
    @NotNull
    @Contract(value = "_ -> this", mutates = "this")
    public JsonWriter name(@NotNull final String name) {
        Objects.requireNonNull(name, "name");
        if (this.containers.peek() != ContainerStack.OBJECT) {
            throw new IllegalStateException("name(...) requires an open object");
        }
        if (this.namePending) {
            throw new IllegalStateException("a value is required before the next object member name");
        }
        final int depth = this.containers.depth();
        if (!this.names.get(depth - 1).add(name)) {
            throw new IllegalArgumentException("duplicate member name " + JsonEscapes.display(name));
        }
        if (this.countAt(depth) > 0) {
            this.out.append(',');
        }
        if (this.pretty) {
            this.out.append('\n');
            this.indent(depth);
        }
        JsonEscapes.appendQuoted(this.out, name);
        this.out.append(this.pretty ? ": " : ":");
        this.namePending = true;
        return this;
    }

    /**
     * Writes one JSON string value.
     *
     * @param value the exact UTF-16 string content
     * @return this writer
     * @throws NullPointerException if {@code value} is {@code null}
     * @throws IllegalStateException if the current position does not accept a value
     */
    @NotNull
    @Contract(value = "_ -> this", mutates = "this")
    public JsonWriter value(@NotNull final String value) {
        Objects.requireNonNull(value, "value");
        this.beforeValue();
        JsonEscapes.appendQuoted(this.out, value);
        return this;
    }

    /**
     * Writes one exact signed integer value.
     *
     * @param value the signed long value
     * @return this writer
     * @throws IllegalStateException if the current position does not accept a value
     */
    @NotNull
    @Contract(value = "_ -> this", mutates = "this")
    public JsonWriter value(final long value) {
        this.beforeValue();
        this.out.append(value);
        return this;
    }

    /**
     * Writes one finite binary floating-point value using the JDK's JSON-valid decimal text.
     *
     * @param value the finite double value
     * @return this writer
     * @throws IllegalArgumentException if {@code value} is NaN or infinite
     * @throws IllegalStateException if the current position does not accept a value
     */
    @NotNull
    @Contract(value = "_ -> this", mutates = "this")
    public JsonWriter value(final double value) {
        if (!Double.isFinite(value)) {
            throw new IllegalArgumentException("JSON numbers cannot be NaN or infinite: " + value);
        }
        this.beforeValue();
        this.out.append(value);
        return this;
    }

    /**
     * Writes one JSON boolean literal.
     *
     * @param value the primitive boolean value
     * @return this writer
     * @throws IllegalStateException if the current position does not accept a value
     */
    @NotNull
    @Contract(value = "_ -> this", mutates = "this")
    public JsonWriter value(final boolean value) {
        this.beforeValue();
        this.out.append(value);
        return this;
    }

    /**
     * Writes the JSON null literal.
     *
     * @return this writer
     * @throws IllegalStateException if the current position does not accept a value
     */
    @NotNull
    @Contract(value = "-> this", mutates = "this")
    public JsonWriter nullValue() {
        this.beforeValue();
        this.out.append("null");
        return this;
    }

    /**
     * Writes a complete immutable JSON model iteratively at the current position.
     *
     * @param value the model value to serialize
     * @return this writer
     * @throws NullPointerException if {@code value} is {@code null}
     * @throws IllegalStateException if the current position does not accept a value
     */
    @NotNull
    @Contract(value = "_ -> this", mutates = "this")
    public JsonWriter value(@NotNull final JsonValue value) {
        Objects.requireNonNull(value, "value");
        this.beforeValue();
        JsonPrinter.print(value, this.out, this.pretty, this.containers.depth(), Integer.MAX_VALUE);
        return this;
    }

    /**
     * Writes a selected primitive-int range as one array value without boxing.
     *
     * @param values the primitive source array
     * @param from the inclusive first index
     * @param to the exclusive last index
     * @return this writer
     * @throws NullPointerException if {@code values} is {@code null}
     * @throws IndexOutOfBoundsException if {@code from..to} is not a valid array range
     * @throws IllegalStateException if the current position does not accept a value
     */
    @NotNull
    @Contract(value = "_, _, _ -> this", mutates = "this")
    public JsonWriter ints(@NotNull final int @NotNull [] values, final int from, final int to) {
        Objects.requireNonNull(values, "values");
        Objects.checkFromToIndex(from, to, values.length);
        this.beforeValue();
        this.out.append('[');
        for (int index = from; index < to; index++) {
            if (index > from) {
                this.out.append(',');
            }
            if (this.pretty) {
                this.out.append('\n');
                this.indent(this.containers.depth() + 1);
            }
            this.out.append(values[index]);
        }
        if (this.pretty && from < to) {
            this.out.append('\n');
            this.indent(this.containers.depth());
        }
        this.out.append(']');
        return this;
    }

    /**
     * Reports whether exactly one top-level value has been completely written.
     *
     * @return {@code true} when no container or member value remains open
     */
    @Contract(pure = true)
    public boolean isComplete() {
        return this.rootWritten && this.containers.depth() == 0 && !this.namePending;
    }

    /**
     * Returns the complete document text.
     *
     * @return the accumulated compact or pretty JSON
     * @throws IllegalStateException if no value was written or a container remains open
     */
    @NotNull
    public String toJson() {
        if (!this.isComplete()) {
            throw new IllegalStateException("the JSON document is incomplete");
        }
        return this.out.toString();
    }

    /**
     * Returns the complete document encoded as strict UTF-8.
     *
     * @return a newly allocated exact UTF-8 byte sequence
     * @throws IllegalStateException if no value was written or a container remains open
     */
    public byte @NotNull [] toUtf8() {
        return this.toJson().getBytes(StandardCharsets.UTF_8);
    }

    /**
     * Returns a bounded writer-state description rather than the document text.
     *
     * @return layout mode, open depth and current UTF-16 output length
     */
    @NotNull
    @Override
    public String toString() {
        return "JsonWriter[" + (this.pretty ? "pretty" : "compact") + ", depth=" + this.containers.depth() + ", "
                + this.out.length() + " chars]";
    }

    /**
     * Validates and formats the position before one complete value starts.
     *
     * @throws IllegalStateException if the current grammar position does not accept a value
     */
    private void beforeValue() {
        final byte container = this.containers.peek();
        if (container == 0) {
            if (this.rootWritten) {
                throw new IllegalStateException("the document is already complete");
            }
            this.rootWritten = true;
            return;
        }
        final int depth = this.containers.depth();
        if (container == ContainerStack.OBJECT) {
            if (!this.namePending) {
                throw new IllegalStateException("name(...) is required before a value inside an object");
            }
            this.namePending = false;
            this.setCount(depth, this.countAt(depth) + 1);
            return;
        }
        final int count = this.countAt(depth);
        if (count > 0) {
            this.out.append(',');
        }
        if (this.pretty) {
            this.out.append('\n');
            this.indent(depth);
        }
        this.setCount(depth, count + 1);
    }

    /**
     * Pushes one fresh container frame and clears any reused object-name set.
     *
     * @param kind {@link ContainerStack#OBJECT} or {@link ContainerStack#ARRAY}
     */
    private void push(final byte kind) {
        this.containers.push(kind);
        final int index = this.containers.depth() - 1;
        if (index == this.counts.size()) {
            this.counts.add(0);
            this.names.add(new NameSet());
        } else {
            this.counts.set(index, 0);
            this.names.get(index).clear();
        }
    }

    /**
     * Removes the innermost container and its count.
     */
    private void pop() {
        this.containers.pop();
    }

    /**
     * Returns a count by one-based container depth.
     *
     * @param depth the active one-based depth
     * @return the number of completed children
     */
    private int countAt(final int depth) {
        return this.counts.get(depth - 1);
    }

    /**
     * Updates a count by one-based container depth.
     *
     * @param depth the active one-based depth
     * @param value the new non-negative count
     */
    private void setCount(final int depth, final int value) {
        this.counts.set(depth - 1, value);
    }

    /**
     * Appends two spaces per indentation level.
     *
     * @param depth the non-negative indentation depth
     */
    private void indent(final int depth) {
        this.out.append("  ".repeat(depth));
    }
}
