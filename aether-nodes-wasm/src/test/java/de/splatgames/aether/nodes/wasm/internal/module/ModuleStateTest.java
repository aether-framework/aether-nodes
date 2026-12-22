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

package de.splatgames.aether.nodes.wasm.internal.module;

import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.wasm.ChicoryOracle;
import de.splatgames.aether.nodes.wasm.DeferredFunction;
import de.splatgames.aether.nodes.wasm.WasmBuildException;
import de.splatgames.aether.nodes.wasm.binary.CustomPlacement;
import de.splatgames.aether.nodes.wasm.binary.FunctionLayout;
import de.splatgames.aether.nodes.wasm.binary.WasmBinary;
import de.splatgames.aether.nodes.wasm.code.CodeBuilder;
import de.splatgames.aether.nodes.wasm.feature.WasmFeature;
import de.splatgames.aether.nodes.wasm.feature.WasmFeatures;
import de.splatgames.aether.nodes.wasm.handle.DataHandle;
import de.splatgames.aether.nodes.wasm.handle.FuncHandle;
import de.splatgames.aether.nodes.wasm.handle.GlobalHandle;
import de.splatgames.aether.nodes.wasm.handle.MemoryHandle;
import de.splatgames.aether.nodes.wasm.handle.TableHandle;
import de.splatgames.aether.nodes.wasm.handle.TypeHandle;
import de.splatgames.aether.nodes.wasm.type.AbsHeapType;
import de.splatgames.aether.nodes.wasm.type.AddressType;
import de.splatgames.aether.nodes.wasm.type.ArrayType;
import de.splatgames.aether.nodes.wasm.type.FieldType;
import de.splatgames.aether.nodes.wasm.type.FuncType;
import de.splatgames.aether.nodes.wasm.type.GlobalType;
import de.splatgames.aether.nodes.wasm.type.HeapType;
import de.splatgames.aether.nodes.wasm.type.Limits;
import de.splatgames.aether.nodes.wasm.type.MemoryType;
import de.splatgames.aether.nodes.wasm.type.Mutability;
import de.splatgames.aether.nodes.wasm.type.NumType;
import de.splatgames.aether.nodes.wasm.type.RefType;
import de.splatgames.aether.nodes.wasm.type.StorageType;
import de.splatgames.aether.nodes.wasm.type.StructType;
import de.splatgames.aether.nodes.wasm.type.TableType;
import de.splatgames.aether.nodes.wasm.type.ValType;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HexFormat;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

/**
 * Verifies module lifecycle, import freezing, body concurrency and automatic sections.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ModuleStateTest {

    @Test
    @DisplayName("allows imports after deferred declaration but freezes them when a body starts")
    void freezesImportsAtFirstBody() {
        final ModuleState state = new ModuleState(WasmFeatures.wasm3());
        final DeferredFunction deferred = state.deferredFunction("f", FuncType.empty());
        state.importFunction("env", "before", FuncType.empty());
        deferred.encode(body -> {
        });

        assertThatThrownBy(() -> state.importFunction("env", "after", FuncType.empty()))
                .isInstanceOf(WasmBuildException.class)
                .hasMessage("cannot import env.after: imports are frozen since the body of function $f"
                        + " started encoding");
        final WasmBinary binary = state.build();
        assertThat(binary.functions()).singleElement()
                .extracting(FunctionLayout::functionIndex)
                .isEqualTo(1);
    }

    @Test
    @DisplayName("typed declarations retain an aliased recursion-group function identity")
    void declaresFunctionsByAliasedTypeHandle() {
        final ModuleState state = new ModuleState(WasmFeatures.wasm3());
        final List<TypeHandle> original = recursiveMethodGroup(state);
        final List<TypeHandle> alias = recursiveMethodGroup(state);
        final TypeHandle originalStructure = original.get(0);
        final TypeHandle originalMethod = original.get(1);
        final TypeHandle aliasMethod = alias.get(1);
        final FuncHandle imported = state.importFunction("env", "method", aliasMethod);
        final DeferredFunction deferred = state.deferredFunction("deferred", aliasMethod);
        final FuncHandle immediate = state.function("immediate", aliasMethod, body -> {
        });
        deferred.encode(body -> body.refFunc(deferred.handle()).structNew(originalStructure).drop());

        final WasmBinary binary = state.build();

        assertAll(
                () -> assertThat(state.typeIndex(aliasMethod)).isEqualTo(state.typeIndex(originalMethod)),
                () -> assertThat(state.functionTypeHandle(imported)).isSameAs(aliasMethod),
                () -> assertThat(state.functionTypeHandle(deferred.handle())).isSameAs(aliasMethod),
                () -> assertThat(state.functionTypeHandle(immediate)).isSameAs(aliasMethod),
                () -> assertThat(ChicoryOracle.validationError(binary.bytes())).isNull());
    }

    @Test
    @DisplayName("typed declarations reject non-function, foreign and open type handles")
    void rejectsInvalidTypedFunctionDeclarations() {
        final ModuleState state = new ModuleState(WasmFeatures.wasm3());
        final TypeHandle structure = state.recGroup(group -> {
            final TypeHandle handle = group.reserve("structure");
            group.define(handle, true, List.of(), new StructType(List.of()));
        }).getFirst();
        final TypeHandle array = defineArray(state, "array", NumType.I32);

        assertAll(
                () -> assertThatThrownBy(() -> state.function("immediate", structure, body -> {
                        }))
                        .isInstanceOf(WasmBuildException.class)
                        .hasMessage("function $immediate needs a function type, but type $structure is a struct type"),
                () -> assertThatThrownBy(() -> state.deferredFunction("deferred", structure))
                        .isInstanceOf(WasmBuildException.class)
                        .hasMessage("function $deferred needs a function type, but type $structure is a struct type"),
                () -> assertThatThrownBy(() -> state.importFunction("env", "member", structure))
                        .isInstanceOf(WasmBuildException.class)
                        .hasMessage("imported function env.member needs a function type, but type $structure"
                                + " is a struct type"),
                () -> assertThatThrownBy(() -> state.function("array", array, body -> {
                        }))
                        .isInstanceOf(WasmBuildException.class)
                        .hasMessage("function $array needs a function type, but type $array is an array type"));

        final ModuleState owner = new ModuleState(WasmFeatures.wasm3());
        final TypeHandle foreign = owner.functionType(FuncType.empty());
        assertAll(
                () -> assertForeignType(() -> state.function("immediate", foreign, body -> {
                })),
                () -> assertForeignType(() -> state.deferredFunction("deferred", foreign)),
                () -> assertForeignType(() -> state.importFunction("env", "foreign", foreign)));

        state.recGroup(group -> {
            final TypeHandle open = group.reserve("open");
            assertAll(
                    () -> assertOpenType(() -> state.function("immediate", open, body -> {
                    })),
                    () -> assertOpenType(() -> state.deferredFunction("deferred", open)),
                    () -> assertOpenType(() -> state.importFunction("env", "open", open)));
            group.define(open, true, List.of(), FuncType.empty());
        });
    }

    @Test
    @DisplayName("typed imports freeze when body encoding starts")
    void freezesTypedImportsAtFirstBody() {
        final ModuleState state = new ModuleState(WasmFeatures.wasm3());
        final TypeHandle type = state.functionType(FuncType.empty());
        final DeferredFunction deferred = state.deferredFunction("f", type);
        state.importFunction("env", "before", type);
        deferred.encode(body -> {
        });

        assertThatThrownBy(() -> state.importFunction("env", "after", type))
                .isInstanceOf(WasmBuildException.class)
                .hasMessage("cannot import env.after: imports are frozen since the body of function $f"
                        + " started encoding");
    }

    @Test
    @DisplayName("registers nested globals before the enclosing global initializer")
    void registersNestedGlobalsFirst() {
        final ModuleState state = new ModuleState(WasmFeatures.wasm3());
        final AtomicReference<GlobalHandle> inner = new AtomicReference<>();
        state.global("outer", new GlobalType(NumType.I32, Mutability.CONST), expression -> {
            inner.set(state.global(
                    "inner", new GlobalType(NumType.I32, Mutability.CONST), nested -> nested.i32Const(1)));
            expression.globalGet(inner.get());
        });

        final WasmBinary binary = state.build();

        assertAll(
                () -> assertThat(hex(binary.bytes()))
                        .isEqualTo("0061736d01000000060b027f0041010b7f0023000b"),
                () -> assertThat(ChicoryOracle.validationError(binary.bytes())).isNull());
    }

    @Test
    @DisplayName("enforces missing feature gates across module declarations")
    void enforcesModuleDeclarationFeatureGates() {
        final ModuleState memory64 = new ModuleState(WasmFeatures.wasm2());
        final ModuleState table64 = new ModuleState(WasmFeatures.wasm2());
        final ModuleState secondMemory = new ModuleState(WasmFeatures.wasm1());
        final ModuleState secondTable = new ModuleState(WasmFeatures.wasm1());
        final ModuleState passiveData = new ModuleState(WasmFeatures.wasm1());
        final ModuleState passiveElements = new ModuleState(WasmFeatures.wasm1());
        final ModuleState declarativeElements = new ModuleState(WasmFeatures.wasm1());
        final ModuleState tag = new ModuleState(WasmFeatures.wasm2());
        final ModuleState importedTag = new ModuleState(WasmFeatures.wasm2());
        final ModuleState mutableImport = new ModuleState(WasmFeatures.wasm1().without(WasmFeature.MUTABLE_GLOBALS));
        secondMemory.memory("first", new MemoryType(Limits.of(0)));
        secondTable.table("first", new TableType(RefType.FUNCREF, Limits.of(0)));

        assertAll(
                () -> assertThatThrownBy(() -> memory64.memory(
                                "memory", new MemoryType(Limits.of(AddressType.I64, 0))))
                        .isInstanceOf(WasmBuildException.class)
                        .hasMessageContaining("requires the MEMORY64 feature"),
                () -> assertThatThrownBy(() -> table64.table(
                                "table", new TableType(RefType.FUNCREF, Limits.of(AddressType.I64, 0))))
                        .isInstanceOf(WasmBuildException.class)
                        .hasMessageContaining("requires the MEMORY64 feature"),
                () -> assertThatThrownBy(() -> secondMemory.memory("second", new MemoryType(Limits.of(0))))
                        .isInstanceOf(WasmBuildException.class)
                        .hasMessageContaining("requires the MULTI_MEMORY feature"),
                () -> assertThatThrownBy(() -> secondTable.table(
                                "second", new TableType(RefType.FUNCREF, Limits.of(0))))
                        .isInstanceOf(WasmBuildException.class)
                        .hasMessageContaining("requires the REFERENCE_TYPES feature"),
                () -> assertThatThrownBy(() -> passiveData.passiveData(new byte[0]))
                        .isInstanceOf(WasmBuildException.class)
                        .hasMessageContaining("requires the BULK_MEMORY feature"),
                () -> assertThatThrownBy(() -> passiveElements.passiveElements(RefType.FUNCREF, List.of()))
                        .isInstanceOf(WasmBuildException.class)
                        .hasMessageContaining("requires the BULK_MEMORY feature"),
                () -> assertThatThrownBy(() -> declarativeElements.declarativeElements(List.of()))
                        .isInstanceOf(WasmBuildException.class)
                        .hasMessageContaining("requires the REFERENCE_TYPES feature"),
                () -> assertThatThrownBy(() -> tag.tag("tag", FuncType.empty()))
                        .isInstanceOf(WasmBuildException.class)
                        .hasMessageContaining("requires the EXCEPTIONS feature"),
                () -> assertThatThrownBy(() -> importedTag.importTag("env", "tag", FuncType.empty()))
                        .isInstanceOf(WasmBuildException.class)
                        .hasMessageContaining("requires the EXCEPTIONS feature"),
                () -> assertThatThrownBy(() -> mutableImport.importGlobal("env", "global",
                                new GlobalType(NumType.I32, Mutability.VAR)))
                        .isInstanceOf(WasmBuildException.class)
                        .hasMessageContaining("requires the MUTABLE_GLOBALS feature"));
    }

    @Test
    @DisplayName("rejects defined globals in table initializer expressions")
    void rejectsDefinedGlobalInTableInitializer() {
        final ModuleState state = new ModuleState(WasmFeatures.wasm3());
        final GlobalHandle defined = state.global(
                "defined", new GlobalType(NumType.I32, Mutability.CONST), expression -> expression.i32Const(0));

        assertThatThrownBy(() -> state.table(
                        "table", new TableType(RefType.FUNCREF, Limits.of(0)),
                        expression -> expression.globalGet(defined)))
                .isInstanceOf(WasmBuildException.class)
                .hasMessage("the initializer of table $table may read only imported globals, but global $defined"
                        + " is defined in the module");
    }

    @Test
    @DisplayName("produces identical bytes for sequential and forced concurrent deferred bodies")
    void concurrentBodiesAreDeterministic() throws InterruptedException {
        final byte[] sequential = buildDeferredBodies(false);
        final byte[] concurrent = buildDeferredBodies(true);

        assertThat(concurrent).containsExactly(sequential);
        assertThat(ChicoryOracle.validationError(concurrent)).isNull();
    }

    @Test
    @DisplayName("reports an open recursion-group handle while a deferred body encodes")
    void resolvesOpenGroupHandlesUnderTheModuleLock() throws InterruptedException {
        final ModuleState state = new ModuleState(WasmFeatures.wasm3());
        final DeferredFunction deferred = state.deferredFunction("body", FuncType.empty());
        final CountDownLatch bodyEntered = new CountDownLatch(1);
        final CountDownLatch handleReserved = new CountDownLatch(1);
        final CountDownLatch lookupFinished = new CountDownLatch(1);
        final AtomicReference<TypeHandle> reserved = new AtomicReference<>();
        final AtomicReference<Throwable> lookupFailure = new AtomicReference<>();
        final AtomicReference<Throwable> workerFailure = new AtomicReference<>();
        final Thread worker = new Thread(() -> {
            try {
                deferred.encode(body -> {
                    bodyEntered.countDown();
                    try {
                        if (!handleReserved.await(60, TimeUnit.SECONDS)) {
                            throw new AssertionError("type reservation latch did not open");
                        }
                        try {
                            body.newLocal(
                                    new RefType(true, new HeapType.Indexed(
                                            Objects.requireNonNull(reserved.get(), "reserved"))), "local");
                        } catch (final Throwable failure) {
                            lookupFailure.set(failure);
                        } finally {
                            lookupFinished.countDown();
                        }
                    } catch (final InterruptedException exception) {
                        Thread.currentThread().interrupt();
                        throw new AssertionError("body worker was interrupted", exception);
                    }
                });
            } catch (final Throwable failure) {
                workerFailure.set(failure);
            }
        }, "open-group-body");
        worker.start();
        assertThat(bodyEntered.await(60, TimeUnit.SECONDS)).isTrue();

        state.recGroup(group -> {
            final TypeHandle handle = group.reserve("open");
            reserved.set(handle);
            handleReserved.countDown();
            try {
                assertThat(lookupFinished.await(60, TimeUnit.SECONDS)).isTrue();
            } catch (final InterruptedException exception) {
                Thread.currentThread().interrupt();
                throw new AssertionError("owner was interrupted", exception);
            }
            group.define(handle, true, List.of(), FuncType.empty());
        });
        worker.join(60_000);

        assertAll(
                () -> assertThat(worker.isAlive()).isFalse(),
                () -> assertThat(workerFailure.get()).isNull(),
                () -> assertThat(lookupFailure.get())
                        .isInstanceOf(WasmBuildException.class)
                        .hasMessage("type $open is not defined yet: its recursion group is still open"),
                () -> assertThat(ChicoryOracle.validationError(state.build().bytes())).isNull());
    }

    @Test
    @DisplayName("reports an encoding body during build and rejects its completion after build")
    void buildRacesWithEncodingBodyDeterministically() {
        assertTimeoutPreemptively(Duration.ofSeconds(60), () -> {
            final ModuleState state = new ModuleState(WasmFeatures.wasm3());
            final DeferredFunction deferred = state.deferredFunction("held", FuncType.empty());
            final CountDownLatch entered = new CountDownLatch(1);
            final CountDownLatch release = new CountDownLatch(1);
            final AtomicReference<Throwable> workerFailure = new AtomicReference<>();
            final Thread worker = new Thread(() -> {
                try {
                    deferred.encode(body -> {
                        entered.countDown();
                        try {
                            if (!release.await(60, TimeUnit.SECONDS)) {
                                throw new AssertionError("release latch did not open");
                            }
                        } catch (final InterruptedException exception) {
                            Thread.currentThread().interrupt();
                            throw new AssertionError("worker was interrupted", exception);
                        }
                    });
                } catch (final Throwable failure) {
                    workerFailure.set(failure);
                }
            }, "held-body");
            worker.start();
            assertThat(entered.await(60, TimeUnit.SECONDS)).isTrue();

            assertThatThrownBy(state::build)
                    .isInstanceOf(WasmBuildException.class)
                    .hasMessage("function $held is still being encoded");
            release.countDown();
            worker.join(60_000);

            assertAll(
                    () -> assertThat(worker.isAlive()).isFalse(),
                    () -> assertThat(workerFailure.get()).isInstanceOf(IllegalStateException.class)
                            .hasMessage("the module was built while the body of function $held was being encoded"),
                    () -> assertThatThrownBy(state::build)
                            .isInstanceOf(IllegalStateException.class)
                            .hasMessage("the module was already built"));
        });
    }

    @Test
    @DisplayName("spends the module when build is called reentrantly from a body")
    void reentrantBuildSpendsModule() {
        final ModuleState state = new ModuleState(WasmFeatures.wasm3());

        assertThatThrownBy(() -> state.function("f", FuncType.empty(), body -> state.build()))
                .isInstanceOf(WasmBuildException.class)
                .hasMessage("function $f is still being encoded");
        assertThatThrownBy(() -> state.memory("m", new MemoryType(Limits.of(0))))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("the module was already built");
    }

    @Test
    @DisplayName("rejects declaration callbacks that build their module reentrantly")
    void rejectsReentrantBuildFromDeclarationCallbacks() {
        final ModuleState recursion = new ModuleState(WasmFeatures.wasm3());
        final ModuleState global = new ModuleState(WasmFeatures.wasm3());
        final ModuleState table = new ModuleState(WasmFeatures.wasm3());
        final ModuleState data = new ModuleState(WasmFeatures.wasm3());
        final ModuleState elements = new ModuleState(WasmFeatures.wasm3());
        final ModuleState passive = new ModuleState(WasmFeatures.wasm3());
        final MemoryHandle memory = data.memory("memory", new MemoryType(Limits.of(0)));
        final TableHandle elementTable = elements.table("table", new TableType(RefType.FUNCREF, Limits.of(0)));
        final FuncHandle elementFunction = elements.function("function", FuncType.empty(), body -> {
        });

        assertAll(
                () -> assertThatThrownBy(() -> recursion.recGroup(group -> recursion.build()))
                        .isInstanceOf(IllegalStateException.class)
                        .hasMessage("the module was already built"),
                () -> assertThatThrownBy(() -> global.global(
                                "global", new GlobalType(NumType.I32, Mutability.CONST), expression -> {
                                    global.build();
                                    expression.i32Const(1);
                                }))
                        .isInstanceOf(IllegalStateException.class)
                        .hasMessage("the module was already built"),
                () -> assertThatThrownBy(() -> table.table(
                                "table", new TableType(RefType.FUNCREF, Limits.of(0)), expression -> {
                                    table.build();
                                    expression.refNull(AbsHeapType.FUNC);
                                }))
                        .isInstanceOf(IllegalStateException.class)
                        .hasMessage("the module was already built"),
                () -> assertThatThrownBy(() -> data.activeData(memory, expression -> {
                            data.build();
                            expression.i32Const(0);
                        }, new byte[0]))
                        .isInstanceOf(IllegalStateException.class)
                        .hasMessage("the module was already built"),
                () -> assertThatThrownBy(() -> elements.activeElements(
                                elementTable, expression -> {
                                    elements.build();
                                    expression.i32Const(0);
                                }, List.of(elementFunction)))
                        .isInstanceOf(IllegalStateException.class)
                        .hasMessage("the module was already built"),
                () -> assertThatThrownBy(() -> passive.passiveElements(
                                RefType.FUNCREF, List.of(expression -> {
                                    passive.build();
                                    expression.refNull(AbsHeapType.FUNC);
                                })))
                        .isInstanceOf(IllegalStateException.class)
                        .hasMessage("the module was already built"));
    }

    @Test
    @DisplayName("rejects indirect calls and function segments through structure tables")
    void rejectsFunctionsThroughStructureTables() {
        final ModuleState indirect = new ModuleState(WasmFeatures.wasm3());
        final TypeHandle indirectStructure = defineEmptyStructure(indirect, "structure");
        final TableHandle indirectTable = indirect.table(
                "structures",
                new TableType(new RefType(true, new HeapType.Indexed(indirectStructure)), Limits.of(1)));
        final TypeHandle functionType = indirect.functionType(FuncType.empty());

        assertThatThrownBy(() -> indirect.function("caller", FuncType.empty(), body ->
                        body.i32Const(0).callIndirect(indirectTable, functionType)))
                .isInstanceOf(WasmBuildException.class)
                .hasMessageContaining("call_indirect needs a table of function references")
                .hasMessageContaining("table $structures has the element type (ref null $structure)");

        final ModuleState elements = new ModuleState(WasmFeatures.wasm3());
        final TypeHandle elementStructure = defineEmptyStructure(elements, "structure");
        final TableHandle structureTable = elements.table(
                "structures",
                new TableType(new RefType(true, new HeapType.Indexed(elementStructure)), Limits.of(1)));
        final FuncHandle function = elements.function("function", FuncType.empty(), body -> {
        });

        assertThatThrownBy(() -> elements.activeElements(
                        structureTable, offset -> offset.i32Const(0), List.of(function)))
                .isInstanceOf(WasmBuildException.class)
                .hasMessage("function $function of type (ref $(func)) does not match the element type"
                        + " (ref null $structure) of table $structures");
    }

    @Test
    @DisplayName("adds one sorted automatic declarative segment for unrooted body references")
    void addsAutomaticDeclarativeReferences() {
        final ModuleState state = new ModuleState(WasmFeatures.wasm3());
        final FuncHandle first = state.function("first", FuncType.empty(), body -> {
        });
        final FuncHandle second = state.function("second", FuncType.empty(), body -> {
        });
        state.declareBodyReference(second);
        state.declareBodyReference(first);

        final WasmBinary binary = state.build();

        assertAll(
                () -> assertThat(sectionIds(binary.bytes())).containsExactly(1, 3, 9, 10),
                () -> assertThat(hex(sectionPayload(binary.bytes(), 9))).isEqualTo("010300020001"),
                () -> assertThat(ChicoryOracle.validationError(binary.bytes())).isNull());
    }

    @Test
    @DisplayName("does not synthesize body references rooted by exports, initializers or user segments")
    void suppressesAlreadyRootedBodyReferences() {
        final ModuleState exported = new ModuleState(WasmFeatures.wasm3());
        final FuncHandle exportedFunction = exported.function("exported", FuncType.empty(), body -> {
        });
        exported.export("f", ModuleEntries.ExternKind.FUNCTION, exportedFunction);
        exported.declareBodyReference(exportedFunction);

        final ModuleState global = new ModuleState(WasmFeatures.wasm3());
        final FuncHandle globalFunction = global.function("global", FuncType.empty(), body -> {
        });
        global.global("g", new GlobalType(RefType.FUNCREF, Mutability.CONST),
                expression -> expression.refFunc(globalFunction));
        global.declareBodyReference(globalFunction);

        final ModuleState table = new ModuleState(WasmFeatures.wasm3());
        final FuncHandle tableFunction = table.function("table", FuncType.empty(), body -> {
        });
        table.table("t", new TableType(RefType.FUNCREF, Limits.of(1)),
                expression -> expression.refFunc(tableFunction));
        table.declareBodyReference(tableFunction);

        final ModuleState segment = new ModuleState(WasmFeatures.wasm3());
        final FuncHandle segmentFunction = segment.function("segment", FuncType.empty(), body -> {
        });
        segment.declarativeElements(List.of(segmentFunction));
        segment.declareBodyReference(segmentFunction);

        final WasmBinary exportedBinary = exported.build();
        final WasmBinary globalBinary = global.build();
        final WasmBinary tableBinary = table.build();
        final WasmBinary segmentBinary = segment.build();

        assertAll(
                () -> assertThat(sectionIds(exportedBinary.bytes())).doesNotContain(9),
                () -> assertThat(sectionIds(globalBinary.bytes())).doesNotContain(9),
                () -> assertThat(sectionIds(tableBinary.bytes())).doesNotContain(9),
                () -> assertThat(hex(sectionPayload(segmentBinary.bytes(), 9))).isEqualTo("0103000100"));
    }

    @Test
    @DisplayName("emits data count directly before code only after a body records data-index use")
    void emitsAutomaticDataCount() {
        final ModuleState used = dataModule(true);
        final ModuleState unused = dataModule(false);

        final WasmBinary usedBinary = used.build();
        final WasmBinary unusedBinary = unused.build();

        assertAll(
                () -> assertThat(sectionIds(usedBinary.bytes())).containsExactly(1, 3, 12, 10, 11),
                () -> assertThat(hex(sectionPayload(usedBinary.bytes(), 12))).isEqualTo("01"),
                () -> assertThat(sectionIds(unusedBinary.bytes())).containsExactly(1, 3, 10, 11));
    }

    @Test
    @DisplayName("GC data-array instructions control the automatic data-count section")
    void gcDataInstructionsControlDataCount() {
        final ModuleState create = new ModuleState(WasmFeatures.wasm3());
        final TypeHandle createArray = defineArray(create, "array", NumType.I32);
        final DataHandle createData = create.passiveData(new byte[]{1});
        create.function("create", FuncType.empty(), body -> body
                .i32Const(0)
                .i32Const(1)
                .arrayNewData(createArray, createData)
                .drop());

        final ModuleState initialize = new ModuleState(WasmFeatures.wasm3());
        final TypeHandle initializeArray = defineArray(initialize, "array", NumType.I32);
        final DataHandle initializeData = initialize.passiveData(new byte[]{1});
        initialize.function("initialize", FuncType.empty(), body -> body
                .i32Const(1)
                .arrayNewDefault(initializeArray)
                .i32Const(0)
                .i32Const(0)
                .i32Const(1)
                .arrayInitData(initializeArray, initializeData));

        final ModuleState rejected = new ModuleState(WasmFeatures.wasm3());
        final TypeHandle referenceArray = defineArray(rejected, "references", RefType.ANYREF);
        final DataHandle rejectedData = rejected.passiveData(new byte[]{1});
        rejected.function("rejected", FuncType.empty(), body -> assertThatThrownBy(
                () -> body.arrayNewData(referenceArray, rejectedData))
                .isInstanceOf(WasmBuildException.class)
                .hasMessageContaining("array.new_data requires a numeric or vector element"));

        final WasmBinary createBinary = create.build();
        final WasmBinary initializeBinary = initialize.build();
        final WasmBinary rejectedBinary = rejected.build();

        assertAll(
                () -> assertThat(sectionIds(createBinary.bytes())).containsExactly(1, 3, 12, 10, 11),
                () -> assertThat(hex(sectionPayload(createBinary.bytes(), 12))).isEqualTo("01"),
                () -> assertThat(sectionIds(initializeBinary.bytes())).containsExactly(1, 3, 12, 10, 11),
                () -> assertThat(hex(sectionPayload(initializeBinary.bytes(), 12))).isEqualTo("01"),
                () -> assertThat(sectionIds(rejectedBinary.bytes())).containsExactly(1, 3, 10, 11));
    }

    @Test
    @DisplayName("rejects pending deferred bodies and spends the builder at build entry")
    void rejectsMissingDeferredBody() {
        final ModuleState state = new ModuleState(WasmFeatures.wasm3());
        state.deferredFunction("missing", FuncType.empty());

        assertThatThrownBy(state::build)
                .isInstanceOf(WasmBuildException.class)
                .hasMessage("function $missing has no body: its deferred body was never encoded");
        assertThatThrownBy(() -> state.functionType(FuncType.empty()))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("the module was already built");
    }

    @Test
    @DisplayName("rejects module-level calls from a deferred worker and preserves the failure")
    void confinesModuleCallsToOwnerThread() {
        assertTimeoutPreemptively(Duration.ofSeconds(60), () -> {
            final ModuleState state = new ModuleState(WasmFeatures.wasm3());
            final DeferredFunction deferred = state.deferredFunction("worker", FuncType.empty());
            final AtomicReference<Throwable> failure = new AtomicReference<>();
            final Thread worker = new Thread(() -> {
                try {
                    deferred.encode(body -> state.memory("m", new MemoryType(Limits.of(0))));
                } catch (final Throwable throwable) {
                    failure.set(throwable);
                }
            }, "module-worker");
            worker.start();
            worker.join(60_000);

            assertAll(
                    () -> assertThat(worker.isAlive()).isFalse(),
                    () -> assertThat(failure.get()).isInstanceOf(WasmBuildException.class)
                            .hasMessage("memory was called on thread module-worker, but module-level calls are confined"
                                    + " to thread " + Thread.currentThread().getName()),
                    () -> assertThatThrownBy(state::build)
                            .isInstanceOf(WasmBuildException.class)
                            .hasMessage("function $worker has no body: encoding its body failed"));
        });
    }

    @Test
    @DisplayName("checks lifecycle before strict names in imports, exports, debug and custom sections")
    @SuppressWarnings("NullAway")
    void checksLifecycleBeforeNames() {
        final ModuleState state = new ModuleState(WasmFeatures.wasm3());
        final TypeHandle type = state.functionType(FuncType.empty());
        final FuncHandle function = state.function("function", FuncType.empty(), body -> {
        });
        state.build();

        assertAll(
                () -> assertThatThrownBy(() -> state.importFunction("env", "a\uD800", FuncType.empty()))
                        .isInstanceOf(IllegalStateException.class)
                        .hasMessage("the module was already built"),
                () -> assertThatThrownBy(() -> state.importFunction("env", "a\uD800", type))
                        .isInstanceOf(IllegalStateException.class)
                        .hasMessage("the module was already built"),
                () -> assertThatThrownBy(() -> state.importTable(
                                "env", "a\uD800", new TableType(RefType.FUNCREF, Limits.of(0))))
                        .isInstanceOf(IllegalStateException.class)
                        .hasMessage("the module was already built"),
                () -> assertThatThrownBy(() -> state.importMemory(
                                "env", "a\uD800", new MemoryType(Limits.of(0))))
                        .isInstanceOf(IllegalStateException.class)
                        .hasMessage("the module was already built"),
                () -> assertThatThrownBy(() -> state.importGlobal(
                                "env", "a\uD800", new GlobalType(NumType.I32, Mutability.CONST)))
                        .isInstanceOf(IllegalStateException.class)
                        .hasMessage("the module was already built"),
                () -> assertThatThrownBy(() -> state.importTag("env", "a\uD800", FuncType.empty()))
                        .isInstanceOf(IllegalStateException.class)
                        .hasMessage("the module was already built"),
                () -> assertThatThrownBy(() -> state.export(
                                "a\uD800", ModuleEntries.ExternKind.FUNCTION, function))
                        .isInstanceOf(IllegalStateException.class)
                        .hasMessage("the module was already built"),
                () -> assertThatThrownBy(() -> state.customSection(
                                "a\uD800", CustomPlacement.LAST, new byte[0]))
                        .isInstanceOf(IllegalStateException.class)
                        .hasMessage("the module was already built"),
                () -> assertThatThrownBy(() -> state.debug(null))
                        .isInstanceOf(IllegalStateException.class)
                        .hasMessage("the module was already built"));
    }

    @Test
    @DisplayName("checks ownership before strict import names")
    void checksOwnershipBeforeImportNames() throws InterruptedException {
        final ModuleState state = new ModuleState(WasmFeatures.wasm3());
        final AtomicReference<Throwable> failure = new AtomicReference<>();
        final Thread worker = Thread.ofPlatform().name("foreign-import-thread").unstarted(() -> {
            try {
                state.importFunction("env", "a\uD800", FuncType.empty());
            } catch (final Throwable thrown) {
                failure.set(thrown);
            }
        });

        worker.start();
        worker.join(60_000);

        assertAll(
                () -> assertThat(worker.isAlive()).isFalse(),
                () -> assertThat(failure.get()).isInstanceOf(WasmBuildException.class)
                        .hasMessage("importFunction was called on thread foreign-import-thread, but module-level calls"
                                + " are confined to thread " + Thread.currentThread().getName()));
    }

    @Test
    @DisplayName("reports counts and built state without dumping declarations")
    void rendersBoundedState() {
        final ModuleState state = new ModuleState(WasmFeatures.wasm3());
        state.function("a", FuncType.empty(), body -> {
        });
        state.function("b", FuncType.empty(), body -> {
        });
        assertThat(state.toString()).isEqualTo("WasmModuleBuilder[functions=2, built=false]");
        state.build();
        assertThat(state.toString()).isEqualTo("WasmModuleBuilder[functions=2, built=true]");
    }

    /**
     * Defines a structure and function recursion group used to check canonical typed declarations.
     *
     * @param state destination module state
     * @return structure and method handles in group order
     */
    @NotNull
    private static List<TypeHandle> recursiveMethodGroup(@NotNull final ModuleState state) {
        return state.recGroup(group -> {
            final TypeHandle structure = group.reserve("structure");
            final TypeHandle method = group.reserve("method");
            group.define(structure, true, List.of(), new StructType(List.of(new FieldType(
                    new StorageType.Value(new RefType(false, new HeapType.Indexed(method))), Mutability.CONST))));
            group.define(method, true, List.of(), FuncType.empty());
        });
    }

    /**
     * Defines one final empty structure.
     *
     * @param state destination module state
     * @param name diagnostic type name
     * @return committed structure handle
     */
    @NotNull
    private static TypeHandle defineEmptyStructure(@NotNull final ModuleState state,
            @NotNull final String name) {
        return state.recGroup(group -> {
            final TypeHandle structure = group.reserve(name);
            group.define(structure, true, List.of(), new StructType(List.of()));
        }).getFirst();
    }

    /**
     * Defines one final mutable value array.
     *
     * @param state destination module state
     * @param name diagnostic type name
     * @param element unpacked element type
     * @return committed array handle
     */
    @NotNull
    private static TypeHandle defineArray(@NotNull final ModuleState state,
            @NotNull final String name,
            @NotNull final ValType element) {
        return state.recGroup(group -> {
            final TypeHandle array = group.reserve(name);
            group.define(array, true, List.of(), new ArrayType(
                    new FieldType(new StorageType.Value(element), Mutability.VAR)));
        }).getFirst();
    }

    /**
     * Asserts the common foreign-type-handle failure.
     *
     * @param operation declaration using a foreign type
     */
    private static void assertForeignType(
            @NotNull final org.assertj.core.api.ThrowableAssert.ThrowingCallable operation) {
        assertThatThrownBy(operation)
                .isInstanceOf(WasmBuildException.class)
                .hasMessageContaining("type")
                .hasMessageContaining("belongs to another WasmModuleBuilder");
    }

    /**
     * Asserts the common open-recursion-group failure.
     *
     * @param operation declaration using an open type
     */
    private static void assertOpenType(@NotNull final org.assertj.core.api.ThrowableAssert.ThrowingCallable operation) {
        assertThatThrownBy(operation)
                .isInstanceOf(WasmBuildException.class)
                .hasMessage("type $open is not defined yet: its recursion group is still open");
    }

    /**
     * Builds eight deterministic bodies sequentially or in forced reverse completion order.
     */
    private static byte @NotNull [] buildDeferredBodies(final boolean concurrent) throws InterruptedException {
        final ModuleState state = new ModuleState(WasmFeatures.wasm3());
        final List<DeferredFunction> deferred = new ArrayList<>();
        for (int index = 0; index < 8; index++) {
            deferred.add(state.deferredFunction("f" + index, FuncType.empty()));
        }
        if (!concurrent) {
            for (int index = 0; index < deferred.size(); index++) {
                encodeDistinctBody(deferred.get(index), index);
            }
            return state.build().bytes();
        }

        final CountDownLatch ready = new CountDownLatch(deferred.size());
        final CountDownLatch entered = new CountDownLatch(deferred.size());
        final CountDownLatch start = new CountDownLatch(1);
        final CountDownLatch[] releases = latches(deferred.size());
        final CountDownLatch[] completed = latches(deferred.size());
        final List<Thread> threads = new ArrayList<>();
        final List<Throwable> failures = Collections.synchronizedList(new ArrayList<>());
        for (int index = deferred.size() - 1; index >= 0; index--) {
            final int bodyIndex = index;
            final Thread thread = new Thread(() -> {
                ready.countDown();
                try {
                    if (!start.await(60, TimeUnit.SECONDS)) {
                        throw new AssertionError("start latch did not open");
                    }
                    deferred.get(bodyIndex).encode(body -> {
                        entered.countDown();
                        try {
                            if (!releases[bodyIndex].await(60, TimeUnit.SECONDS)) {
                                throw new AssertionError("body release latch did not open");
                            }
                        } catch (final InterruptedException exception) {
                            Thread.currentThread().interrupt();
                            throw new AssertionError("body worker was interrupted", exception);
                        }
                        writeDistinctBody(body, bodyIndex);
                    });
                    completed[bodyIndex].countDown();
                } catch (final Throwable failure) {
                    failures.add(failure);
                }
            }, "body-" + bodyIndex);
            threads.add(thread);
            thread.start();
        }
        assertThat(ready.await(60, TimeUnit.SECONDS)).isTrue();
        start.countDown();
        assertThat(entered.await(60, TimeUnit.SECONDS)).isTrue();
        for (int index = deferred.size() - 1; index >= 0; index--) {
            releases[index].countDown();
            assertThat(completed[index].await(60, TimeUnit.SECONDS)).as("body %s", index).isTrue();
        }
        for (final Thread thread : threads) {
            thread.join(60_000);
            assertThat(thread.isAlive()).as(thread.getName()).isFalse();
        }
        assertThat(failures).isEmpty();
        return state.build().bytes();
    }

    /**
     * Creates independently releasable single-use latches in body-index order.
     */
    private static CountDownLatch @NotNull [] latches(final int count) {
        final CountDownLatch[] latches = new CountDownLatch[count];
        for (int index = 0; index < count; index++) {
            latches[index] = new CountDownLatch(1);
        }
        return latches;
    }

    /**
     * Encodes one body through its deferred-function entry point.
     */
    private static void encodeDistinctBody(@NotNull final DeferredFunction deferred, final int index) {
        deferred.encode(body -> writeDistinctBody(body, index));
    }

    /**
     * Writes locals and a source mark unique to one body index.
     */
    private static void writeDistinctBody(@NotNull final CodeBuilder body, final int index) {
        body.mark(Span.of(index, index, index + 1));
        for (int local = 0; local < index % 3; local++) {
            body.newLocal(local % 2 == 0 ? NumType.I32 : NumType.I64, "l" + local);
        }
    }

    /**
     * Creates a built-ready module with one passive data segment.
     */
    @NotNull
    private static ModuleState dataModule(final boolean used) {
        final ModuleState state = new ModuleState(WasmFeatures.wasm3());
        state.passiveData(new byte[]{0x7A});
        state.function("f", FuncType.empty(), body -> {
        });
        if (used) {
            state.recordDataIndexUse();
        }
        return state;
    }

    /**
     * Returns standard section identifiers in encoded module order.
     */
    @NotNull
    private static List<Integer> sectionIds(@NotNull final byte @NotNull [] module) {
        final List<Integer> ids = new ArrayList<>();
        int offset = 8;
        while (offset < module.length) {
            ids.add(Byte.toUnsignedInt(module[offset++]));
            final Leb value = readU32(module, offset);
            offset = value.next() + value.value();
        }
        return List.copyOf(ids);
    }

    /**
     * Returns the payload bytes of one standard section.
     */
    private static byte @NotNull [] sectionPayload(@NotNull final byte @NotNull [] module,
            final int wantedId) {
        int offset = 8;
        while (offset < module.length) {
            final int id = Byte.toUnsignedInt(module[offset++]);
            final Leb value = readU32(module, offset);
            if (id == wantedId) {
                return Arrays.copyOfRange(module, value.next(), value.next() + value.value());
            }
            offset = value.next() + value.value();
        }
        throw new AssertionError("section " + wantedId + " is absent");
    }

    /**
     * Reads one unsigned 32-bit LEB from test bytes.
     */
    @NotNull
    private static Leb readU32(@NotNull final byte @NotNull [] bytes, final int start) {
        int result = 0;
        int shift = 0;
        int offset = start;
        while (true) {
            final int value = Byte.toUnsignedInt(bytes[offset++]);
            result |= (value & 0x7F) << shift;
            if ((value & 0x80) == 0) {
                return new Leb(result, offset);
            }
            shift += 7;
        }
    }

    /**
     * Renders bytes as lower-case hexadecimal.
     */
    @NotNull
    private static String hex(@NotNull final byte @NotNull [] bytes) {
        return HexFormat.of().formatHex(bytes);
    }

    /**
     * Carries a decoded unsigned LEB value and next offset.
     *
     * @param value decoded value
     * @param next first byte after the LEB
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Leb(int value, int next) {
    }
}
