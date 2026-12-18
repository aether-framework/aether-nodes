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

import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.report.DiagnosticPolicy;
import de.splatgames.aether.nodes.diagnostic.code.LintLevel;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.diagnostic.report.ErrorReported;
import de.splatgames.aether.nodes.kit.config.ConfigPath;
import de.splatgames.aether.nodes.kit.config.Definition;
import de.splatgames.aether.nodes.kit.config.KeyNormalizer;
import de.splatgames.aether.nodes.kit.config.Layer;
import de.splatgames.aether.nodes.kit.config.LayeredConfig;
import de.splatgames.aether.nodes.kit.config.ResolveOptions;
import de.splatgames.aether.nodes.kit.config.ResolvedConfig;
import de.splatgames.aether.nodes.kit.config.value.DeferredValue;
import de.splatgames.aether.nodes.kit.config.value.IntegerValue;
import de.splatgames.aether.nodes.kit.config.value.ListValue;
import de.splatgames.aether.nodes.kit.config.value.StringValue;
import de.splatgames.aether.nodes.kit.config.value.TableValue;
import de.splatgames.aether.nodes.kit.config.value.UnknownValue;
import de.splatgames.aether.nodes.source.Span;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Exercises exhaustive and partial schema validation across resolved and contained table values.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class SchemaValidationTest {

    /**
     * User layer for all scenario definitions.
     */
    @NotNull
    private static final Layer USER = Layer.of("user", 10);

    @Test
    @DisplayName("exhaustive unknown keys diagnose and suggest while partial mode retains them")
    void handlesUnknownKeysInBothModes() {
        final Span keySite = Span.of(0, 7, 11);
        final Definition unknown = Definition.builder(
                        ConfigPath.of("server", "prot"), IntegerValue.of(1))
                .layer(USER)
                .site(Span.of(0, 0, 15))
                .keySite(keySite)
                .build();
        final ResolvedConfig config = resolve(unknown);
        final ConfigSchema schema = ConfigSchema.builder()
                .table("server", table -> table.key("port", ValueTypes.integer()))
                .build();
        final ValidationResult exhaustive = schema.validate(config);
        final ValidationResult partial = schema.validate(config, ValidationOptions.partial());

        assertAll(
                () -> assertThat(exhaustive.diagnostics().codeIds()).containsExactly("AN1040"),
                () -> assertThat(exhaustive.diagnostics().get(0).message().toPlainString())
                        .isEqualTo("unknown key `prot` in `server`"),
                () -> assertThat(exhaustive.diagnostics().get(0).suggestions().getFirst()
                        .edits().getFirst().span()).isEqualTo(keySite),
                () -> assertThat(exhaustive.diagnostics().get(0).suggestions().getFirst()
                        .edits().getFirst().replacement()).isEqualTo("port"),
                () -> assertThat(exhaustive.remainder().entries()).isEmpty(),
                () -> assertThat(exhaustive.checkedEntries()).isZero(),
                () -> assertThat(partial.diagnostics()).isEmpty(),
                () -> assertThat(partial.remainder().find(ConfigPath.of("server", "prot"))).isNotNull(),
                () -> assertThat(partial.checkedEntries()).isZero());
    }

    @Test
    @DisplayName("partial remainders preserve unknown table markers and clear records")
    void preservesUnknownResolvedStateInRemainders() {
        final ResolvedConfig config = LayeredConfig.builder()
                .set(USER, ConfigPath.of("plugin"), TableValue.builder().build(), null)
                .set(USER, ConfigPath.of("removed"), IntegerValue.of(1), null)
                .clear(USER, ConfigPath.of("removed"), null)
                .build()
                .resolve()
                .configOrThrow();
        final ValidationResult result = ConfigSchema.builder().build()
                .validate(config, ValidationOptions.partial());

        assertAll(
                () -> assertThat(result.diagnostics()).isEmpty(),
                () -> assertThat(result.remainder().table(ConfigPath.of("plugin"))).isNotNull(),
                () -> assertThat(result.remainder().clearedBy(ConfigPath.of("removed"))).isNotNull());
    }

    @Test
    @DisplayName("required declarations include absent tables and schema defaults satisfy them")
    void validatesRequiredKeysAndDefaults() {
        final ConfigSchema schema = ConfigSchema.builder()
                .key("root", ValueTypes.integer(), KeyOption.required(),
                        KeyOption.defaultValue(IntegerValue.of(1)))
                .table("server", table -> table.key(
                        "host", ValueTypes.string(), KeyOption.required(),
                        KeyOption.documentation("address to bind")))
                .build();
        final ValidationResult empty = schema.validate(ResolvedConfig.empty());
        final ResolvedConfig withDefaults = LayeredConfig.builder()
                .defineAll(schema.defaults())
                .build()
                .resolve()
                .configOrThrow();
        final ValidationResult defaulted = schema.validate(withDefaults);

        assertAll(
                () -> assertThat(empty.diagnostics().all())
                        .extracting(diagnostic -> diagnostic.message().toPlainString())
                        .containsExactly("missing required key `root`", "missing required key `server.host`"),
                () -> assertThat(empty.diagnostics().get(0).message().toPlainString())
                        .isEqualTo("missing required key `root`"),
                () -> assertThat(empty.diagnostics().get(1).message().toPlainString())
                        .isEqualTo("missing required key `server.host`"),
                () -> assertThat(empty.diagnostics().get(1).notes()).extracting(
                        note -> note.message().toPlainString()).contains("address to bind"),
                () -> assertThat(defaulted.diagnostics().codeIds()).containsExactly("AN1041"),
                () -> assertThat(defaulted.diagnostics().get(0).message().toPlainString())
                        .isEqualTo("missing required key `server.host`"));
    }

    @Test
    @DisplayName("required diagnostics follow depth-first schema declaration order")
    void ordersRequiredDiagnosticsDepthFirst() {
        final ConfigSchema schema = ConfigSchema.builder()
                .table("first", table -> table.table("inner", nested -> nested.key(
                        "value", ValueTypes.integer(), KeyOption.required())))
                .table("second", table -> table.key(
                        "value", ValueTypes.integer(), KeyOption.required()))
                .build();
        final ValidationResult result = schema.validate(ResolvedConfig.empty());

        assertThat(result.diagnostics().all())
                .extracting(diagnostic -> diagnostic.message().toPlainString())
                .containsExactly(
                        "missing required key `first.inner.value`",
                        "missing required key `second.value`");
    }

    @Test
    @DisplayName("unknown and deferred values are accepted and optionally reported unless poisoned")
    void handlesUnavailableValues() {
        final ConfigSchema schema = ConfigSchema.builder().key("x", ValueTypes.integer()).build();
        final ValidationOptions report = ValidationOptions.exhaustive()
                .withUnknownValues(ValidationOptions.UnknownValues.REPORT);
        final Diagnostics poisonDiagnostics = Diagnostics.create();
        final ErrorReported proof = poisonDiagnostics.error("earlier failure");
        final UnknownValue poisoned = UnknownValue.poisoned(proof);
        final DeferredValue deferred = DeferredValue.of(context -> IntegerValue.of(1));
        final ResolvedConfig deferredConfig = LayeredConfig.builder()
                .set(USER, ConfigPath.of("x"), deferred, null)
                .build()
                .resolve(ResolveOptions.builder().forceDeferred(false).build())
                .configOrThrow();

        assertAll(
                () -> assertThat(schema.validate(config("x", UnknownValue.of("not loaded"))).diagnostics())
                        .isEmpty(),
                () -> assertThat(schema.validate(
                        config("x", UnknownValue.of("not loaded")), report).diagnostics().codeIds())
                        .containsExactly("AN1045"),
                () -> assertThat(schema.validate(config("x", poisoned), report).diagnostics()).isEmpty(),
                () -> assertThat(schema.validate(deferredConfig, report).diagnostics().codeIds())
                        .containsExactly("AN1045"));
        final DiagnosticList ignored = poisonDiagnostics.finish();
        assertThat(ignored).hasSize(1);
    }

    @Test
    @DisplayName("deprecated keys warn before value errors but schema defaults do not warn")
    void validatesDeprecatedKeys() {
        final ConfigSchema schema = ConfigSchema.builder()
                .key("old", ValueTypes.integer(), KeyOption.deprecated("new"),
                        KeyOption.defaultValue(StringValue.of("wrong")))
                .build();
        final ValidationResult user = schema.validate(config("old", StringValue.of("wrong")));
        final ResolvedConfig defaulted = LayeredConfig.builder()
                .defineAll(schema.defaults())
                .build()
                .resolve()
                .configOrThrow();
        final ValidationResult schemaDefault = schema.validate(defaulted);

        assertAll(
                () -> assertThat(user.diagnostics().codeIds()).containsExactly("AN1046", "AN1042"),
                () -> assertThat(user.diagnostics().get(0).message().toPlainString())
                        .isEqualTo("`old` is deprecated"),
                () -> assertThat(user.diagnostics().get(0).notes().getFirst().message().toPlainString())
                        .isEqualTo("use `new` instead"),
                () -> assertThat(schemaDefault.diagnostics().codeIds()).containsExactly("AN1042"),
                () -> assertThat(schemaDefault.diagnostics().get(0).notes().getFirst()
                        .message().toPlainString()).isEqualTo("the value is a schema default"));
    }

    @Test
    @DisplayName("dynamic additional table instances require keys only when present")
    void validatesPresentDynamicTables() {
        final TableSchema plugin = TableSchema.builder()
                .key("enabled", ValueTypes.bool(), KeyOption.required())
                .build();
        final ConfigSchema schema = ConfigSchema.builder()
                .additionalKeys(ValueTypes.table(plugin))
                .build();
        final ResolvedConfig present = config("plugin", TableValue.builder().build());

        assertAll(
                () -> assertThat(schema.validate(ResolvedConfig.empty()).diagnostics()).isEmpty(),
                () -> assertThat(schema.validate(present).diagnostics().codeIds()).containsExactly("AN1041"),
                () -> assertThat(schema.validate(present).diagnostics().get(0).message().toPlainString())
                        .isEqualTo("missing required key `plugin.enabled`"));
    }

    @Test
    @DisplayName("partial mode still diagnoses unknown members inside a known table value")
    void validatesContainedTablesInPartialMode() {
        final TableSchema nested = TableSchema.builder()
                .key("port", ValueTypes.integer())
                .build();
        final ConfigSchema schema = ConfigSchema.builder()
                .key("servers", ValueTypes.list(ValueTypes.table(nested)))
                .build();
        final TableValue value = TableValue.builder().put("prot", IntegerValue.of(1)).build();
        final ValidationResult result = schema.validate(
                config("servers", ListValue.of(value)), ValidationOptions.partial());

        assertAll(
                () -> assertThat(result.diagnostics().codeIds()).containsExactly("AN1040"),
                () -> assertThat(result.diagnostics().get(0).message().toPlainString())
                        .isEqualTo("unknown key `prot` in `servers[0]`"),
                () -> assertThat(result.remainder().entries()).isEmpty(),
                () -> assertThat(result.checkedEntries()).isEqualTo(1));
    }

    @Test
    @DisplayName("flattened descendants below a scalar report one shape mismatch and remain described")
    void diagnosesScalarTableShapeOnce() {
        final ConfigSchema schema = ConfigSchema.builder().key("x", ValueTypes.integer()).build();
        final ResolvedConfig config = LayeredConfig.builder()
                .set(USER, ConfigPath.of("x", "a"), IntegerValue.of(1), null)
                .set(USER, ConfigPath.of("x", "b"), IntegerValue.of(2), null)
                .build()
                .resolve()
                .configOrThrow();
        final ValidationResult result = schema.validate(config);

        assertAll(
                () -> assertThat(result.diagnostics().codeIds()).containsExactly("AN1042"),
                () -> assertThat(result.diagnostics().get(0).message().toPlainString())
                        .isEqualTo("`x` expects integer, found table"),
                () -> assertThat(result.checkedEntries()).isEqualTo(2),
                () -> assertThat(result.remainder().entries()).isEmpty());
    }

    @Test
    @DisplayName("schema matching remains distinct from configuration normalization")
    void separatesSchemaAndConfigurationNormalizers() {
        final ConfigSchema schema = ConfigSchema.builder()
                .key("maxConnections", ValueTypes.integer())
                .build();
        final ResolvedConfig config = LayeredConfig.builder(KeyNormalizer.asciiLowerCase())
                .set(USER, ConfigPath.of("maxConnections"), IntegerValue.of(5), null)
                .build()
                .resolve()
                .configOrThrow();
        final ValidationResult result = schema.validate(config);

        assertAll(
                () -> assertThat(result.diagnostics().codeIds()).containsExactly("AN1040"),
                () -> assertThat(result.diagnostics().get(0).message().toPlainString())
                        .isEqualTo("unknown key `maxconnections` in the top level"),
                () -> assertThat(result.diagnostics().get(0).notes().getFirst().message().toPlainString())
                        .isEqualTo("a key with a similar name exists: `maxConnections`"));
    }

    @Test
    @DisplayName("nested diagnostics use the matched normalized configuration prefix")
    void usesConcreteMatchedPrefixes() {
        final ConfigSchema schema = ConfigSchema.builder()
                .table("Server", table -> table.key("port", ValueTypes.integer()))
                .normalizer(KeyNormalizer.asciiLowerCase())
                .build();
        final ResolvedConfig config = LayeredConfig.builder(KeyNormalizer.asciiLowerCase())
                .set(USER, ConfigPath.of("SERVER", "prot"), IntegerValue.of(1), null)
                .build()
                .resolve()
                .configOrThrow();
        final ValidationResult result = schema.validate(config);

        assertThat(result.diagnostics().get(0).message().toPlainString())
                .isEqualTo("unknown key `prot` in `server`");
    }

    @Test
    @DisplayName("any value describes every flattened descendant")
    void acceptsFlattenedDescendantsOfAny() {
        final ConfigSchema schema = ConfigSchema.builder().key("data", ValueTypes.any()).build();
        final ResolvedConfig config = LayeredConfig.builder()
                .set(USER, ConfigPath.of("data", "first"), IntegerValue.of(1), null)
                .set(USER, ConfigPath.of("data", "second"), StringValue.of("two"), null)
                .build()
                .resolve()
                .configOrThrow();
        final ValidationResult result = schema.validate(config, ValidationOptions.partial());

        assertAll(
                () -> assertThat(result.diagnostics()).isEmpty(),
                () -> assertThat(result.checkedEntries()).isEqualTo(2),
                () -> assertThat(result.remainder().entries()).isEmpty());
    }

    @Test
    @DisplayName("unknown-key lint policy changes severity or suppresses output without changing classification")
    void appliesUnknownKeyLintPolicy() {
        final ConfigSchema schema = ConfigSchema.builder().build();
        final ResolvedConfig unknown = config("z", IntegerValue.of(1));
        final Diagnostics warning = Diagnostics.create(DiagnosticPolicy.builder()
                .level("unknown-config-key", LintLevel.WARN)
                .build());
        final Diagnostics allowed = Diagnostics.create(DiagnosticPolicy.builder()
                .level("unknown-config-key", LintLevel.ALLOW)
                .build());
        final ValidationResult warned = schema.validate(unknown, ValidationOptions.exhaustive(), warning);
        final ValidationResult suppressed = schema.validate(unknown, ValidationOptions.exhaustive(), allowed);

        assertAll(
                () -> assertThat(warned.diagnostics().get(0).severity()).isEqualTo(Severity.WARNING),
                () -> assertThat(warned.hasErrors()).isFalse(),
                () -> assertThat(suppressed.diagnostics()).isEmpty(),
                () -> assertThat(suppressed.remainder().entries()).isEmpty(),
                () -> assertThat(suppressed.checkedEntries()).isZero());
        final DiagnosticList warningFinished = warning.finish();
        final DiagnosticList allowedFinished = allowed.finish();
        assertAll(
                () -> assertThat(warningFinished).hasSize(1),
                () -> assertThat(allowedFinished).isEmpty());
    }

    @Test
    @DisplayName("diagnostic paths quote configuration segments containing dots")
    void quotesPathSegments() {
        final ConfigSchema schema = ConfigSchema.builder()
                .table("server", table -> table.key("a.b", ValueTypes.integer()))
                .build();
        final ValidationResult result = schema.validate(LayeredConfig.builder()
                .set(USER, ConfigPath.of("server", "a.b"), StringValue.of("wrong"), null)
                .build()
                .resolve()
                .configOrThrow());

        assertThat(result.diagnostics().get(0).message().toPlainString())
                .isEqualTo("`server.\"a.b\"` expects integer, found string");
    }

    @Test
    @DisplayName("flattened inherited sites produce help rather than unsafe replacement edits")
    void avoidsEditingInheritedSites() {
        final Span parentSite = Span.of(0, 0, 6);
        final TableValue value = TableValue.builder().put("level", StringValue.of("inof")).build();
        final Definition definition = Definition.builder(ConfigPath.of("settings"), value)
                .layer(USER)
                .site(parentSite)
                .keySite(parentSite)
                .valueSite(parentSite)
                .build();
        final ConfigSchema schema = ConfigSchema.builder()
                .table("settings", table -> table.key(
                        "level", ValueTypes.oneOf("debug", "info")))
                .build();
        final ValidationResult result = schema.validate(resolve(definition));

        assertAll(
                () -> assertThat(result.diagnostics().get(0).suggestions()).isEmpty(),
                () -> assertThat(result.diagnostics().get(0).notes().getFirst().message().toPlainString())
                        .isEqualTo("did you mean `info`?"));
    }

    @Test
    @DisplayName("in-value tables handle nested required declarations without static duplicates")
    void handlesNestedRequiredKeysInsideTableValues() {
        final TableSchema server = TableSchema.builder()
                .table("pool", pool -> pool.key("size", ValueTypes.integer(), KeyOption.required()))
                .build();
        final TableValue value = TableValue.builder()
                .put("pool", TableValue.builder().put("size", IntegerValue.of(5)).build())
                .build();
        final ConfigSchema tableTyped = ConfigSchema.builder()
                .key("db", ValueTypes.table(server))
                .build();
        final ConfigSchema declared = ConfigSchema.builder()
                .table("db", db -> db.table("pool", pool -> pool.key(
                        "size", ValueTypes.integer(), KeyOption.required())))
                .build();
        final ResolvedConfig deferred = LayeredConfig.builder()
                .set(USER, ConfigPath.of("db"), DeferredValue.of(context -> value), null)
                .build()
                .resolve(ResolveOptions.builder().forceDeferred(true).build())
                .configOrThrow();

        assertAll(
                () -> assertThat(deferred.entries()).hasSize(1),
                () -> assertThat(deferred.entries().getFirst().path()).isEqualTo(ConfigPath.of("db")),
                () -> assertThat(deferred.entries().getFirst().value()).isEqualTo(value),
                () -> assertThat(tableTyped.validate(deferred).diagnostics()).isEmpty(),
                () -> assertThat(declared.validate(deferred).diagnostics()).isEmpty());
    }

    @Test
    @DisplayName("unavailable declared tables do not cascade missing-required diagnostics")
    void suppressesRequiredChecksForUnavailableTables() {
        final TableSchema server = TableSchema.builder()
                .key("host", ValueTypes.string(), KeyOption.required())
                .build();
        final ConfigSchema declared = ConfigSchema.builder()
                .table("server", table -> table.key("host", ValueTypes.string(), KeyOption.required()))
                .build();
        final ConfigSchema tableTyped = ConfigSchema.builder()
                .key("server", ValueTypes.table(server))
                .build();
        final ValidationOptions report = ValidationOptions.exhaustive()
                .withUnknownValues(ValidationOptions.UnknownValues.REPORT);
        final Diagnostics poisonDiagnostics = Diagnostics.create();
        final UnknownValue poisoned = UnknownValue.poisoned(poisonDiagnostics.error("earlier failure"));
        final ValidationResult declaredUnknown = declared.validate(
                config("server", UnknownValue.of("not loaded")), report);
        final ValidationResult typedUnknown = tableTyped.validate(
                config("server", UnknownValue.of("not loaded")), report);
        final ValidationResult declaredPoisoned = declared.validate(config("server", poisoned), report);
        final ValidationResult typedPoisoned = tableTyped.validate(config("server", poisoned), report);

        assertAll(
                () -> assertThat(declaredUnknown.diagnostics().codeIds()).containsExactly("AN1045"),
                () -> assertThat(typedUnknown.diagnostics().codeIds()).containsExactly("AN1045"),
                () -> assertThat(declaredPoisoned.diagnostics()).isEmpty(),
                () -> assertThat(typedPoisoned.diagnostics()).isEmpty());
        assertThat(poisonDiagnostics.finish()).hasSize(1);
    }

    @Test
    @DisplayName("list elements without sites fall back to their containing value span")
    void usesContainingValueSpanForSiteLessListElements() {
        final Span valueSite = Span.of(0, 4, 20);
        final Definition definition = Definition.builder(
                        ConfigPath.of("x"), ListValue.of(IntegerValue.of(1), StringValue.of("s")))
                .layer(USER)
                .valueSite(valueSite)
                .build();
        final ConfigSchema schema = ConfigSchema.builder().key("x", ValueTypes.list(ValueTypes.integer())).build();

        final ValidationResult result = schema.validate(resolve(definition));

        assertAll(
                () -> assertThat(result.diagnostics().codeIds()).containsExactly("AN1042"),
                () -> assertThat(result.diagnostics().get(0).anchorSpan()).isEqualTo(valueSite),
                () -> assertThat(result.diagnostics().get(0).message().toPlainString())
                        .isEqualTo("`x[1]` expects integer, found string"));
    }

    @Test
    @DisplayName("table-value keys use the resolved configuration normalizer before schema matching")
    void normalizesKeysInsideTableValues() {
        final TableSchema server = TableSchema.builder()
                .key("port", ValueTypes.integer(), KeyOption.required())
                .build();
        final ConfigSchema schema = ConfigSchema.builder()
                .key("servers", ValueTypes.list(ValueTypes.table(server)))
                .build();
        final ResolvedConfig config = LayeredConfig.builder(KeyNormalizer.asciiLowerCase())
                .set(USER, ConfigPath.of("servers"), ListValue.of(
                        TableValue.builder().put("Port", IntegerValue.of(1)).build()), null)
                .build()
                .resolve()
                .configOrThrow();

        assertThat(schema.validate(config).diagnostics()).isEmpty();
    }

    @Test
    @DisplayName("unknown flattened members with inherited sites offer help without an edit")
    void avoidsEditingInheritedSitesForUnknownFlattenedMembers() {
        final Span parentSite = Span.of(0, 0, 18);
        final Definition definition = Definition.builder(
                        ConfigPath.of("server"), TableValue.builder().put("prot", IntegerValue.of(1)).build())
                .layer(USER)
                .site(parentSite)
                .keySite(parentSite)
                .valueSite(parentSite)
                .build();
        final ConfigSchema schema = ConfigSchema.builder()
                .table("server", table -> table.key("port", ValueTypes.integer()))
                .build();

        final ValidationResult result = schema.validate(resolve(definition));

        assertAll(
                () -> assertThat(result.diagnostics().codeIds()).containsExactly("AN1040"),
                () -> assertThat(result.diagnostics().get(0).suggestions()).isEmpty(),
                () -> assertThat(result.diagnostics().get(0).notes().getFirst().message().toPlainString())
                        .isEqualTo("a key with a similar name exists: `port`"));
    }

    @Test
    @DisplayName("marker validation reports unknown tables and scalar-table mismatches")
    void validatesMarkersWithoutFlattenedLeaves() {
        final Span unknownSite = Span.of(0, 0, 5);
        final Definition unknown = Definition.builder(ConfigPath.of("servr"), TableValue.builder().build())
                .layer(USER)
                .site(Span.of(0, 0, 12))
                .keySite(unknownSite)
                .build();
        final Definition scalar = Definition.builder(ConfigPath.of("port"), TableValue.builder().build())
                .layer(USER)
                .build();
        final ConfigSchema schema = ConfigSchema.builder()
                .key("server", ValueTypes.integer())
                .key("port", ValueTypes.integer())
                .build();
        final ValidationResult unknownResult = schema.validate(resolve(unknown));
        final ValidationResult scalarResult = schema.validate(resolve(scalar));

        assertAll(
                () -> assertThat(unknownResult.diagnostics().codeIds()).containsExactly("AN1040"),
                () -> assertThat(unknownResult.diagnostics().get(0).suggestions().getFirst()
                        .edits().getFirst().span()).isEqualTo(unknownSite),
                () -> assertThat(unknownResult.diagnostics().get(0).suggestions().getFirst()
                        .edits().getFirst().replacement()).isEqualTo("server"),
                () -> assertThat(scalarResult.diagnostics().codeIds()).containsExactly("AN1042"),
                () -> assertThat(scalarResult.diagnostics().get(0).message().toPlainString())
                        .isEqualTo("`port` expects integer, found table"));
    }

    @Test
    @DisplayName("a scalar at a declared table reports its type and required descendants")
    void reportsScalarDeclaredTablesAndTheirRequiredKeys() {
        final ConfigSchema schema = ConfigSchema.builder()
                .table("server", table -> table.key("host", ValueTypes.string(), KeyOption.required()))
                .build();

        final ValidationResult result = schema.validate(config("server", IntegerValue.of(5)));

        assertAll(
                () -> assertThat(result.diagnostics().codeIds()).containsExactly("AN1042", "AN1041"),
                () -> assertThat(result.diagnostics().all())
                        .extracting(diagnostic -> diagnostic.message().toPlainString())
                        .containsExactly(
                                "`server` expects table, found integer",
                                "missing required key `server.host`"));
    }

    @Test
    @DisplayName("table values report required descendants below absent nested tables")
    void validatesAbsentNestedRequiredKeysInsideTableValues() {
        final TableSchema database = TableSchema.builder()
                .key("name", ValueTypes.string())
                .table("pool", pool -> pool.key("size", ValueTypes.integer(), KeyOption.required()))
                .build();
        final ConfigSchema schema = ConfigSchema.builder()
                .key("db", ValueTypes.table(database))
                .key("dbs", ValueTypes.list(ValueTypes.table(database)))
                .build();
        final TableValue databaseValue = TableValue.builder().put("name", StringValue.of("primary")).build();
        final ResolvedConfig config = LayeredConfig.builder()
                .set(USER, ConfigPath.of("db"), DeferredValue.of(context -> databaseValue), null)
                .set(USER, ConfigPath.of("dbs"), ListValue.of(databaseValue), null)
                .build()
                .resolve(ResolveOptions.builder().forceDeferred(true).build())
                .configOrThrow();

        assertThat(schema.validate(config).diagnostics().all())
                .extracting(diagnostic -> diagnostic.message().toPlainString())
                .containsExactly(
                        "missing required key `db.pool.size`",
                        "missing required key `dbs[0].pool.size`");
    }

    @Test
    @DisplayName("equal schema-default layers suppress warnings and retain default mismatch notes")
    void recognizesEqualSchemaDefaultLayers() {
        final Layer equivalentDefaults = Layer.of("schema defaults", Integer.MIN_VALUE);
        final ConfigSchema deprecated = ConfigSchema.builder()
                .key("old", ValueTypes.integer(), KeyOption.deprecated(null))
                .build();
        final ConfigSchema declaredTable = ConfigSchema.builder()
                .table("table", table -> table.key("value", ValueTypes.integer()))
                .build();
        final ValidationResult mismatch = declaredTable.validate(resolve(Definition.builder(
                        ConfigPath.of("table"), StringValue.of("wrong"))
                .layer(equivalentDefaults)
                .build()));

        assertAll(
                () -> assertThat(deprecated.validate(resolve(Definition.builder(
                        ConfigPath.of("old"), IntegerValue.of(1))
                        .layer(equivalentDefaults)
                        .build())).diagnostics()).isEmpty(),
                () -> assertThat(mismatch.diagnostics().codeIds()).containsExactly("AN1042"),
                () -> assertThat(mismatch.diagnostics().get(0).notes())
                        .extracting(note -> note.message().toPlainString())
                        .containsExactly("the value is a schema default"));
    }

    @Test
    @DisplayName("deprecated table-valued schema defaults do not warn")
    void suppressesDeprecationInTableValuedSchemaDefaults() {
        final TableSchema item = TableSchema.builder()
                .key("old", ValueTypes.integer(), KeyOption.deprecated(null))
                .build();
        final ConfigSchema schema = ConfigSchema.builder()
                .key("items", ValueTypes.list(ValueTypes.table(item)), KeyOption.defaultValue(ListValue.of(
                        TableValue.builder().put("old", IntegerValue.of(1)).build())))
                .build();
        final ResolvedConfig defaults = LayeredConfig.builder()
                .defineAll(schema.defaults())
                .build()
                .resolve()
                .configOrThrow();

        assertThat(schema.validate(defaults).diagnostics()).isEmpty();
    }

    @Test
    @DisplayName("top-level required paths preserve configuration quoting")
    void quotesTopLevelRequiredPaths() {
        final ValidationResult result = ConfigSchema.builder()
                .key("a.b", ValueTypes.integer(), KeyOption.required())
                .build()
                .validate(ResolvedConfig.empty());

        assertAll(
                () -> assertThat(result.diagnostics().get(0).message().toPlainString())
                        .isEqualTo("missing required key `\"a.b\"`"),
                () -> assertThat(result.diagnostics().get(0).notes())
                        .extracting(note -> note.message().toPlainString())
                        .containsExactly("set `\"a.b\"`"));
    }

    @Test
    @DisplayName("non-last unknown paths use help rather than replacing a leaf key site")
    void avoidsEditingKeySitesForNonLastUnknownSegments() {
        final Span keySite = Span.of(0, 6, 10);
        final Definition definition = Definition.builder(ConfigPath.of("servr", "port"), IntegerValue.of(1))
                .layer(USER)
                .keySite(keySite)
                .build();
        final ConfigSchema schema = ConfigSchema.builder()
                .table("server", table -> table.key("port", ValueTypes.integer()))
                .build();

        final ValidationResult result = schema.validate(resolve(definition));

        assertAll(
                () -> assertThat(result.diagnostics().codeIds()).containsExactly("AN1040"),
                () -> assertThat(result.diagnostics().get(0).suggestions()).isEmpty(),
                () -> assertThat(result.diagnostics().get(0).notes())
                        .extracting(note -> note.message().toPlainString())
                        .containsExactly("a key with a similar name exists: `server`"));
    }

    /**
     * Resolves one exact key and value.
     *
     * @param key exact key
     * @param value value
     * @return resolved configuration
     */
    @NotNull
    private static ResolvedConfig config(@NotNull final String key,
            @NotNull final de.splatgames.aether.nodes.kit.config.value.ConfigValue value
    ) {
        return LayeredConfig.builder()
                .set(USER, ConfigPath.of(key), value, null)
                .build()
                .resolve()
                .configOrThrow();
    }

    /**
     * Resolves one definition while preserving its source metadata.
     *
     * @param definition source definition
     * @return resolved configuration
     */
    @NotNull
    private static ResolvedConfig resolve(@NotNull final Definition definition) {
        return LayeredConfig.builder().define(definition).build().resolve().configOrThrow();
    }
}
