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

package de.splatgames.aether.nodes.wasm;

import de.splatgames.aether.nodes.wasm.binary.BuildId;
import de.splatgames.aether.nodes.wasm.binary.CustomPlacement;
import de.splatgames.aether.nodes.wasm.binary.DebugOptions;
import de.splatgames.aether.nodes.wasm.binary.WasmBinary;
import de.splatgames.aether.nodes.wasm.code.BlockType;
import de.splatgames.aether.nodes.wasm.decode.WasmReader;
import de.splatgames.aether.nodes.wasm.decode.module.DecodedModule;
import de.splatgames.aether.nodes.wasm.feature.WasmFeature;
import de.splatgames.aether.nodes.wasm.feature.WasmFeatures;
import de.splatgames.aether.nodes.wasm.handle.TypeHandle;
import de.splatgames.aether.nodes.wasm.type.FieldType;
import de.splatgames.aether.nodes.wasm.type.FuncType;
import de.splatgames.aether.nodes.wasm.type.GlobalType;
import de.splatgames.aether.nodes.wasm.type.Limits;
import de.splatgames.aether.nodes.wasm.type.MemoryType;
import de.splatgames.aether.nodes.wasm.type.Mutability;
import de.splatgames.aether.nodes.wasm.type.NumType;
import de.splatgames.aether.nodes.wasm.type.RefType;
import de.splatgames.aether.nodes.wasm.type.StorageType;
import de.splatgames.aether.nodes.wasm.type.StructType;
import de.splatgames.aether.nodes.wasm.type.TableType;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.HexFormat;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies builder-generated debug and provenance sections.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class WasmModuleBuilderDebugTest {

    /**
     * Probe module without generated custom sections.
     */
    private static final String PROBE_PREFIX =
            "0061736d01000000010a0260017f0060017f017f02140203656e76036c6f67000003656e760167037f0003020101040401700001"
                    + "05030100010d030100000606017f0041000b0a0a010802017e027f20000b";

    /**
     * Complete probed name custom section.
     */
    private static final String PROBE_NAME =
            "004d046e616d650002016d0110020007656e762e6c6f6701046d61696e020901010201017803017905060100037461620606010003"
                    + "6d656d070e020005656e762e670104676c6f620b050100026578";

    @Test
    @DisplayName("standard and extended names match the 161-byte independent golden")
    void writesNameSectionGolden() {
        final WasmBinary binary = probeBuilder()
                .debug(DebugOptions.none()
                        .withNames(true)
                        .withExtendedNames(true)
                        .withModuleName("m"))
                .build();
        final DecodedModule decoded = WasmReader.read(binary.bytes(), WasmFeatures.wasm3()).moduleOrThrow();

        assertAll(
                () -> assertThat(HexFormat.of().formatHex(binary.bytes()))
                        .isEqualTo(PROBE_PREFIX + PROBE_NAME),
                () -> assertThat(ChicoryOracle.validationError(binary.bytes())).isNull(),
                () -> assertThat(decoded.names().moduleName()).isEqualTo("m"),
                () -> assertThat(decoded.names().functionNames().find(0)).isEqualTo("env.log"),
                () -> assertThat(decoded.names().functionNames().find(1)).isEqualTo("main"),
                () -> assertThat(decoded.names().localNames().find(1).find(1)).isEqualTo("x"),
                () -> assertThat(decoded.names().localNames().find(1).find(3)).isEqualTo("y"),
                () -> assertThat(decoded.names().tableNames().find(0)).isEqualTo("tab"),
                () -> assertThat(decoded.names().memoryNames().find(0)).isEqualTo("mem"),
                () -> assertThat(decoded.names().globalNames().find(0)).isEqualTo("env.g"),
                () -> assertThat(decoded.names().globalNames().find(1)).isEqualTo("glob"),
                () -> assertThat(decoded.names().tagNames().find(0)).isEqualTo("ex"));
    }

    @Test
    @DisplayName("omits an unpaired-surrogate debug name without preventing the build")
    void omitsMalformedDebugNames() {
        final WasmModuleBuilder builder = WasmModuleBuilder.create();
        builder.function("bad\uD800", FuncType.empty(), code -> code.newLocal(NumType.I32, "local\uDC00"));
        final WasmBinary binary = builder.debug(DebugOptions.none().withNames(true)).build();
        final DecodedModule decoded = decode(binary);

        assertAll(
                () -> assertThat(ChicoryOracle.validationError(binary.bytes())).isNull(),
                () -> assertThat(decoded.names()).isNull());
    }

    @Test
    @DisplayName("standard and extended name switches write their independent subsection sets")
    void separatesStandardAndExtendedNameSubsections() {
        final DecodedModule standard = decode(probeBuilder()
                .debug(DebugOptions.none().withNames(true))
                .build());
        final DecodedModule extended = decode(probeBuilder()
                .debug(DebugOptions.none().withExtendedNames(true))
                .build());

        assertAll(
                () -> assertThat(standard.names().functionNames().size()).isPositive(),
                () -> assertThat(standard.names().tableNames().size()).isZero(),
                () -> assertThat(standard.names().memoryNames().size()).isZero(),
                () -> assertThat(standard.names().globalNames().size()).isZero(),
                () -> assertThat(extended.names().functionNames().size()).isZero(),
                () -> assertThat(extended.names().typeNames().size()).isZero(),
                () -> assertThat(extended.names().tagNames().size()).isZero(),
                () -> assertThat(extended.names().tableNames().find(0)).isEqualTo("tab"),
                () -> assertThat(extended.names().memoryNames().find(0)).isEqualTo("mem"),
                () -> assertThat(extended.names().globalNames().find(0)).isEqualTo("env.g"));
    }

    @Test
    @DisplayName("producers, source URL and content id match the 286-byte independent golden")
    void writesProvenanceGolden() {
        final WasmBinary binary = probeBuilder()
                .debug(DebugOptions.none()
                        .withNames(true)
                        .withExtendedNames(true)
                        .withModuleName("m")
                        .withProducer("language", "Tiny", "1.0")
                        .withProducer("processed-by", "aether-nodes", "0.1.0")
                        .withSourceMappingUrl("app.wasm.map")
                        .withBuildId(new BuildId.Content()))
                .build();
        final DecodedModule decoded = WasmReader.read(binary.bytes(), WasmFeatures.wasm3()).moduleOrThrow();
        final String expected = PROBE_PREFIX + PROBE_NAME
                + "003f0970726f64756365727302086c616e6775616765010454696e7903312e300c70726f6365737365642d6279010c616574"
                + "6865722d6e6f64657305302e312e30"
                + "001e10736f757263654d617070696e6755524c0c6170702e7761736d2e6d6170"
                + "001a086275696c645f6964103f5ef39aaf97872af014844b6b38184e";

        assertAll(
                () -> assertThat(HexFormat.of().formatHex(binary.bytes())).isEqualTo(expected),
                () -> assertThat(binary.bytes()).hasSize(286),
                () -> assertThat(ChicoryOracle.validationError(binary.bytes())).isNull(),
                () -> assertThat(decoded.producers().entries("language")).singleElement()
                        .satisfies(entry -> assertThat(entry.name()).isEqualTo("Tiny")),
                () -> assertThat(decoded.sourceMappingUrl()).isEqualTo("app.wasm.map"),
                () -> assertThat(decoded.buildId())
                        .containsExactly(HexFormat.of().parseHex("3f5ef39aaf97872af014844b6b38184e")));
    }

    @Test
    @DisplayName("an empty module content id hashes the final zero placeholder")
    void hashesEmptyModuleGolden() {
        final byte[] bytes = WasmModuleBuilder.create()
                .debug(DebugOptions.none().withBuildId(new BuildId.Content()))
                .build()
                .bytes();

        assertThat(HexFormat.of().formatHex(bytes)).isEqualTo(
                "0061736d01000000001a086275696c645f696410d7d3f6f2f5148d6e473a3f64d0064699");
    }

    @Test
    @DisplayName("content ids are deterministic and change with covered metadata")
    void contentIdsCoverFinalModule() {
        final DebugOptions baseline = DebugOptions.none()
                .withNames(true)
                .withModuleName("a")
                .withSourceMappingUrl("one")
                .withProducer("sdk", "A", "1");
        final byte[] first = contentId(baseline);
        final byte[] equal = contentId(baseline);
        final byte[] changedName = contentId(baseline.withModuleName("b"));
        final byte[] changedUrl = contentId(baseline.withSourceMappingUrl("two"));
        final byte[] changedProducer = contentId(baseline.withProducer("sdk", "A", "2"));
        final byte[] bodyOne = bodyContentId(1);
        final byte[] bodyTwo = bodyContentId(2);

        assertAll(
                () -> assertThat(equal).containsExactly(first),
                () -> assertThat(changedName).isNotEqualTo(first),
                () -> assertThat(changedUrl).isNotEqualTo(first),
                () -> assertThat(changedProducer).isNotEqualTo(first),
                () -> assertThat(bodyTwo).isNotEqualTo(bodyOne));
    }

    @Test
    @DisplayName("explicit one-byte and two-byte-length build ids round trip")
    void writesExplicitIds() {
        final byte[] longId = new byte[200];
        longId[199] = 7;
        final DecodedModule one = decode(WasmModuleBuilder.create()
                .debug(DebugOptions.none().withBuildId(new BuildId.Explicit(new byte[]{9})))
                .build());
        final DecodedModule many = decode(WasmModuleBuilder.create()
                .debug(DebugOptions.none().withBuildId(new BuildId.Explicit(longId)))
                .build());

        assertAll(
                () -> assertThat(one.buildId()).containsExactly(9),
                () -> assertThat(many.buildId()).containsExactly(longId),
                () -> assertThat(many.customSections().getLast().payload()[0]).isEqualTo((byte) 0xC8),
                () -> assertThat(many.customSections().getLast().payload()[1]).isEqualTo((byte) 0x01));
    }

    @Test
    @DisplayName("debug is last-call-wins and omits an empty name model")
    void replacesOptionsAndOmitsEmptyNames() {
        final WasmModuleBuilder builder = WasmModuleBuilder.create();
        builder.debug(DebugOptions.none().withNames(true).withModuleName("first"));
        builder.debug(DebugOptions.none().withNames(true).withModuleName("second"));
        final DecodedModule replaced = decode(builder.build());
        final DecodedModule empty = decode(WasmModuleBuilder.create()
                .debug(DebugOptions.none().withNames(true))
                .build());

        assertAll(
                () -> assertThat(replaced.names().moduleName()).isEqualTo("second"),
                () -> assertThat(empty.names()).isNull(),
                () -> assertThat(empty.customSections()).isEmpty());
    }

    @Test
    @DisplayName("a module name is emitted only when standard names are requested")
    void emitsModuleNameOnlyWithStandardNames() {
        final DebugOptions options = DebugOptions.none().withModuleName("configured");
        final DecodedModule decoded = decode(WasmModuleBuilder.create().debug(options).build());

        assertAll(
                () -> assertThat(options.moduleName()).isEqualTo("configured"),
                () -> assertThat(decoded.names()).isNull(),
                () -> assertThat(decoded.customSections()).isEmpty());
    }

    @Test
    @DisplayName("generated trailer follows user last sections in fixed order")
    void appendsFixedTrailerAfterUserSections() {
        final WasmModuleBuilder builder = WasmModuleBuilder.create();
        builder.customSection("user", CustomPlacement.LAST, new byte[]{1});
        builder.function("f", FuncType.empty(), code -> {
        });
        final DecodedModule decoded = decode(builder
                .debug(DebugOptions.none()
                        .withNames(true)
                        .withProducer("sdk", "A", "1")
                        .withSourceMappingUrl("map")
                        .withBuildId(new BuildId.Explicit(new byte[]{1})))
                .build());

        assertThat(decoded.customSections())
                .extracting(section -> section.name())
                .containsExactly("user", "name", "producers", "sourceMappingURL", "build_id");
    }

    @Test
    @DisplayName("always-data-count writes zero and requires bulk memory at debug time")
    void controlsUnconditionalDataCount() {
        final byte[] bytes = WasmModuleBuilder.create()
                .debug(DebugOptions.none().withAlwaysDataCount(true))
                .build()
                .bytes();
        final WasmModuleBuilder unsupported = WasmModuleBuilder.create(
                WasmFeatures.wasm3().without(WasmFeature.BULK_MEMORY));

        assertAll(
                () -> assertThat(HexFormat.of().formatHex(bytes)).isEqualTo("0061736d010000000c0100"),
                () -> assertThatThrownBy(() -> unsupported.debug(
                        DebugOptions.none().withAlwaysDataCount(true)))
                        .isInstanceOf(WasmBuildException.class)
                        .hasMessage("an unconditional data-count section requires the BULK_MEMORY feature"));
    }

    @Test
    @DisplayName("always-data-count writes a data count for code with no data-index instruction")
    void writesDataCountWithoutDataIndexUse() {
        final WasmModuleBuilder builder = WasmModuleBuilder.create();
        builder.function("f", FuncType.empty(), code -> code.nop());
        final DecodedModule decoded = decode(builder.debug(DebugOptions.none().withAlwaysDataCount(true)).build());

        assertAll(
                () -> assertThat(decoded.dataCount()).isZero(),
                () -> assertThat(HexFormat.of().formatHex(decoded.encode())).contains("0c0100"));
    }

    @Test
    @DisplayName("debug checks lifecycle and ownership before validating its argument")
    @SuppressWarnings("NullAway")
    void checksLifecycleAndOwnership() throws InterruptedException {
        final WasmModuleBuilder built = WasmModuleBuilder.create();
        built.build();
        final WasmModuleBuilder owner = WasmModuleBuilder.create();
        final AtomicReference<Throwable> failure = new AtomicReference<>();
        final Thread foreign = new Thread(() -> {
            try {
                owner.debug(null);
            } catch (final Throwable throwable) {
                failure.set(throwable);
            }
        }, "debug-foreign");
        foreign.start();
        foreign.join(60_000);

        assertAll(
                () -> assertThat(foreign.isAlive()).isFalse(),
                () -> assertThatIllegalStateException().isThrownBy(() -> built.debug(null))
                        .withMessage("the module was already built"),
                () -> assertThat(failure.get()).isInstanceOf(WasmBuildException.class)
                        .hasMessageContaining("debug was called on thread debug-foreign"),
                () -> assertThatNullPointerException().isThrownBy(() -> owner.debug(null))
                        .withMessage("options"));
    }

    @Test
    @DisplayName("writes only explicit reserved names at canonical type indices")
    void writesReservedTypeNames() {
        final WasmModuleBuilder builder = WasmModuleBuilder.create();
        builder.functionType(FuncType.empty());
        builder.recGroup(group -> {
            final TypeHandle node = group.reserve("node");
            final TypeHandle leaf = group.reserve("leaf");
            group.define(node, true, List.of(), new StructType(List.of()));
            group.define(leaf, true, List.of(), new StructType(List.of(
                    new FieldType(new StorageType.Value(NumType.I32), Mutability.CONST))));
        });
        final DecodedModule decoded = decode(builder
                .debug(DebugOptions.none().withNames(true))
                .build());

        assertAll(
                () -> assertThat(decoded.names().typeNames().size()).isEqualTo(2),
                () -> assertThat(decoded.names().typeNames().find(0)).isNull(),
                () -> assertThat(decoded.names().typeNames().find(1)).isEqualTo("node"),
                () -> assertThat(decoded.names().typeNames().find(2)).isEqualTo("leaf"));
    }

    @Test
    @DisplayName("an aliased recursive type group does not add a second type name")
    void omitsAliasedRecursiveGroupNames() {
        final WasmModuleBuilder builder = WasmModuleBuilder.create();
        builder.recGroup(group -> {
            final TypeHandle first = group.reserve("first");
            group.define(first, true, List.of(), new StructType(List.of()));
        });
        builder.recGroup(group -> {
            final TypeHandle alias = group.reserve("alias");
            group.define(alias, true, List.of(), new StructType(List.of()));
        });
        final DecodedModule decoded = decode(builder.debug(DebugOptions.none().withNames(true)).build());

        assertAll(
                () -> assertThat(decoded.names().typeNames().size()).isEqualTo(1),
                () -> assertThat(decoded.names().typeNames().find(0)).isEqualTo("first"),
                () -> assertThat(decoded.names().typeNames().find(1)).isNull());
    }

    @Test
    @DisplayName("branch hints remain independent from disabled debug options")
    void preservesBranchHints() {
        final WasmModuleBuilder module = WasmModuleBuilder.create();
        module.function("f", FuncType.empty(), code -> code.block(
                BlockType.empty(), block -> block.i32Const(0).branchHint(true).brIf(block.breakLabel())));
        module.debug(DebugOptions.none());
        final DecodedModule decoded = decode(module.build());

        assertThat(decoded.customSections())
                .extracting(section -> section.name())
                .containsExactly("metadata.code.branch_hint");
    }

    /**
     * Builds the independently probed import, declaration and local shape.
     *
     * @return unfinished module builder
     */
    @NotNull
    private static WasmModuleBuilder probeBuilder() {
        final WasmModuleBuilder module = WasmModuleBuilder.create();
        final FuncType logType = FuncType.of(List.of(NumType.I32), List.of());
        final FuncType mainType = FuncType.of(List.of(NumType.I32), List.of(NumType.I32));
        module.importFunction("env", "log", logType);
        module.importGlobal("env", "g", new GlobalType(NumType.I32, Mutability.CONST));
        module.table("tab", new TableType(RefType.FUNCREF, Limits.of(1)));
        module.memory("mem", new MemoryType(Limits.of(1)));
        module.tag("ex", logType);
        module.global("glob", new GlobalType(NumType.I32, Mutability.CONST), init -> init.i32Const(0));
        module.function("main", mainType, code -> {
            code.newLocal(NumType.I64, "x");
            code.newLocal(NumType.I32, null);
            code.newLocal(NumType.I32, "y");
            code.localGet(code.param(0));
        });
        return module;
    }

    /**
     * Builds one constant body under a content-id policy.
     *
     * @param value constant body value
     * @return fresh content identifier
     */
    private static byte @NotNull [] bodyContentId(final int value) {
        final WasmModuleBuilder builder = WasmModuleBuilder.create();
        builder.function("f", FuncType.empty(), code -> code.i32Const(value).drop());
        return decode(builder
                .debug(DebugOptions.none().withBuildId(new BuildId.Content()))
                .build()).buildId();
    }

    /**
     * Builds an empty module with a content id and returns its decoded id.
     *
     * @param options metadata covered by the content id
     * @return fresh sixteen-byte id
     */
    private static byte @NotNull [] contentId(@NotNull final DebugOptions options) {
        return decode(WasmModuleBuilder.create()
                .debug(options.withBuildId(new BuildId.Content()))
                .build()).buildId();
    }

    /**
     * Decodes one builder result under the complete feature set.
     *
     * @param binary built module
     * @return successfully decoded module
     */
    @NotNull
    private static DecodedModule decode(@NotNull final WasmBinary binary) {
        return WasmReader.read(binary.bytes(), WasmFeatures.wasm3()).moduleOrThrow();
    }
}
