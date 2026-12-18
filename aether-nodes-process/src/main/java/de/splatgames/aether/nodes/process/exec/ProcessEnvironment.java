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

package de.splatgames.aether.nodes.process.exec;

import de.splatgames.aether.nodes.process.internal.OsFamily;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.SortedMap;
import java.util.TreeMap;

/**
 * Describes how a child environment is derived at process start.
 *
 * <p>A base policy is followed by an ordered immutable edit list. The parent environment is read only by
 * {@link #resolve(Map)}, so a command can be reused while callers deliberately control which parent snapshot is used.
 * Names are case-sensitive on POSIX systems and case-insensitive on Windows. Resolved maps are newly allocated,
 * unmodifiable, and sorted according to the running platform. Values are never included in {@link #toString()}.
 * Instances are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Command#withEnvironment(ProcessEnvironment)
 */
public final class ProcessEnvironment {

    /**
     * Parent names copied by {@link #minimal()} on POSIX-like systems when present.
     */
    @NotNull
    public static final @Unmodifiable List<String> POSIX_MINIMAL_NAMES = List.of("HOME", "PATH", "TMPDIR");

    /**
     * Parent names copied by {@link #minimal()} on Windows when present.
     */
    @NotNull
    public static final @Unmodifiable List<String> WINDOWS_MINIMAL_NAMES =
            List.of("COMSPEC", "PATH", "PATHEXT", "SYSTEMROOT", "TEMP", "TMP");

    /**
     * Maximum bounded debug text length.
     */
    private static final int MAX_TO_STRING = 1_024;

    /**
     * Starting environment policy.
     */
    @NotNull
    private final Base base;

    /**
     * Ordered immutable edits applied after the base.
     */
    @NotNull
    private final List<Edit> edits;

    /**
     * Creates one immutable environment policy.
     *
     * @param base starting policy
     * @param edits ordered validated edits
     */
    private ProcessEnvironment(@NotNull final Base base, @NotNull final List<Edit> edits) {
        this.base = base;
        this.edits = List.copyOf(edits);
    }

    /**
     * Returns a policy that copies the complete parent environment.
     *
     * @return a new immutable policy without edits
     */
    @NotNull
    @Contract(pure = true)
    public static ProcessEnvironment inherit() {
        return new ProcessEnvironment(Base.INHERIT, List.of());
    }

    /**
     * Returns a policy that copies only common launch variables and fixes the child locale to {@code C}.
     *
     * <p>Present names from {@link #POSIX_MINIMAL_NAMES} or {@link #WINDOWS_MINIMAL_NAMES} are copied, then
     * {@code LC_ALL=C} and {@code LANG=C} are set. The locale keeps common tool diagnostics English with ASCII quotes.
     * A Java child under that locale decodes non-ASCII arguments and file names as replacement characters; on glibc,
     * use {@code minimal().with("LC_ALL", "C.UTF-8")} for Java children that need Unicode.
     *
     * <p>The JDK resolves the program with the parent's {@code PATH}; the child {@code PATH} controls only programs
     * that
     * the child starts itself.
     *
     * @return a new immutable minimal policy without edits
     */
    @NotNull
    @Contract(pure = true)
    public static ProcessEnvironment minimal() {
        return new ProcessEnvironment(Base.MINIMAL, List.of());
    }

    /**
     * Returns a policy that begins with no variables.
     *
     * @return a new immutable empty-base policy without edits
     */
    @NotNull
    @Contract(pure = true)
    public static ProcessEnvironment empty() {
        return new ProcessEnvironment(Base.EMPTY, List.of());
    }

    /**
     * Returns a copy that sets one variable after all earlier edits.
     *
     * <p>On Windows, setting a differently cased spelling replaces the prior entry and retains the spelling supplied to
     * this call.
     *
     * @param name the non-empty name without {@code =} or NUL
     * @param value the value without NUL
     * @return a new immutable policy
     * @throws NullPointerException if {@code name} or {@code value} is {@code null}
     * @throws IllegalArgumentException if the name or value violates the documented grammar
     */
    @NotNull
    @Contract(value = "_, _ -> new", pure = true)
    public ProcessEnvironment with(@NotNull final String name, @NotNull final String value) {
        validateName(name);
        validateValue(name, value);
        return this.append(new Edit(EditKind.SET, name, value));
    }

    /**
     * Returns a copy that removes one variable after all earlier edits.
     *
     * @param name the non-empty name without {@code =} or NUL
     * @return a new immutable policy
     * @throws NullPointerException if {@code name} is {@code null}
     * @throws IllegalArgumentException if {@code name} violates the documented grammar
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public ProcessEnvironment without(@NotNull final String name) {
        validateName(name);
        return this.append(new Edit(EditKind.REMOVE, name, null));
    }

    /**
     * Returns a copy that takes selected variables from the parent when they are present there.
     *
     * <p>Names are processed in argument order. An absent parent variable leaves the current value unchanged. A
     * zero-name
     * call still returns an equal independent value.
     *
     * @param names non-empty valid variable names to pass through
     * @return a new immutable policy
     * @throws NullPointerException if {@code names} or an element is {@code null}
     * @throws IllegalArgumentException if an element violates the documented name grammar
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public ProcessEnvironment passThrough(@NotNull final String @NotNull ... names) {
        Objects.requireNonNull(names, "names");
        final List<Edit> result = new ArrayList<>(this.edits.size() + names.length);
        result.addAll(this.edits);
        for (final String name : names) {
            validateName(Objects.requireNonNull(name, "names contains null"));
            result.add(new Edit(EditKind.PASS, name, null));
        }
        return new ProcessEnvironment(this.base, result);
    }

    /**
     * Resolves the policy against one parent snapshot using the running platform's name rules.
     *
     * @param parent the parent variable snapshot
     * @return a new unmodifiable sorted map
     * @throws NullPointerException if {@code parent}, a key, or a value is {@code null}
     */
    @NotNull
    public @Unmodifiable SortedMap<String, String> resolve(@NotNull final Map<String, String> parent) {
        return this.resolve(parent, OsFamily.current());
    }

    /**
     * Resolves with an explicit operating-system rule so both name models can be tested on one host.
     *
     * @param parent the parent variable snapshot
     * @param os operating-system name semantics
     * @return a new unmodifiable sorted map
     * @throws NullPointerException if an argument, parent key, or parent value is {@code null}
     */
    @NotNull
    @Unmodifiable
    SortedMap<String, String> resolve(@NotNull final Map<String, String> parent,
            @NotNull final OsFamily os) {
        Objects.requireNonNull(parent, "parent");
        Objects.requireNonNull(os, "os");
        final List<Map.Entry<String, String>> entries = checkedEntries(parent);
        final Comparator<String> comparator = os.isWindows()
                ? String.CASE_INSENSITIVE_ORDER
                : Comparator.naturalOrder();
        final TreeMap<String, String> result = new TreeMap<>(comparator);
        switch (this.base) {
            case INHERIT -> {
                for (final Map.Entry<String, String> entry : entries) {
                    putWithSpelling(result, entry.getKey(), entry.getValue());
                }
            }
            case MINIMAL -> {
                final List<String> names = os.isWindows() ? WINDOWS_MINIMAL_NAMES : POSIX_MINIMAL_NAMES;
                for (final String name : names) {
                    final Map.Entry<String, String> entry = find(entries, name, os);
                    if (entry != null) {
                        putWithSpelling(result, entry.getKey(), entry.getValue());
                    }
                }
                putWithSpelling(result, "LC_ALL", "C");
                putWithSpelling(result, "LANG", "C");
            }
            case EMPTY -> {
                // The edit list alone supplies variables.
            }
        }
        for (final Edit edit : this.edits) {
            switch (edit.kind()) {
                case SET -> putWithSpelling(result, edit.name(), Objects.requireNonNull(edit.value(), "edit value"));
                case REMOVE -> result.remove(edit.name());
                case PASS -> {
                    final Map.Entry<String, String> entry = find(entries, edit.name(), os);
                    if (entry != null) {
                        putWithSpelling(result, entry.getKey(), entry.getValue());
                    }
                }
            }
        }
        return Collections.unmodifiableSortedMap(result);
    }

    /**
     * Compares the base and every ordered edit, including set values.
     *
     * @param other the candidate value
     * @return {@code true} for equal policies
     */
    @Override
    public boolean equals(@Nullable final Object other) {
        return this == other || other instanceof ProcessEnvironment environment
                && this.base == environment.base
                && this.edits.equals(environment.edits);
    }

    /**
     * Computes a deterministic value hash without enum identity hashes.
     *
     * @return a hash of the base and ordered edits
     */
    @Override
    public int hashCode() {
        int hash = this.base.ordinal() + 1;
        for (final Edit edit : this.edits) {
            hash = 31 * hash + edit.kind().ordinal();
            hash = 31 * hash + edit.name().hashCode();
            hash = 31 * hash + Objects.hashCode(edit.value());
        }
        return hash;
    }

    /**
     * Returns a bounded description containing the base and edited names but no values.
     *
     * @return text of at most 1,024 UTF-16 units
     */
    @NotNull
    @Override
    public String toString() {
        final StringBuilder text = new StringBuilder("ProcessEnvironment[").append(this.base.label());
        for (final Edit edit : this.edits) {
            text.append(", ").append(edit.kind().label()).append(' ').append(edit.name());
            if (text.length() > MAX_TO_STRING - 4) {
                text.setLength(MAX_TO_STRING - 4);
                return text.append("...]").toString();
            }
        }
        return text.append(']').toString();
    }

    /**
     * Appends one edit to a copied list.
     *
     * @param edit validated edit
     * @return the new policy
     */
    @NotNull
    private ProcessEnvironment append(@NotNull final Edit edit) {
        final List<Edit> result = new ArrayList<>(this.edits.size() + 1);
        result.addAll(this.edits);
        result.add(edit);
        return new ProcessEnvironment(this.base, result);
    }

    /**
     * Copies and validates parent entries into deterministic natural key order.
     *
     * @param parent the supplied snapshot
     * @return checked entries
     * @throws NullPointerException if a key or value is {@code null}
     */
    @NotNull
    private static List<Map.Entry<String, String>> checkedEntries(@NotNull final Map<String, String> parent) {
        final List<Map.Entry<String, String>> entries = new ArrayList<>(parent.size());
        for (final Map.Entry<String, String> entry : parent.entrySet()) {
            final String name = Objects.requireNonNull(entry.getKey(), "parent contains null key");
            final String value = Objects.requireNonNull(entry.getValue(), "parent contains null value for " + name);
            entries.add(Map.entry(name, value));
        }
        entries.sort(Map.Entry.comparingByKey());
        return entries;
    }

    /**
     * Finds a parent entry under platform name semantics.
     *
     * @param entries checked deterministic parent entries
     * @param name requested name
     * @param os operating-system semantics
     * @return the first matching entry, or {@code null}
     */
    @Nullable
    private static Map.Entry<String, String> find(@NotNull final List<Map.Entry<String, String>> entries,
            @NotNull final String name,
            @NotNull final OsFamily os) {
        for (final Map.Entry<String, String> entry : entries) {
            final boolean matches = os.isWindows()
                    ? entry.getKey().equalsIgnoreCase(name)
                    : entry.getKey().equals(name);
            if (matches) {
                return entry;
            }
        }
        return null;
    }

    /**
     * Replaces an equal comparator key so the latest requested spelling becomes observable.
     *
     * @param result mutable resolved map
     * @param name exact spelling to retain
     * @param value value to store
     */
    private static void putWithSpelling(@NotNull final TreeMap<String, String> result,
            @NotNull final String name,
            @NotNull final String value) {
        result.remove(name);
        result.put(name, value);
    }

    /**
     * Validates the portable environment-name grammar.
     *
     * @param name candidate variable name
     * @throws NullPointerException if {@code name} is {@code null}
     * @throws IllegalArgumentException if the name is empty or contains {@code =} or NUL
     */
    private static void validateName(@NotNull final String name) {
        Objects.requireNonNull(name, "name");
        if (name.isEmpty() || name.indexOf('=') >= 0 || name.indexOf('\0') >= 0) {
            throw new IllegalArgumentException("invalid environment variable name: " + name);
        }
    }

    /**
     * Validates an environment value without including it in a failure message.
     *
     * @param name variable name used by an actionable error
     * @param value candidate variable value
     * @throws NullPointerException if {@code value} is {@code null}
     * @throws IllegalArgumentException if the value contains NUL
     */
    private static void validateValue(@NotNull final String name, @NotNull final String value) {
        Objects.requireNonNull(value, "value");
        if (value.indexOf('\0') >= 0) {
            throw new IllegalArgumentException("environment variable " + name + " contains NUL");
        }
    }

    /**
     * Names the source environment used before edits.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private enum Base {

        /**
         * Complete parent snapshot.
         */
        INHERIT("inherit"),

        /**
         * Platform launch subset plus fixed locale.
         */
        MINIMAL("minimal"),

        /**
         * No inherited entries.
         */
        EMPTY("empty");

        /**
         * Debug spelling.
         */
        @NotNull
        private final String label;

        /**
         * Creates one base policy.
         *
         * @param label lower-case debug spelling
         */
        Base(@NotNull final String label) {
            this.label = label;
        }

        /**
         * Returns the lower-case debug spelling.
         *
         * @return the stable label
         */
        @NotNull
        private String label() {
            return this.label;
        }
    }

    /**
     * Names one ordered environment edit operation.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private enum EditKind {

        /**
         * Sets one explicit value.
         */
        SET("set"),

        /**
         * Removes one current value.
         */
        REMOVE("remove"),

        /**
         * Copies one parent value when present.
         */
        PASS("pass");

        /**
         * Debug spelling.
         */
        @NotNull
        private final String label;

        /**
         * Creates one edit kind.
         *
         * @param label lower-case debug spelling
         */
        EditKind(@NotNull final String label) {
            this.label = label;
        }

        /**
         * Returns the lower-case debug spelling.
         *
         * @return the stable label
         */
        @NotNull
        private String label() {
            return this.label;
        }
    }

    /**
     * Stores one validated ordered edit.
     *
     * @param kind operation kind
     * @param name exact requested spelling
     * @param value set value, otherwise {@code null}
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Edit(@NotNull EditKind kind, @NotNull String name, @Nullable String value) {

        /**
         * Rejects absent mandatory components.
         *
         * @throws NullPointerException if {@code kind} or {@code name} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        private Edit {
            Objects.requireNonNull(kind, "kind");
            Objects.requireNonNull(name, "name");
        }
    }
}
