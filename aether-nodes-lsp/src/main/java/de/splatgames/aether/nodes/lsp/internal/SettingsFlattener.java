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
package de.splatgames.aether.nodes.lsp.internal;

import de.splatgames.aether.nodes.ide.IdeSettings;
import de.splatgames.aether.nodes.json.Json;
import de.splatgames.aether.nodes.json.JsonArray;
import de.splatgames.aether.nodes.json.JsonBoolean;
import de.splatgames.aether.nodes.json.JsonNull;
import de.splatgames.aether.nodes.json.JsonNumber;
import de.splatgames.aether.nodes.json.JsonObject;
import de.splatgames.aether.nodes.json.JsonString;
import de.splatgames.aether.nodes.json.JsonValue;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Flattens pushed JSON configuration into dotted IDE settings without recursive traversal.
 *
 * <p>Objects are traversed depth first in member order. Scalars become strings, arrays retain compact JSON spelling,
 * nulls and empty objects add nothing, and invalid dotted keys drop their complete subtrees. A later document-order
 * value wins a key collision while the flattening budget remains available. A key longer than
 * {@value #MAX_KEY_LENGTH} UTF-16 units drops its subtree. The retained keys consume at most
 * {@value #MAX_TOTAL_KEY_LENGTH} UTF-16 units in member order, so a configuration notification cannot amplify a
 * shared prefix into unbounded key storage. The walk is linear in the caller-held JSON model plus the bounded retained
 * keys and needs no cancellation point.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class SettingsFlattener {

    /**
     * Maximum UTF-16 length of one retained dotted key.
     */
    private static final int MAX_KEY_LENGTH = 65_536;

    /**
     * Maximum combined UTF-16 length of retained dotted keys.
     */
    private static final int MAX_TOTAL_KEY_LENGTH = 1_048_576;

    /**
     * Prevents construction of a static utility class.
     */
    private SettingsFlattener() {
        throw new AssertionError("no instances");
    }

    /**
     * Flattens a pushed settings object.
     *
     * @param settings settings value; Java null, JSON null and non-objects mean empty settings
     * @return immutable settings in natural key order
     */
    @NotNull
    public static IdeSettings flatten(@Nullable final JsonValue settings) {
        if (!(settings instanceof JsonObject object)) {
            return IdeSettings.empty();
        }
        final Map<String, String> values = new LinkedHashMap<>();
        final ArrayDeque<Entry> pending = new ArrayDeque<>();
        final KeyBudget budget = new KeyBudget(MAX_TOTAL_KEY_LENGTH);
        pushMembers(pending, null, object);
        while (!pending.isEmpty()) {
            final Entry entry = pending.pop();
            if (!validSegment(entry.name()) || !fitsKeyLength(entry.parent(), entry.name())) {
                continue;
            }
            final KeyPath path = KeyPath.child(entry.parent(), entry.name());
            if (entry.value() instanceof JsonObject child) {
                pushMembers(pending, path, child);
                continue;
            }
            final String value = scalar(entry.value());
            if (value != null && budget.reserve(path.length())) {
                values.put(path.text(), value);
            }
        }
        return values.isEmpty() ? IdeSettings.empty() : IdeSettings.of(values);
    }

    /**
     * Pushes object members in reverse order so a stack visits them in wire order.
     *
     * @param pending traversal stack
     * @param parent path of the object, or {@code null} for the root
     * @param object object whose members are pushed
     */
    private static void pushMembers(@NotNull final ArrayDeque<Entry> pending,
                                    @Nullable final KeyPath parent,
                                    @NotNull final JsonObject object) {
        final List<Map.Entry<String, JsonValue>> members = new ArrayList<>(object.members().entrySet());
        for (int index = members.size() - 1; index >= 0; index--) {
            final Map.Entry<String, JsonValue> member = members.get(index);
            pending.push(new Entry(parent, member.getKey(), member.getValue()));
        }
    }

    /**
     * Checks whether appending a segment can stay inside the per-key limit without constructing the full key.
     *
     * @param parent parent path, or {@code null} for the root
     * @param name member name to append
     * @return whether the resulting dotted key has at most {@value #MAX_KEY_LENGTH} UTF-16 units
     */
    private static boolean fitsKeyLength(@Nullable final KeyPath parent, @NotNull final String name) {
        if (parent == null) {
            return name.length() <= MAX_KEY_LENGTH;
        }
        return name.length() <= MAX_KEY_LENGTH - parent.length() - 1;
    }

    /**
     * Converts a non-object JSON value into one pushed-setting string.
     *
     * @param value value to convert
     * @return setting text, or {@code null} for JSON null
     */
    @Nullable
    private static String scalar(@NotNull final JsonValue value) {
        return switch (value) {
            case JsonString string -> string.value();
            case JsonNumber number -> number.lexeme();
            case JsonBoolean bool -> Boolean.toString(bool.value());
            case JsonArray array -> Json.write(array);
            case JsonNull ignored -> null;
            case JsonObject ignored -> throw new AssertionError("objects are traversed before scalar conversion");
        };
    }

    /**
     * Checks one dotted-key segment against the public IDE grammar.
     *
     * @param segment member name to validate
     * @return whether the segment is non-empty and has no empty dotted portion
     */
    private static boolean validSegment(@NotNull final String segment) {
        return !segment.isEmpty() && !segment.startsWith(".") && !segment.endsWith(".")
                && !segment.contains("..");
    }

    /**
     * Holds one explicit traversal frame without duplicating its inherited key prefix.
     *
     * @param parent path of the containing object, or {@code null} at the root
     * @param name member name at this frame
     * @param value value at the member
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Entry(@Nullable KeyPath parent, @NotNull String name, @NotNull JsonValue value) {
    }

    /**
     * Represents a dotted key as a persistent path until a scalar needs its complete spelling.
     *
     * @param parent preceding dotted segments, or {@code null} at the root
     * @param segment final segment of this path
     * @param length UTF-16 length of the complete dotted spelling
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record KeyPath(@Nullable KeyPath parent, @NotNull String segment, int length) {

        /**
         * Appends one member name to a parent path.
         *
         * @param parent parent path, or {@code null} for the root
         * @param segment member name to append
         * @return an unrendered path for the member
         */
        @NotNull
        private static KeyPath child(@Nullable final KeyPath parent, @NotNull final String segment) {
            final int parentLength = parent == null ? 0 : parent.length();
            final int separatorLength = parent == null ? 0 : 1;
            return new KeyPath(parent, segment, parentLength + separatorLength + segment.length());
        }

        /**
         * Renders the path once a scalar is retained.
         *
         * @return dotted key spelling with exactly {@link #length()} UTF-16 units
         */
        @NotNull
        private String text() {
            final ArrayDeque<String> segments = new ArrayDeque<>();
            for (@Nullable KeyPath current = this; current != null; current = current.parent()) {
                segments.push(current.segment());
            }
            final StringBuilder result = new StringBuilder(this.length);
            while (!segments.isEmpty()) {
                if (!result.isEmpty()) {
                    result.append('.');
                }
                result.append(segments.pop());
            }
            return result.toString();
        }
    }

    /**
     * Allocates the bounded combined capacity of retained keys.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class KeyBudget {

        /**
         * Remaining UTF-16 capacity for retained keys.
         */
        private int remaining;

        /**
         * Creates a key-capacity allocator.
         *
         * @param remaining initial capacity in UTF-16 units
         */
        private KeyBudget(final int remaining) {
            this.remaining = remaining;
        }

        /**
         * Reserves one complete key when its storage fits in the remaining bounded capacity.
         *
         * @param length UTF-16 length of the candidate key
         * @return whether the reservation succeeded
         */
        private boolean reserve(final int length) {
            if (length > this.remaining) {
                return false;
            }
            this.remaining -= length;
            return true;
        }
    }
}
