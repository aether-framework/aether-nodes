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

import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.kit.config.ConfigPath;
import de.splatgames.aether.nodes.kit.config.Definition;
import de.splatgames.aether.nodes.kit.config.KeyNormalizer;
import de.splatgames.aether.nodes.kit.config.Layer;
import de.splatgames.aether.nodes.kit.config.LayeredConfig;
import de.splatgames.aether.nodes.kit.config.Priority;
import de.splatgames.aether.nodes.kit.config.ResolvedConfig;
import de.splatgames.aether.nodes.kit.config.value.BooleanValue;
import de.splatgames.aether.nodes.kit.config.value.IntegerValue;
import de.splatgames.aether.nodes.kit.config.value.StringValue;
import de.splatgames.aether.nodes.kit.config.value.TableValue;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies normalized schema construction, default definitions, shared tables, and validation facade ownership.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ConfigSchemaTest {

    /**
     * User layer for resolved test values.
     */
    @NotNull
    private static final Layer USER = Layer.of("user", 10);

    @Test
    @DisplayName("build rejects names that collide under the selected normalizer")
    void rejectsNormalizedDuplicatesAtBuild() {
        final ConfigSchema.Builder builder = ConfigSchema.builder()
                .key("Port", ValueTypes.integer())
                .key("port", ValueTypes.integer());

        assertThatIllegalArgumentException()
                .isThrownBy(() -> builder.normalizer(KeyNormalizer.asciiLowerCase()).build())
                .withMessage("keys Port and port of table the top level normalize to the same key");
    }

    @Test
    @DisplayName("matching normalizes each declaration at build and each incoming segment once")
    void appliesSchemaNormalizerExactlyOnce() {
        final AtomicInteger calls = new AtomicInteger();
        final KeyNormalizer counting = segment -> {
            calls.incrementAndGet();
            return segment;
        };
        final ConfigSchema schema = ConfigSchema.builder()
                .key("x", ValueTypes.integer())
                .normalizer(counting)
                .build();
        final int afterBuild = calls.get();
        final ValidationResult result = schema.validate(config("x", IntegerValue.of(1)));

        assertAll(
                () -> assertThat(afterBuild).isEqualTo(1),
                () -> assertThat(calls.get()).isEqualTo(2),
                () -> assertThat(result.diagnostics()).isEmpty(),
                () -> assertThat(result.checkedEntries()).isEqualTo(1));
    }

    @Test
    @DisplayName("defaults are ordinary ordered shared schema definitions")
    void exposesOrderedSchemaDefaults() {
        final TableSchema nested = TableSchema.builder()
                .key("enabled", ValueTypes.bool(), KeyOption.defaultValue(
                        BooleanValue.of(true)))
                .build();
        final ConfigSchema schema = ConfigSchema.builder()
                .key("name", ValueTypes.string(), KeyOption.defaultValue(StringValue.of("local")))
                .key("server", ValueTypes.table(nested), KeyOption.defaultValue(
                        TableValue.builder().build()))
                .table("logging", table -> table.key(
                        "level", ValueTypes.string(), KeyOption.defaultValue(StringValue.of("info"))))
                .additionalKeys(ValueTypes.table(TableSchema.builder()
                        .key("hidden", ValueTypes.integer(), KeyOption.defaultValue(IntegerValue.of(1)))
                        .build()))
                .build();
        final Definition first = schema.defaults().get(0);

        assertAll(
                () -> assertThat(schema.defaults()).isSameAs(schema.defaults()),
                () -> assertThat(schema.defaults()).extracting(Definition::path).containsExactly(
                        ConfigPath.of("name"), ConfigPath.of("server"),
                        ConfigPath.of("server", "enabled"), ConfigPath.of("logging", "level")),
                () -> assertThat(first.layer()).isEqualTo(Layer.SCHEMA_DEFAULTS),
                () -> assertThat(first.priority()).isEqualTo(Priority.LOWEST),
                () -> assertThat(first.description()).isEqualTo("schema default"),
                () -> assertThat(first.sequence()).isEqualTo(-1),
                () -> assertThatThrownBy(() -> schema.defaults().clear())
                        .isInstanceOf(UnsupportedOperationException.class));
    }

    @Test
    @DisplayName("nested defaults win over conflicting table-valued key defaults at equal priority")
    void ordersConflictingTableDefaults() {
        final TableSchema server = TableSchema.builder()
                .key("enabled", ValueTypes.bool(), KeyOption.defaultValue(
                        BooleanValue.of(true)))
                .build();
        final ConfigSchema schema = ConfigSchema.builder()
                .key("server", ValueTypes.table(server), KeyOption.defaultValue(
                        TableValue.builder()
                                .put("enabled", BooleanValue.of(false))
                                .build()))
                .build();
        final ResolvedConfig config = LayeredConfig.builder()
                .defineAll(schema.defaults())
                .build()
                .resolve()
                .configOrThrow();

        assertThat(config.bool("server", "enabled")).isTrue();
    }

    @Test
    @DisplayName("one nested table identity can be reused at independent prefixes")
    void reusesOneTableSchemaAtTwoPrefixes() {
        final TableSchema shared = TableSchema.builder()
                .key("port", ValueTypes.integer())
                .build();
        final ConfigSchema schema = ConfigSchema.builder()
                .key("first", ValueTypes.table(shared))
                .key("second", ValueTypes.table(shared))
                .build();
        final ResolvedConfig config = LayeredConfig.builder()
                .set(USER, ConfigPath.of("first", "port"), IntegerValue.of(1), null)
                .set(USER, ConfigPath.of("second", "port"), IntegerValue.of(2), null)
                .build()
                .resolve()
                .configOrThrow();

        assertAll(
                () -> assertThat(schema.validate(config).diagnostics()).isEmpty(),
                () -> assertThat(schema.toString())
                        .isEqualTo("ConfigSchema[TableSchema[first, second]]"));
    }

    @Test
    @DisplayName("short validation owns its collector and caller collectors receive joined diagnostics")
    void ownsAndJoinsDiagnosticCollectors() {
        final ConfigSchema schema = ConfigSchema.builder().key("x", ValueTypes.integer()).build();
        final ResolvedConfig config = config("x", StringValue.of("wrong"));
        final Diagnostics caller = Diagnostics.create();
        final ValidationResult joined = schema.validate(config, ValidationOptions.exhaustive(), caller);

        assertAll(
                () -> assertThat(schema.validate(config).diagnostics().codeIds()).containsExactly("AN1042"),
                () -> assertThat(joined.diagnostics().codeIds()).containsExactly("AN1042"),
                () -> assertThat(caller.finish().codeIds()).containsExactly("AN1042"));
    }

    @Test
    @DisplayName("finished collectors and named null parameters fail before validation work")
    void validatesFacadeArguments() {
        final ConfigSchema schema = ConfigSchema.builder().build();
        final Diagnostics finished = Diagnostics.create();
        finished.finish();

        assertAll(
                () -> assertThatIllegalStateException()
                        .isThrownBy(() -> schema.validate(
                                ResolvedConfig.empty(), ValidationOptions.exhaustive(), finished)),
                () -> assertThatNullPointerException().isThrownBy(() -> schema.validate(null))
                        .withMessage("config"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> schema.validate(ResolvedConfig.empty(), null))
                        .withMessage("options"));
    }

    /**
     * Resolves one key and value.
     *
     * @param name exact key
     * @param value value to resolve
     * @return resolved configuration
     */
    @NotNull
    private static ResolvedConfig config(@NotNull final String name,
            @NotNull final de.splatgames.aether.nodes.kit.config.value.ConfigValue value
    ) {
        return LayeredConfig.builder()
                .set(USER, ConfigPath.of(name), value, null)
                .build()
                .resolve()
                .configOrThrow();
    }
}
