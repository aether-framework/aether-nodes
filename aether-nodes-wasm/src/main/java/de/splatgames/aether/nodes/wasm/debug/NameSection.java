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

package de.splatgames.aether.nodes.wasm.debug;

import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Represents the interpreted contents of one WebAssembly {@code name} custom section.
 *
 * <p>Absent map subsections appear as empty maps and an absent module-name subsection appears as {@code null}. Function
 * names use the complete function index space, including imports. Parameter and tag-parameter subsections are retained
 * only as raw custom-section bytes by the decoder and are not exposed here. Instances are immutable and thread-safe; a
 * {@link Builder} is confined to one thread and becomes unusable after {@link Builder#build()}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see NameMap
 * @see IndirectNameMap
 */
public final class NameSection {

    /**
     * Optional module display name.
     */
    @Nullable
    private final String moduleName;

    /**
     * Function index names.
     */
    @NotNull
    private final NameMap functionNames;

    /**
     * Function-local index names.
     */
    @NotNull
    private final IndirectNameMap localNames;

    /**
     * Structured-control label names.
     */
    @NotNull
    private final IndirectNameMap labelNames;

    /**
     * Type index names.
     */
    @NotNull
    private final NameMap typeNames;

    /**
     * Table index names.
     */
    @NotNull
    private final NameMap tableNames;

    /**
     * Memory index names.
     */
    @NotNull
    private final NameMap memoryNames;

    /**
     * Global index names.
     */
    @NotNull
    private final NameMap globalNames;

    /**
     * Element-segment index names.
     */
    @NotNull
    private final NameMap elementNames;

    /**
     * Data-segment index names.
     */
    @NotNull
    private final NameMap dataNames;

    /**
     * Structure-field names by type index.
     */
    @NotNull
    private final IndirectNameMap fieldNames;

    /**
     * Exception-tag index names.
     */
    @NotNull
    private final NameMap tagNames;

    /**
     * Freezes all builder state into one immutable section model.
     *
     * @param builder the consumed source builder
     */
    private NameSection(@NotNull final Builder builder) {
        this.moduleName = builder.moduleName;
        this.functionNames = builder.functionNames;
        this.localNames = builder.localNames;
        this.labelNames = builder.labelNames;
        this.typeNames = builder.typeNames;
        this.tableNames = builder.tableNames;
        this.memoryNames = builder.memoryNames;
        this.globalNames = builder.globalNames;
        this.elementNames = builder.elementNames;
        this.dataNames = builder.dataNames;
        this.fieldNames = builder.fieldNames;
        this.tagNames = builder.tagNames;
    }

    /**
     * Starts an empty name-section builder.
     *
     * @return a fresh builder with empty maps and no module name
     */
    @NotNull
    @Contract(value = "-> new", pure = true)
    public static Builder builder() {
        return new Builder();
    }

    /**
     * Returns the optional module display name.
     *
     * @return the decoded subsection-zero name, or {@code null} when absent
     */
    @Nullable
    @Contract(pure = true)
    public String moduleName() {
        return this.moduleName;
    }

    /**
     * Returns function names keyed by the complete function index space.
     *
     * @return function names keyed by the complete function index space
     */
    @NotNull
    @Contract(pure = true)
    public NameMap functionNames() {
        return this.functionNames;
    }

    /**
     * Returns local names keyed first by function and then by local index.
     *
     * @return local names keyed first by function and then by local index
     */
    @NotNull
    @Contract(pure = true)
    public IndirectNameMap localNames() {
        return this.localNames;
    }

    /**
     * Returns label names keyed first by function and then by label index.
     *
     * @return label names keyed first by function and then by label index
     */
    @NotNull
    @Contract(pure = true)
    public IndirectNameMap labelNames() {
        return this.labelNames;
    }

    /**
     * Returns names keyed by type index.
     *
     * @return names keyed by type index
     */
    @NotNull
    @Contract(pure = true)
    public NameMap typeNames() {
        return this.typeNames;
    }

    /**
     * Returns names keyed by table index.
     *
     * @return names keyed by table index
     */
    @NotNull
    @Contract(pure = true)
    public NameMap tableNames() {
        return this.tableNames;
    }

    /**
     * Returns names keyed by memory index.
     *
     * @return names keyed by memory index
     */
    @NotNull
    @Contract(pure = true)
    public NameMap memoryNames() {
        return this.memoryNames;
    }

    /**
     * Returns names keyed by global index.
     *
     * @return names keyed by global index
     */
    @NotNull
    @Contract(pure = true)
    public NameMap globalNames() {
        return this.globalNames;
    }

    /**
     * Returns names keyed by element-segment index.
     *
     * @return names keyed by element-segment index
     */
    @NotNull
    @Contract(pure = true)
    public NameMap elementNames() {
        return this.elementNames;
    }

    /**
     * Returns names keyed by data-segment index.
     *
     * @return names keyed by data-segment index
     */
    @NotNull
    @Contract(pure = true)
    public NameMap dataNames() {
        return this.dataNames;
    }

    /**
     * Returns field names keyed first by type and then by field index.
     *
     * @return field names keyed first by type and then by field index
     */
    @NotNull
    @Contract(pure = true)
    public IndirectNameMap fieldNames() {
        return this.fieldNames;
    }

    /**
     * Returns names keyed by exception-tag index.
     *
     * @return names keyed by exception-tag index
     */
    @NotNull
    @Contract(pure = true)
    public NameMap tagNames() {
        return this.tagNames;
    }

    /**
     * Compares the module name and every exposed subsection structurally.
     *
     * @param other the candidate value
     * @return {@code true} for a name section with equal contents
     */
    @Override
    public boolean equals(@Nullable final Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof NameSection section)) {
            return false;
        }
        return Objects.equals(this.moduleName, section.moduleName)
                && this.functionNames.equals(section.functionNames)
                && this.localNames.equals(section.localNames)
                && this.labelNames.equals(section.labelNames)
                && this.typeNames.equals(section.typeNames)
                && this.tableNames.equals(section.tableNames)
                && this.memoryNames.equals(section.memoryNames)
                && this.globalNames.equals(section.globalNames)
                && this.elementNames.equals(section.elementNames)
                && this.dataNames.equals(section.dataNames)
                && this.fieldNames.equals(section.fieldNames)
                && this.tagNames.equals(section.tagNames);
    }

    /**
     * Returns a deterministic hash over the module name and every subsection.
     *
     * @return the structural component hash
     */
    @Override
    public int hashCode() {
        int hash = Objects.hashCode(this.moduleName);
        hash = 31 * hash + this.functionNames.hashCode();
        hash = 31 * hash + this.localNames.hashCode();
        hash = 31 * hash + this.labelNames.hashCode();
        hash = 31 * hash + this.typeNames.hashCode();
        hash = 31 * hash + this.tableNames.hashCode();
        hash = 31 * hash + this.memoryNames.hashCode();
        hash = 31 * hash + this.globalNames.hashCode();
        hash = 31 * hash + this.elementNames.hashCode();
        hash = 31 * hash + this.dataNames.hashCode();
        hash = 31 * hash + this.fieldNames.hashCode();
        return 31 * hash + this.tagNames.hashCode();
    }

    /**
     * Returns the optional module name and subsection sizes without dumping names.
     *
     * @return a bounded summary of all exposed subsection counts
     */
    @NotNull
    @Override
    public String toString() {
        final StringBuilder result = new StringBuilder("NameSection[moduleName=");
        NameMap.appendLimited(result, String.valueOf(this.moduleName), 80);
        result.append(", functions=").append(this.functionNames.size())
                .append(", locals=").append(this.localNames.size())
                .append(", labels=").append(this.labelNames.size())
                .append(", types=").append(this.typeNames.size())
                .append(", tables=").append(this.tableNames.size())
                .append(", memories=").append(this.memoryNames.size())
                .append(", globals=").append(this.globalNames.size())
                .append(", elements=").append(this.elementNames.size())
                .append(", data=").append(this.dataNames.size())
                .append(", fields=").append(this.fieldNames.size())
                .append(", tags=").append(this.tagNames.size()).append(']');
        return result.toString();
    }

    /**
     * Collects optional name-section subsections before freezing them.
     *
     * <p>Each setter replaces the previous value. The builder is confined to one thread and can be consumed exactly
     * once.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     * @see NameSection#builder()
     */
    public static final class Builder {

        /**
         * Optional module name.
         */
        @Nullable
        private String moduleName;

        /**
         * Function names, empty by default.
         */
        @NotNull
        private NameMap functionNames = NameMap.empty();

        /**
         * Local names, empty by default.
         */
        @NotNull
        private IndirectNameMap localNames = IndirectNameMap.empty();

        /**
         * Label names, empty by default.
         */
        @NotNull
        private IndirectNameMap labelNames = IndirectNameMap.empty();

        /**
         * Type names, empty by default.
         */
        @NotNull
        private NameMap typeNames = NameMap.empty();

        /**
         * Table names, empty by default.
         */
        @NotNull
        private NameMap tableNames = NameMap.empty();

        /**
         * Memory names, empty by default.
         */
        @NotNull
        private NameMap memoryNames = NameMap.empty();

        /**
         * Global names, empty by default.
         */
        @NotNull
        private NameMap globalNames = NameMap.empty();

        /**
         * Element names, empty by default.
         */
        @NotNull
        private NameMap elementNames = NameMap.empty();

        /**
         * Data names, empty by default.
         */
        @NotNull
        private NameMap dataNames = NameMap.empty();

        /**
         * Field names, empty by default.
         */
        @NotNull
        private IndirectNameMap fieldNames = IndirectNameMap.empty();

        /**
         * Tag names, empty by default.
         */
        @NotNull
        private NameMap tagNames = NameMap.empty();

        /**
         * Whether the builder has been consumed.
         */
        private boolean built;

        /**
         * Creates a builder with all subsections absent.
         */
        private Builder() {
        }

        /**
         * Replaces the module display name.
         *
         * @param name the exact non-null module name
         * @return this builder
         * @throws NullPointerException if {@code name} is {@code null}
         * @throws IllegalStateException if the builder was already consumed
         */
        @NotNull
        @Contract("_ -> this")
        public Builder moduleName(@NotNull final String name) {
            checkOpen();
            this.moduleName = Objects.requireNonNull(name, "name");
            return this;
        }

        /**
         * Replaces the function-name map.
         *
         * @param names the replacement map
         * @return this builder
         * @throws NullPointerException if {@code names} is {@code null}
         * @throws IllegalStateException if the builder was already consumed
         */
        @NotNull
        @Contract("_ -> this")
        public Builder functionNames(@NotNull final NameMap names) {
            checkOpen();
            this.functionNames = Objects.requireNonNull(names, "names");
            return this;
        }

        /**
         * Replaces the local-name map.
         *
         * @param names the replacement map
         * @return this builder
         * @throws NullPointerException if {@code names} is {@code null}
         * @throws IllegalStateException if the builder was already consumed
         */
        @NotNull
        @Contract("_ -> this")
        public Builder localNames(@NotNull final IndirectNameMap names) {
            checkOpen();
            this.localNames = Objects.requireNonNull(names, "names");
            return this;
        }

        /**
         * Replaces the label-name map.
         *
         * @param names the replacement map
         * @return this builder
         * @throws NullPointerException if {@code names} is {@code null}
         * @throws IllegalStateException if the builder was already consumed
         */
        @NotNull
        @Contract("_ -> this")
        public Builder labelNames(@NotNull final IndirectNameMap names) {
            checkOpen();
            this.labelNames = Objects.requireNonNull(names, "names");
            return this;
        }

        /**
         * Replaces the type-name map.
         *
         * @param names the replacement map
         * @return this builder
         * @throws NullPointerException if {@code names} is {@code null}
         * @throws IllegalStateException if the builder was already consumed
         */
        @NotNull
        @Contract("_ -> this")
        public Builder typeNames(@NotNull final NameMap names) {
            checkOpen();
            this.typeNames = Objects.requireNonNull(names, "names");
            return this;
        }

        /**
         * Replaces the table-name map.
         *
         * @param names the replacement map
         * @return this builder
         * @throws NullPointerException if {@code names} is {@code null}
         * @throws IllegalStateException if the builder was already consumed
         */
        @NotNull
        @Contract("_ -> this")
        public Builder tableNames(@NotNull final NameMap names) {
            checkOpen();
            this.tableNames = Objects.requireNonNull(names, "names");
            return this;
        }

        /**
         * Replaces the memory-name map.
         *
         * @param names the replacement map
         * @return this builder
         * @throws NullPointerException if {@code names} is {@code null}
         * @throws IllegalStateException if the builder was already consumed
         */
        @NotNull
        @Contract("_ -> this")
        public Builder memoryNames(@NotNull final NameMap names) {
            checkOpen();
            this.memoryNames = Objects.requireNonNull(names, "names");
            return this;
        }

        /**
         * Replaces the global-name map.
         *
         * @param names the replacement map
         * @return this builder
         * @throws NullPointerException if {@code names} is {@code null}
         * @throws IllegalStateException if the builder was already consumed
         */
        @NotNull
        @Contract("_ -> this")
        public Builder globalNames(@NotNull final NameMap names) {
            checkOpen();
            this.globalNames = Objects.requireNonNull(names, "names");
            return this;
        }

        /**
         * Replaces the element-name map.
         *
         * @param names the replacement map
         * @return this builder
         * @throws NullPointerException if {@code names} is {@code null}
         * @throws IllegalStateException if the builder was already consumed
         */
        @NotNull
        @Contract("_ -> this")
        public Builder elementNames(@NotNull final NameMap names) {
            checkOpen();
            this.elementNames = Objects.requireNonNull(names, "names");
            return this;
        }

        /**
         * Replaces the data-name map.
         *
         * @param names the replacement map
         * @return this builder
         * @throws NullPointerException if {@code names} is {@code null}
         * @throws IllegalStateException if the builder was already consumed
         */
        @NotNull
        @Contract("_ -> this")
        public Builder dataNames(@NotNull final NameMap names) {
            checkOpen();
            this.dataNames = Objects.requireNonNull(names, "names");
            return this;
        }

        /**
         * Replaces the field-name map.
         *
         * @param names the replacement map
         * @return this builder
         * @throws NullPointerException if {@code names} is {@code null}
         * @throws IllegalStateException if the builder was already consumed
         */
        @NotNull
        @Contract("_ -> this")
        public Builder fieldNames(@NotNull final IndirectNameMap names) {
            checkOpen();
            this.fieldNames = Objects.requireNonNull(names, "names");
            return this;
        }

        /**
         * Replaces the tag-name map.
         *
         * @param names the replacement map
         * @return this builder
         * @throws NullPointerException if {@code names} is {@code null}
         * @throws IllegalStateException if the builder was already consumed
         */
        @NotNull
        @Contract("_ -> this")
        public Builder tagNames(@NotNull final NameMap names) {
            checkOpen();
            this.tagNames = Objects.requireNonNull(names, "names");
            return this;
        }

        /**
         * Consumes the builder and freezes its current values.
         *
         * @return a new immutable name section
         * @throws IllegalStateException if the builder was already consumed
         */
        @NotNull
        @Contract("-> new")
        public NameSection build() {
            checkOpen();
            this.built = true;
            return new NameSection(this);
        }

        /**
         * Rejects operations after the terminal build call.
         *
         * @throws IllegalStateException if this builder is consumed
         */
        private void checkOpen() {
            if (this.built) {
                throw new IllegalStateException("name section builder was already built");
            }
        }
    }
}
