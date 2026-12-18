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

package de.splatgames.aether.nodes.kit.config.schema;

import com.code_intelligence.jazzer.junit.FuzzTest;
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.kit.config.ConfigPath;
import de.splatgames.aether.nodes.kit.config.Layer;
import de.splatgames.aether.nodes.kit.config.LayeredConfig;
import de.splatgames.aether.nodes.kit.config.ResolvedConfig;
import de.splatgames.aether.nodes.kit.config.value.BooleanValue;
import de.splatgames.aether.nodes.kit.config.value.ConfigValue;
import de.splatgames.aether.nodes.kit.config.value.FloatValue;
import de.splatgames.aether.nodes.kit.config.value.IntegerValue;
import de.splatgames.aether.nodes.kit.config.value.ListValue;
import de.splatgames.aether.nodes.kit.config.value.NullValue;
import de.splatgames.aether.nodes.kit.config.value.StringValue;
import de.splatgames.aether.nodes.kit.config.value.TableValue;
import de.splatgames.aether.nodes.kit.config.value.UnknownValue;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Fuzzes bounded raw-byte configuration decoding and deterministic exhaustive and partial schema validation.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ConfigSchemaFuzzTest {

    /**
     * Layer used by fuzz-decoded definitions.
     */
    @NotNull
    private static final Layer USER = Layer.of("fuzz", 10);

    /**
     * Stable schema spanning every built-in family and additional-key tables.
     */
    @NotNull
    private static final ConfigSchema SCHEMA = schema();

    /**
     * Allowed validation diagnostic identifiers.
     */
    @NotNull
    private static final Set<String> SCHEMA_CODES = Set.of(
            "AN1040", "AN1041", "AN1042", "AN1043",
            "AN1044", "AN1045", "AN1046", "AN1047");

    @FuzzTest
    void validatesArbitraryConfigurations(@NotNull final byte[] input) {
        verify(decode(input));
    }

    @Test
    @DisplayName("corpus recipes reach empty unknown mismatch and nested list-table shapes")
    void seedRecipesReachExpectedShapes() throws IOException {
        final ResolvedConfig empty = decode(seed("empty"));
        final ResolvedConfig unknown = decode(seed("unknown-key"));
        final ResolvedConfig mismatch = decode(seed("type-mismatch"));
        final ResolvedConfig nested = decode(seed("nested-list-table"));

        assertAll(
                () -> assertThat(empty.entries()).isEmpty(),
                () -> assertThat(unknown.find(ConfigPath.of("unknown0"))).isNotNull(),
                () -> assertThat(SCHEMA.validate(mismatch).diagnostics().codeIds()).containsExactly("AN1042"),
                () -> assertThat(nested.value(ConfigPath.of("values"))).isInstanceOf(ListValue.class),
                () -> assertThat(((ListValue) nested.value(ConfigPath.of("values"))).elements().getFirst().value())
                        .isInstanceOf(TableValue.class));
        verify(empty);
        verify(unknown);
        verify(mismatch);
        verify(nested);
    }

    /**
     * Runs both modes twice and checks repeatability, classification, codes, and collector cleanup.
     *
     * @param config fuzz-decoded resolved configuration
     */
    private static void verify(@NotNull final ResolvedConfig config) {
        final ValidationResult exhaustiveFirst = validate(config, ValidationOptions.exhaustive());
        final ValidationResult exhaustiveSecond = validate(config, ValidationOptions.exhaustive());
        final ValidationResult partialFirst = validate(config, ValidationOptions.partial());
        final ValidationResult partialSecond = validate(config, ValidationOptions.partial());

        assertAll(
                () -> assertThat(exhaustiveFirst).isEqualTo(exhaustiveSecond),
                () -> assertThat(partialFirst).isEqualTo(partialSecond),
                () -> assertThat(exhaustiveFirst.remainder().entries()).isEmpty(),
                () -> assertThat(partialFirst.checkedEntries() + partialFirst.remainder().size())
                        .isEqualTo(config.size()),
                () -> assertThat(exhaustiveFirst.diagnostics().all())
                        .allMatch(ConfigSchemaFuzzTest::isSchemaDiagnostic),
                () -> assertThat(partialFirst.diagnostics().all())
                        .allMatch(ConfigSchemaFuzzTest::isSchemaDiagnostic));
    }

    /**
     * Validates through a caller-owned collector and proves it closes without a bug.
     *
     * @param config resolved configuration
     * @param options validation mode
     * @return validation result
     */
    @NotNull
    private static ValidationResult validate(@NotNull final ResolvedConfig config,
            @NotNull final ValidationOptions options
    ) {
        final Diagnostics diagnostics = Diagnostics.create();
        final ValidationResult result = SCHEMA.validate(config, options, diagnostics);
        final DiagnosticList finished = diagnostics.finish();
        assertThat(finished.all()).noneMatch(diagnostic -> diagnostic.severity() == Severity.BUG);
        assertThat(finished.all()).containsExactlyElementsOf(result.diagnostics().all());
        return result;
    }

    /**
     * Reports whether one diagnostic belongs to the schema code range.
     *
     * @param diagnostic validation diagnostic
     * @return {@code true} for {@code AN1040} through {@code AN1047}
     */
    private static boolean isSchemaDiagnostic(@NotNull final Diagnostic diagnostic) {
        return diagnostic.code() != null && SCHEMA_CODES.contains(diagnostic.code().id());
    }

    /**
     * Builds the fixed fuzz schema.
     *
     * @return immutable schema
     */
    @NotNull
    private static ConfigSchema schema() {
        final TableSchema plugin = TableSchema.builder()
                .key("enabled", ValueTypes.bool(), KeyOption.required())
                .key("tags", ValueTypes.list(ValueTypes.string(), 0, 4))
                .additionalKeys(ValueTypes.integer())
                .build();
        return ConfigSchema.builder()
                .key("count", ValueTypes.integer(-5, 5))
                .key("name", ValueTypes.string())
                .key("level", ValueTypes.oneOf("debug", "info"))
                .key("values", ValueTypes.list(
                        ValueTypes.anyOf(ValueTypes.integer(), ValueTypes.string()), 0, 4))
                .table("nested", table -> table
                        .key("port", ValueTypes.integer(1, 65_535))
                        .key("enabled", ValueTypes.bool())
                        .additionalKeys(ValueTypes.string()))
                .key("flexible", ValueTypes.anyOf(ValueTypes.string(), ValueTypes.integer(-2, 2)))
                .table("plugins", table -> table.additionalKeys(ValueTypes.table(plugin)))
                .build();
    }

    /**
     * Decodes bounded definitions front-first without a fuzz-provider implementation.
     *
     * @param bytes arbitrary input bytes
     * @return resolved configuration, including poisoned values after malformed shapes
     */
    @NotNull
    private static ResolvedConfig decode(@NotNull final byte[] bytes) {
        final FuzzInput input = new FuzzInput(bytes);
        final LayeredConfig.Builder builder = LayeredConfig.builder();
        final Set<ConfigPath> paths = new HashSet<>();
        final int count = input.unsigned() % 17;
        for (int index = 0; index < count; index++) {
            final ConfigPath path = input.path(index);
            if (paths.add(path)) {
                builder.set(USER, path, input.value(), null);
            }
        }
        return builder.build().resolve().config();
    }

    /**
     * Loads one committed corpus seed as ordinary bytes.
     *
     * @param name seed file name
     * @return seed bytes
     * @throws IOException if the resource cannot be read
     */
    @NotNull
    private static byte[] seed(@NotNull final String name) throws IOException {
        final String path = "ConfigSchemaFuzzTestInputs/validatesArbitraryConfigurations/" + name;
        try (InputStream stream = Objects.requireNonNull(
                ConfigSchemaFuzzTest.class.getResourceAsStream(path), path)) {
            return stream.readAllBytes();
        }
    }

    /**
     * Consumes arbitrary bytes in forward order and returns zero after exhaustion.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class FuzzInput {

        /**
         * Immutable byte snapshot.
         */
        @NotNull
        private final byte[] bytes;

        /**
         * Next unread offset.
         */
        private int offset;

        /**
         * Copies arbitrary input.
         *
         * @param bytes fuzz input
         */
        private FuzzInput(@NotNull final byte[] bytes) {
            this.bytes = bytes.clone();
        }

        /**
         * Selects one schema-aware or unknown path.
         *
         * @param index definition index used for unknown-key uniqueness
         * @return non-empty path
         */
        @NotNull
        private ConfigPath path(final int index) {
            return switch (this.unsigned() % 8) {
                case 0 -> ConfigPath.of("count");
                case 1 -> ConfigPath.of("name");
                case 2 -> ConfigPath.of("level");
                case 3 -> ConfigPath.of("values");
                case 4 -> ConfigPath.of("nested", nestedKey(this.unsigned()));
                case 5 -> ConfigPath.of("flexible");
                case 6 -> ConfigPath.of("unknown" + index);
                default -> ConfigPath.of(
                        "plugins", "plugin" + this.unsigned() % 4, pluginKey(this.unsigned()));
            };
        }

        /**
         * Builds one shallow value, including unknown, list, and table values.
         *
         * @return immutable configuration value
         */
        @NotNull
        private ConfigValue value() {
            return switch (this.unsigned() % 8) {
                case 0 -> IntegerValue.of(this.signed());
                case 1 -> StringValue.of("v" + this.unsigned());
                case 2 -> BooleanValue.of((this.unsigned() & 1) != 0);
                case 3 -> FloatValue.of(this.signed() / 4.0);
                case 4 -> NullValue.INSTANCE;
                case 5 -> UnknownValue.of("unknown-" + this.unsigned());
                case 6 -> this.list();
                default -> this.table();
            };
        }

        /**
         * Builds a list of up to four shallow elements.
         *
         * @return list value
         */
        @NotNull
        private ListValue list() {
            final int count = this.unsigned() % 5;
            final List<ConfigValue> values = new ArrayList<>(count);
            for (int index = 0; index < count; index++) {
                values.add(this.element());
            }
            return ListValue.of(values.toArray(ConfigValue[]::new));
        }

        /**
         * Builds one list element from a narrower recursive-free vocabulary.
         *
         * @return scalar or shallow table
         */
        @NotNull
        private ConfigValue element() {
            return switch (this.unsigned() % 4) {
                case 0 -> IntegerValue.of(this.signed());
                case 1 -> StringValue.of("e" + this.unsigned());
                case 2 -> BooleanValue.of((this.unsigned() & 1) != 0);
                default -> this.table();
            };
        }

        /**
         * Builds a shallow table with one or two unique generated keys.
         *
         * @return table value
         */
        @NotNull
        private TableValue table() {
            final int count = 1 + this.unsigned() % 2;
            final TableValue.Builder builder = TableValue.builder();
            for (int index = 0; index < count; index++) {
                builder.put("member" + index, this.scalar());
            }
            return builder.build();
        }

        /**
         * Builds one scalar table member.
         *
         * @return scalar value
         */
        @NotNull
        private ConfigValue scalar() {
            return switch (this.unsigned() % 4) {
                case 0 -> IntegerValue.of(this.signed());
                case 1 -> StringValue.of("s" + this.unsigned());
                case 2 -> BooleanValue.of((this.unsigned() & 1) != 0);
                default -> UnknownValue.of("nested-" + this.unsigned());
            };
        }

        /**
         * Consumes one unsigned byte.
         *
         * @return zero through 255, or zero after exhaustion
         */
        private int unsigned() {
            return Byte.toUnsignedInt(this.next());
        }

        /**
         * Consumes one signed byte.
         *
         * @return minus 128 through 127, or zero after exhaustion
         */
        private int signed() {
            return this.next();
        }

        /**
         * Consumes one byte or returns zero after exhaustion.
         *
         * @return next byte
         */
        private byte next() {
            if (this.offset >= this.bytes.length) {
                return 0;
            }
            final byte value = this.bytes[this.offset];
            this.offset++;
            return value;
        }

        /**
         * Selects one nested-table key.
         *
         * @param choice unsigned selector
         * @return schema-aware or unknown key
         */
        @NotNull
        private static String nestedKey(final int choice) {
            return switch (choice % 3) {
                case 0 -> "port";
                case 1 -> "enabled";
                default -> "extra";
            };
        }

        /**
         * Selects one plugin-table key.
         *
         * @param choice unsigned selector
         * @return schema-aware or additional key
         */
        @NotNull
        private static String pluginKey(final int choice) {
            return switch (choice % 3) {
                case 0 -> "enabled";
                case 1 -> "tags";
                default -> "extra";
            };
        }
    }
}
