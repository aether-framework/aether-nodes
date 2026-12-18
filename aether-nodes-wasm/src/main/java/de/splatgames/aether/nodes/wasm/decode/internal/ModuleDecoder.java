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

package de.splatgames.aether.nodes.wasm.decode.internal;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.wasm.WasmCodes;
import de.splatgames.aether.nodes.wasm.binary.CustomPlacement;
import de.splatgames.aether.nodes.wasm.debug.NameSection;
import de.splatgames.aether.nodes.wasm.debug.Producers;
import de.splatgames.aether.nodes.wasm.decode.DecodeLimits;
import de.splatgames.aether.nodes.wasm.decode.DecodeResult;
import de.splatgames.aether.nodes.wasm.decode.WasmProblem;
import de.splatgames.aether.nodes.wasm.decode.module.DecodedCustomSection;
import de.splatgames.aether.nodes.wasm.decode.module.DecodedData;
import de.splatgames.aether.nodes.wasm.decode.module.DecodedElement;
import de.splatgames.aether.nodes.wasm.decode.module.DecodedExport;
import de.splatgames.aether.nodes.wasm.decode.module.DecodedExpression;
import de.splatgames.aether.nodes.wasm.decode.module.DecodedFunction;
import de.splatgames.aether.nodes.wasm.decode.module.DecodedGlobal;
import de.splatgames.aether.nodes.wasm.decode.module.DecodedImport;
import de.splatgames.aether.nodes.wasm.decode.module.DecodedMemory;
import de.splatgames.aether.nodes.wasm.decode.module.DecodedModule;
import de.splatgames.aether.nodes.wasm.decode.module.DecodedRecGroup;
import de.splatgames.aether.nodes.wasm.decode.module.DecodedTable;
import de.splatgames.aether.nodes.wasm.decode.module.DecodedTag;
import de.splatgames.aether.nodes.wasm.decode.module.DecodedType;
import de.splatgames.aether.nodes.wasm.decode.module.ExternKind;
import de.splatgames.aether.nodes.wasm.decode.module.SegmentMode;
import de.splatgames.aether.nodes.wasm.feature.WasmFeature;
import de.splatgames.aether.nodes.wasm.feature.WasmFeatures;
import de.splatgames.aether.nodes.wasm.type.AbsHeapType;
import de.splatgames.aether.nodes.wasm.type.GlobalType;
import de.splatgames.aether.nodes.wasm.type.RefType;
import de.splatgames.aether.nodes.wasm.type.TableType;
import de.splatgames.aether.nodes.wasm.type.ValType;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;

/**
 * Owns one forward WebAssembly module decode and converts its first stackless failure to a result.
 *
 * <p>All mutable state is confined to the calling thread. Collections use bounded initial capacities, local
 * declarations
 * remain grouped and every input-proportional loop advances the shared cancellation countdown.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class ModuleDecoder {

    /**
     * External kinds in declaration order.
     */
    private static final List<ExternKind> EXTERN_KINDS = List.of(ExternKind.values());

    /**
     * Number of counted elements or checked instructions between cancellation polls.
     */
    private static final int POLL_INTERVAL = 65_536;

    /**
     * Immutable copied module bytes.
     */
    private final byte @NotNull [] bytes;

    /**
     * Explicit feature profile echoed by the result model.
     */
    @NotNull
    private final WasmFeatures features;

    /**
     * Decoder resource bounds.
     */
    @NotNull
    private final DecodeLimits limits;

    /**
     * Caller-supplied cancellation token.
     */
    @NotNull
    private final Cancellation cancellation;

    /**
     * Warnings accumulated before a possible terminal error.
     */
    @NotNull
    private final List<WasmProblem> problems = new ArrayList<>();

    /**
     * Per-module symbolic type identities.
     */
    @NotNull
    private final TypeTable typeTable = new TypeTable();

    /**
     * Encoding-level feature checker.
     */
    @NotNull
    private final FeatureGates gates;

    /**
     * Type grammar reader.
     */
    @NotNull
    private final TypeReader typeReader;

    /**
     * Stateless no-poll instruction reader retained by expressions.
     */
    @NotNull
    private final InstructionReader lazyInstructions;

    /**
     * Eager checking instruction reader.
     */
    @NotNull
    private final InstructionReader instructions;

    /**
     * Decoded recursion groups in type-section order.
     */
    @NotNull
    private final List<DecodedRecGroup> recGroups = new ArrayList<>();

    /**
     * Flattened decoded types in index order.
     */
    @NotNull
    private final List<DecodedType> types = new ArrayList<>();

    /**
     * Imports in binary order.
     */
    @NotNull
    private final List<DecodedImport> imports = new ArrayList<>();

    /**
     * Import counts indexed by {@link ExternKind#ordinal()}.
     */
    private final int @NotNull [] importCounts = new int[EXTERN_KINDS.size()];

    /**
     * Function-section declaration offsets.
     */
    @NotNull
    private final List<Integer> functionOffsets = new ArrayList<>();

    /**
     * Function-section raw type indices.
     */
    @NotNull
    private final List<Long> functionTypes = new ArrayList<>();

    /**
     * Defined functions populated by the code section.
     */
    @NotNull
    private final List<DecodedFunction> functions = new ArrayList<>();

    /**
     * Defined tables.
     */
    @NotNull
    private final List<DecodedTable> tables = new ArrayList<>();

    /**
     * Defined memories.
     */
    @NotNull
    private final List<DecodedMemory> memories = new ArrayList<>();

    /**
     * Defined exception tags.
     */
    @NotNull
    private final List<DecodedTag> tags = new ArrayList<>();

    /**
     * Defined globals.
     */
    @NotNull
    private final List<DecodedGlobal> globals = new ArrayList<>();

    /**
     * Exports in binary order.
     */
    @NotNull
    private final List<DecodedExport> exports = new ArrayList<>();

    /**
     * Element segments in binary order.
     */
    @NotNull
    private final List<DecodedElement> elements = new ArrayList<>();

    /**
     * Data segments in binary order.
     */
    @NotNull
    private final List<DecodedData> data = new ArrayList<>();

    /**
     * Custom sections in module order.
     */
    @NotNull
    private final List<DecodedCustomSection> customSections = new ArrayList<>();

    /**
     * Module-absolute section-id offsets, indexed from one through thirteen.
     */
    private final int @NotNull [] sectionOffsets = new int[14];

    /**
     * Shared countdown until the next bounded cancellation poll.
     */
    private int pollCountdown = POLL_INTERVAL;

    /**
     * Highest grammar rank of a decoded standard section.
     */
    private int lastRank;

    /**
     * Last standard section id for custom placement.
     */
    private int lastSectionId;

    /**
     * Optional raw start-function index.
     */
    private long startFunction = -1;

    /**
     * Optional raw data-count value.
     */
    private long dataCount = -1;

    /**
     * First decoded and valid name section.
     */
    @Nullable
    private NameSection names;

    /**
     * Whether any custom section named exactly {@code name} has been seen.
     */
    private boolean sawNameSection;

    /**
     * First successfully decoded {@code producers} section.
     */
    @Nullable
    private Producers producers;

    /**
     * First successfully decoded {@code sourceMappingURL} section.
     */
    @Nullable
    private String sourceMappingUrl;

    /**
     * First successfully decoded {@code build_id} bytes.
     */
    private byte @Nullable [] buildId;

    /**
     * Whether any custom section named exactly {@code producers} has been seen.
     */
    private boolean sawProducers;

    /**
     * Whether any custom section named exactly {@code sourceMappingURL} has been seen.
     */
    private boolean sawSourceMappingUrl;

    /**
     * Whether any custom section named exactly {@code build_id} has been seen.
     */
    private boolean sawBuildId;

    /**
     * Code section id-byte offset, or negative one when absent.
     */
    private int codeSectionOffset = -1;

    /**
     * Data section id-byte offset, or negative one when absent.
     */
    private int dataSectionOffset = -1;

    /**
     * Creates one decoder over a caller-independent byte copy.
     *
     * @param bytes the immutable copied input
     * @param features the selected feature profile
     * @param limits the resource bounds
     * @param cancellation the cancellation token
     * @throws NullPointerException if an argument is {@code null}
     */
    public ModuleDecoder(@NotNull final byte @NotNull [] bytes, @NotNull final WasmFeatures features,
                  @NotNull final DecodeLimits limits, @NotNull final Cancellation cancellation) {
        this.bytes = Objects.requireNonNull(bytes, "bytes");
        this.features = Objects.requireNonNull(features, "features");
        this.limits = Objects.requireNonNull(limits, "limits");
        this.cancellation = Objects.requireNonNull(cancellation, "cancellation");
        Arrays.fill(this.sectionOffsets, -1);
        this.gates = new FeatureGates(features);
        this.typeReader = new TypeReader(this.typeTable, this.gates, this);
        this.lazyInstructions = new InstructionReader(this.typeTable, this.gates, limits, null, null);
        this.instructions = new InstructionReader(
                this.typeTable,
                this.gates,
                limits,
                this,
                this.lazyInstructions);
    }

    /**
     * Runs the complete decode, catching only the internal malformed-input carrier.
     *
     * @return success with a module or failure with warnings followed by one error
     */
    @NotNull
    public DecodeResult decode() {
        try {
            final DecodedModule module = decodeModule();
            return new DecodeResult(module, this.problems);
        } catch (final DecodeFailure failure) {
            this.problems.add(failure.problem());
            return new DecodeResult(null, this.problems);
        }
    }

    /**
     * Advances one counted input unit and polls on each 65,536th unit.
     *
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is requested
     */
    void tick() {
        this.pollCountdown--;
        if (this.pollCountdown == 0) {
            this.cancellation.checkCancelled();
            this.pollCountdown = POLL_INTERVAL;
        }
    }

    /**
     * Adds one ignored-name-section warning without terminating module decoding.
     *
     * @param offset the failing module-absolute byte offset
     * @param detail the decoder-generated reason
     */
    void nameWarning(final int offset, @NotNull final String detail) {
        this.problems.add(new WasmProblem(
                WasmCodes.NAME_SECTION_IGNORED,
                offset,
                List.of(Arg.text("detail", detail))));
    }

    /**
     * Adds one undecodable recognized-custom-section warning without terminating decoding.
     *
     * @param name exact custom-section name
     * @param offset failing module-absolute byte offset
     * @param detail decoder-generated reason
     */
    void customWarning(@NotNull final String name, final int offset, @NotNull final String detail) {
        this.problems.add(new WasmProblem(
                WasmCodes.CUSTOM_SECTION_UNDECODABLE,
                offset,
                List.of(Arg.text("name", name), Arg.text("detail", detail))));
    }

    /**
     * Checks the header, decodes all sections and enforces binary-module side conditions.
     *
     * @return the immutable decoded module
     * @throws DecodeFailure at the first terminal grammar, feature or resource error
     */
    @NotNull
    private DecodedModule decodeModule() {
        header();
        final ByteReader module = new ByteReader(this.bytes, 8, this.bytes.length, "module", 0, true);
        while (!module.atEnd()) {
            this.cancellation.checkCancelled();
            final int sectionOffset = module.position();
            final int id = module.u8();
            if (id > SectionIds.TAG) {
                throw malformed(sectionOffset, "malformed section id " + id);
            }
            final long size = module.u32();
            if (size > module.remaining()) {
                throw unexpectedEnd(
                        sectionOffset,
                        "the " + SectionIds.name(id) + " section declares " + size
                                + " bytes but only " + module.remaining() + " remain");
            }
            final int payloadStart = module.position();
            final int sectionEnd = payloadStart + (int) size;
            final ByteReader section = new ByteReader(
                    this.bytes,
                    payloadStart,
                    sectionEnd,
                    SectionIds.name(id) + " section",
                    sectionOffset,
                    false);
            if (id == SectionIds.CUSTOM) {
                customSection(section, sectionOffset);
            } else {
                standardSection(section, sectionOffset, id);
            }
            if (!section.atEnd()) {
                throw sizeMismatch(
                        sectionOffset,
                        SectionIds.name(id) + " section",
                        "declared " + size + " bytes but the contents end after "
                                + (section.position() - payloadStart) + " bytes");
            }
            module.skip((int) size);
        }
        finishModuleSideConditions();
        return new DecodedModule(
                this.features,
                this.bytes,
                this.typeTable::typeIndex,
                this.typeTable::cacheSizes,
                this.recGroups,
                this.types,
                this.imports,
                this.importCounts,
                this.functions,
                this.tables,
                this.memories,
                this.tags,
                this.globals,
                this.exports,
                this.startFunction,
                this.elements,
                this.data,
                this.dataCount,
                this.sectionOffsets,
                this.customSections,
                this.names,
                this.producers,
                this.sourceMappingUrl,
                this.buildId);
    }

    /**
     * Checks the fixed magic and version bytes with the prescribed failure precedence.
     *
     * @throws DecodeFailure if the eight-byte header is absent or malformed
     */
    private void header() {
        final int compared = Math.min(4, this.bytes.length);
        final int[] magic = {0x00, 0x61, 0x73, 0x6D};
        for (int index = 0; index < compared; index++) {
            if ((this.bytes[index] & 0xFF) != magic[index]) {
                throw malformed(0, "magic header not detected");
            }
        }
        if (this.bytes.length < 8) {
            throw unexpectedEnd(this.bytes.length, "the module ends inside the 8-byte header");
        }
        if ((this.bytes[4] & 0xFF) != 1 || this.bytes[5] != 0 || this.bytes[6] != 0 || this.bytes[7] != 0) {
            final int version = (this.bytes[4] & 0xFF)
                    | (this.bytes[5] & 0xFF) << 8
                    | (this.bytes[6] & 0xFF) << 16
                    | (this.bytes[7] & 0xFF) << 24;
            throw malformed(4, "unknown binary version " + hexWord(version));
        }
    }

    /**
     * Decodes one standard section after enforcing strict grammar order and tag gating.
     *
     * @param section the payload-bounded reader
     * @param sectionOffset the section-id byte offset
     * @param id the standard section id
     * @throws DecodeFailure if ordering, gating or section grammar fails
     */
    private void standardSection(@NotNull final ByteReader section, final int sectionOffset, final int id) {
        final int rank = SectionIds.rank(id);
        if (rank <= this.lastRank) {
            throw new DecodeFailure(new WasmProblem(
                    WasmCodes.SECTION_OUT_OF_ORDER,
                    sectionOffset,
                    List.of(Arg.text("section", SectionIds.name(id)))));
        }
        if (id == SectionIds.TAG) {
            this.gates.require(WasmFeature.EXCEPTIONS, "tag section", sectionOffset);
        }
        this.lastRank = rank;
        this.lastSectionId = id;
        this.sectionOffsets[id] = sectionOffset;
        switch (id) {
            case SectionIds.TYPE -> typeSection(section);
            case SectionIds.IMPORT -> importSection(section);
            case SectionIds.FUNCTION -> functionSection(section);
            case SectionIds.TABLE -> tableSection(section);
            case SectionIds.MEMORY -> memorySection(section);
            case SectionIds.TAG -> tagSection(section);
            case SectionIds.GLOBAL -> globalSection(section);
            case SectionIds.EXPORT -> exportSection(section);
            case SectionIds.START -> this.startFunction = section.u32();
            case SectionIds.ELEMENT -> elementSection(section);
            case SectionIds.DATA_COUNT -> this.dataCount = section.u32();
            case SectionIds.CODE -> codeSection(section, sectionOffset);
            case SectionIds.DATA -> dataSection(section, sectionOffset);
            default -> throw new AssertionError("unhandled standard section id " + id);
        }
    }

    /**
     * Retains one custom section and optionally interprets the first bounded {@code name} payload.
     *
     * @param section the payload-bounded reader
     * @param sectionOffset the section-id byte offset
     * @throws DecodeFailure if the custom name itself is malformed
     */
    private void customSection(@NotNull final ByteReader section, final int sectionOffset) {
        final String name = section.name();
        final int payloadOffset = section.position();
        final byte[] payload = section.bytes(section.remaining());
        final CustomPlacement placement = SectionIds.placementAfter(this.lastSectionId);
        this.customSections.add(new DecodedCustomSection(sectionOffset, name, payloadOffset, payload, placement));
        if (name.equals("name")) {
            if (this.sawNameSection) {
                nameWarning(sectionOffset, "a second name section");
                return;
            }
            this.sawNameSection = true;
            if (payload.length > this.limits.maxNameSectionBytes()) {
                nameWarning(
                        sectionOffset,
                        "the payload of " + payload.length + " bytes exceeds the configured limit "
                                + this.limits.maxNameSectionBytes());
                return;
            }
            this.names = new NameSectionReader(this).read(
                    this.bytes,
                    payloadOffset,
                    payloadOffset + payload.length,
                    sectionOffset);
            return;
        }
        provenanceSection(name, payloadOffset, payload, sectionOffset);
    }

    /**
     * Interprets the first bounded occurrence of a recognized provenance section.
     *
     * @param name exact custom-section name
     * @param payloadOffset first payload byte after the name
     * @param payload copied raw payload
     * @param sectionOffset section-id byte offset
     */
    private void provenanceSection(@NotNull final String name,
            final int payloadOffset,
            @NotNull final byte @NotNull [] payload,
            final int sectionOffset) {
        final boolean repeated;
        switch (name) {
            case "producers" -> {
                repeated = this.sawProducers;
                this.sawProducers = true;
            }
            case "sourceMappingURL" -> {
                repeated = this.sawSourceMappingUrl;
                this.sawSourceMappingUrl = true;
            }
            case "build_id" -> {
                repeated = this.sawBuildId;
                this.sawBuildId = true;
            }
            default -> {
                return;
            }
        }
        if (repeated) {
            customWarning(name, sectionOffset, "the section is repeated");
            return;
        }
        if (payload.length > this.limits.maxNameSectionBytes()) {
            customWarning(
                    name,
                    sectionOffset,
                    "the payload has " + payload.length + " bytes; the configured limit is "
                            + this.limits.maxNameSectionBytes());
            return;
        }
        final ProvenanceSectionReader reader = new ProvenanceSectionReader(this);
        switch (name) {
            case "producers" -> this.producers = reader.readProducers(
                    this.bytes, payloadOffset, payloadOffset + payload.length, sectionOffset);
            case "sourceMappingURL" -> this.sourceMappingUrl = reader.readSourceMappingUrl(
                    this.bytes, payloadOffset, payloadOffset + payload.length, sectionOffset);
            case "build_id" -> this.buildId = reader.readBuildId(
                    this.bytes, payloadOffset, payloadOffset + payload.length, sectionOffset);
            default -> throw new AssertionError("unhandled provenance section " + name);
        }
    }

    /**
     * Decodes recursion groups and flattens their members in type-index order.
     *
     * @param reader the type-section reader
     */
    private void typeSection(@NotNull final ByteReader reader) {
        final int count = reader.count();
        for (int index = 0; index < count; index++) {
            final DecodedRecGroup group = this.typeReader.recGroup(reader);
            this.recGroups.add(group);
            this.types.addAll(group.types());
            tick();
        }
    }

    /**
     * Decodes all external descriptors in import order.
     *
     * @param reader the import-section reader
     */
    private void importSection(@NotNull final ByteReader reader) {
        final int count = reader.count();
        for (int index = 0; index < count; index++) {
            final int offset = reader.position();
            final String module = reader.name();
            final String name = reader.name();
            final int kindOffset = reader.position();
            final ExternKind kind = externKind(reader.u8(), kindOffset, "import");
            long typeIndex = -1;
            TableType table = null;
            de.splatgames.aether.nodes.wasm.type.MemoryType memory = null;
            GlobalType global = null;
            switch (kind) {
                case FUNC -> typeIndex = reader.u32();
                case TABLE -> table = this.typeReader.tableType(reader);
                case MEMORY -> memory = this.typeReader.memoryType(reader);
                case GLOBAL -> global = this.typeReader.globalType(reader);
                case TAG -> {
                    this.gates.require(WasmFeature.EXCEPTIONS, "tag import", offset);
                    typeIndex = tagType(reader);
                }
                default -> throw new AssertionError("unhandled external kind " + kind);
            }
            this.imports.add(new DecodedImport(offset, module, name, kind, typeIndex, table, memory, global));
            this.importCounts[kind.ordinal()]++;
            tick();
        }
    }

    /**
     * Decodes raw function declarations for later pairing with code entries.
     *
     * @param reader the function-section reader
     */
    private void functionSection(@NotNull final ByteReader reader) {
        final int count = reader.count();
        for (int index = 0; index < count; index++) {
            this.functionOffsets.add(reader.position());
            this.functionTypes.add(reader.u32());
            tick();
        }
    }

    /**
     * Decodes short and extended table definitions.
     *
     * @param reader the table-section reader
     */
    private void tableSection(@NotNull final ByteReader reader) {
        final int count = reader.count();
        for (int index = 0; index < count; index++) {
            final int offset = reader.position();
            final TableType type;
            final DecodedExpression initializer;
            if (reader.peekU8() == 0x40) {
                reader.u8();
                final int zeroOffset = reader.position();
                if (reader.u8() != 0) {
                    throw malformed(zeroOffset, "zero byte expected after 0x40 in a table definition");
                }
                this.gates.require(WasmFeature.FUNCTION_REFERENCES, "table initializer", offset);
                type = this.typeReader.tableType(reader);
                initializer = this.instructions.expression(reader);
            } else {
                type = this.typeReader.tableType(reader);
                initializer = null;
            }
            this.tables.add(new DecodedTable(offset, type, initializer));
            tick();
        }
    }

    /**
     * Decodes defined memory types.
     *
     * @param reader the memory-section reader
     */
    private void memorySection(@NotNull final ByteReader reader) {
        final int count = reader.count();
        for (int index = 0; index < count; index++) {
            final int offset = reader.position();
            this.memories.add(new DecodedMemory(offset, this.typeReader.memoryType(reader)));
            tick();
        }
    }

    /**
     * Decodes defined exception-tag types.
     *
     * @param reader the tag-section reader
     */
    private void tagSection(@NotNull final ByteReader reader) {
        final int count = reader.count();
        for (int index = 0; index < count; index++) {
            final int offset = reader.position();
            this.tags.add(new DecodedTag(offset, tagType(reader)));
            tick();
        }
    }

    /**
     * Decodes one zero-attribute tag type.
     *
     * @param reader the current section reader
     * @return the raw unsigned function-type index
     * @throws DecodeFailure if the attribute byte is non-zero
     */
    private long tagType(@NotNull final ByteReader reader) {
        final int attributeOffset = reader.position();
        final int attribute = reader.u8();
        if (attribute != 0) {
            throw malformed(attributeOffset, "malformed tag attribute " + hexByte(attribute));
        }
        return reader.u32();
    }

    /**
     * Decodes global types and structurally checked initializer expressions.
     *
     * @param reader the global-section reader
     */
    private void globalSection(@NotNull final ByteReader reader) {
        final int count = reader.count();
        for (int index = 0; index < count; index++) {
            final int offset = reader.position();
            final GlobalType type = this.typeReader.globalType(reader);
            this.globals.add(new DecodedGlobal(offset, type, this.instructions.expression(reader)));
            tick();
        }
    }

    /**
     * Decodes export names, kinds and raw indices.
     *
     * @param reader the export-section reader
     */
    private void exportSection(@NotNull final ByteReader reader) {
        final int count = reader.count();
        for (int index = 0; index < count; index++) {
            final int offset = reader.position();
            final String name = reader.name();
            final int kindOffset = reader.position();
            final ExternKind kind = externKind(reader.u8(), kindOffset, "export");
            if (kind == ExternKind.TAG) {
                this.gates.require(WasmFeature.EXCEPTIONS, "tag export", offset);
            }
            this.exports.add(new DecodedExport(offset, name, kind, reader.u32()));
            tick();
        }
    }

    /**
     * Decodes every element-segment grammar form from flags zero through seven.
     *
     * @param reader the element-section reader
     */
    private void elementSection(@NotNull final ByteReader reader) {
        final int count = reader.count();
        for (int segment = 0; segment < count; segment++) {
            final int offset = reader.position();
            final long rawFlags = reader.u32();
            if (rawFlags > 7) {
                throw malformed(offset, "malformed element segment flags " + rawFlags);
            }
            final int flags = (int) rawFlags;
            if (flags == 1 || flags == 5) {
                this.gates.require(WasmFeature.BULK_MEMORY, "element segment flags " + flags, offset);
            } else if (flags == 3 || flags == 4 || flags == 7) {
                this.gates.require(WasmFeature.REFERENCE_TYPES, "element segment flags " + flags, offset);
            }
            final SegmentMode mode = switch (flags) {
                case 1, 5 -> SegmentMode.PASSIVE;
                case 3, 7 -> SegmentMode.DECLARATIVE;
                default -> SegmentMode.ACTIVE;
            };
            long tableIndex = 0;
            DecodedExpression offsetExpression = null;
            if (flags == 2 || flags == 6) {
                tableIndex = reader.u32();
            }
            if (mode == SegmentMode.ACTIVE) {
                offsetExpression = this.instructions.expression(reader);
            }
            final RefType type;
            if (flags <= 3) {
                if (flags != 0) {
                    elementKind(reader);
                }
                type = new RefType(false, AbsHeapType.FUNC);
            } else if (flags == 4) {
                type = RefType.FUNCREF;
            } else {
                type = this.typeReader.elementType(reader);
            }
            if (flags < 4) {
                final int itemCount = reader.count();
                final IntValues indices = new IntValues(Math.min(itemCount, 1024));
                for (int item = 0; item < itemCount; item++) {
                    indices.add((int) reader.u32());
                    tick();
                }
                this.elements.add(new DecodedElement(
                        offset, flags, mode, tableIndex, offsetExpression, type, indices.toArray(), null));
            } else {
                final int itemCount = reader.count();
                final List<DecodedExpression> expressions = new ArrayList<>(Math.min(itemCount, 1024));
                for (int item = 0; item < itemCount; item++) {
                    expressions.add(this.instructions.expression(reader));
                    tick();
                }
                this.elements.add(new DecodedElement(
                        offset,
                        flags,
                        mode,
                        tableIndex,
                        offsetExpression,
                        type,
                        null,
                        expressions.toArray(DecodedExpression[]::new)));
            }
            tick();
        }
    }

    /**
     * Requires the fixed zero element-kind byte.
     *
     * @param reader the current element-segment reader
     * @throws DecodeFailure if the byte is not zero
     */
    private static void elementKind(@NotNull final ByteReader reader) {
        final int offset = reader.position();
        final int kind = reader.u8();
        if (kind != 0) {
            throw malformed(offset, "malformed element kind " + hexByte(kind));
        }
    }

    /**
     * Decodes code entries, grouped locals and checked body expressions.
     *
     * @param reader the code-section reader
     * @param sectionOffset the code section-id byte offset
     */
    private void codeSection(@NotNull final ByteReader reader, final int sectionOffset) {
        this.codeSectionOffset = sectionOffset;
        final int count = reader.count();
        if (count != this.functionTypes.size()) {
            throw malformed(
                    sectionOffset,
                    "function and code section have inconsistent lengths: " + this.functionTypes.size()
                            + " declarations, " + count + " bodies");
        }
        for (int function = 0; function < count; function++) {
            this.cancellation.checkCancelled();
            final int entryOffset = reader.position();
            final long size = reader.u32();
            if (size > reader.remaining()) {
                throw sizeMismatch(
                        entryOffset,
                        "code entry " + function,
                        "declares " + size + " bytes but only " + reader.remaining() + " remain");
            }
            final int bodyOffset = reader.position();
            final int bodyEnd = bodyOffset + (int) size;
            final ByteReader bodyReader = new ByteReader(
                    this.bytes,
                    bodyOffset,
                    bodyEnd,
                    "code entry " + function,
                    entryOffset,
                    false);
            final int localsOffset = bodyReader.position();
            final int localGroups = bodyReader.count();
            final List<DecodedFunction.LocalGroup> groups = new ArrayList<>(Math.min(localGroups, 1024));
            long localCount = 0;
            for (int group = 0; group < localGroups; group++) {
                final long declared = bodyReader.u32();
                final ValType type = this.typeReader.valueType(bodyReader);
                if (declared > 0xFFFF_FFFFL - localCount) {
                    throw malformed(localsOffset, "too many locals: " + (localCount + declared) + " declared");
                }
                localCount += declared;
                groups.add(new DecodedFunction.LocalGroup(declared, type));
                tick();
            }
            if (localCount > this.limits.maxFunctionLocals()) {
                throw limitExceeded(
                        localsOffset,
                        "number of locals in a function",
                        localCount,
                        this.limits.maxFunctionLocals());
            }
            final DecodedExpression expression = this.instructions.expression(bodyReader);
            if (this.instructions.usedDataIndex() && this.dataCount < 0) {
                throw malformed(
                        this.instructions.dataUseOffset(),
                        "data count section required by " + this.instructions.dataUseName());
            }
            if (!bodyReader.atEnd()) {
                throw malformed(
                        bodyReader.position(),
                        "unexpected bytes after the final end of code entry " + function);
            }
            this.functions.add(new DecodedFunction(
                    this.functionOffsets.get(function),
                    entryOffset,
                    bodyOffset,
                    bodyEnd,
                    this.functionTypes.get(function),
                    groups,
                    localCount,
                    expression));
            reader.skip((int) size);
            tick();
        }
    }

    /**
     * Decodes active and passive data segments with exact copied payloads.
     *
     * @param reader the data-section reader
     * @param sectionOffset the data section-id byte offset
     */
    private void dataSection(@NotNull final ByteReader reader, final int sectionOffset) {
        this.dataSectionOffset = sectionOffset;
        final int count = reader.count();
        for (int segment = 0; segment < count; segment++) {
            final int offset = reader.position();
            final long rawFlags = reader.u32();
            if (rawFlags > 2) {
                throw malformed(offset, "malformed data segment flags " + rawFlags);
            }
            final int flags = (int) rawFlags;
            if (flags == 1) {
                this.gates.require(WasmFeature.BULK_MEMORY, "data segment flags 1", offset);
            }
            final SegmentMode mode = flags == 1 ? SegmentMode.PASSIVE : SegmentMode.ACTIVE;
            final long memoryIndex = flags == 2 ? reader.u32() : 0;
            final DecodedExpression offsetExpression = mode == SegmentMode.ACTIVE
                    ? this.instructions.expression(reader)
                    : null;
            final long payloadSize = reader.u32();
            if (payloadSize > reader.remaining()) {
                throw sizeMismatch(
                        offset,
                        "data segment " + segment,
                        "declares " + payloadSize + " bytes but only " + reader.remaining() + " remain");
            }
            final int payloadOffset = reader.position();
            final byte[] payload = reader.bytes((int) payloadSize);
            this.data.add(new DecodedData(
                    offset,
                    flags,
                    mode,
                    memoryIndex,
                    offsetExpression,
                    payloadOffset,
                    payload));
            tick();
        }
    }

    /**
     * Enforces function/code and data-count/data side conditions after the section loop.
     *
     * @throws DecodeFailure if a binary-module side condition fails
     */
    private void finishModuleSideConditions() {
        if (this.codeSectionOffset < 0 && !this.functionTypes.isEmpty()) {
            throw malformed(
                    this.bytes.length,
                    "function and code section have inconsistent lengths: " + this.functionTypes.size()
                            + " declarations, 0 bodies");
        }
        if (this.dataCount >= 0 && this.dataCount != this.data.size()) {
            final int offset = this.dataSectionOffset >= 0 ? this.dataSectionOffset : this.bytes.length;
            throw malformed(
                    offset,
                    "data count and data section have inconsistent lengths: " + this.dataCount
                            + " declared, " + this.data.size() + " segments");
        }
    }

    /**
     * Accumulates raw unsigned index patterns without sizing an allocation from an untrusted count.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class IntValues {

        /**
         * Mutable storage grown geometrically from a bounded initial capacity.
         */
        private int @NotNull [] values;

        /**
         * Number of initialized values.
         */
        private int size;

        /**
         * Creates an accumulator with a caller-bounded initial capacity.
         *
         * @param initialCapacity the capacity from zero through 1,024
         */
        IntValues(final int initialCapacity) {
            this.values = new int[initialCapacity];
        }

        /**
         * Appends one raw unsigned index pattern.
         *
         * @param value the raw pattern
         */
        void add(final int value) {
            if (this.size == this.values.length) {
                final int capacity = this.values.length == 0 ? 1 : Math.multiplyExact(this.values.length, 2);
                this.values = Arrays.copyOf(this.values, capacity);
            }
            this.values[this.size++] = value;
        }

        /**
         * Returns a trimmed copy of initialized values.
         *
         * @return a fresh exact-size array
         */
        int @NotNull [] toArray() {
            return Arrays.copyOf(this.values, this.size);
        }
    }

    /**
     * Maps and validates one import or export external-kind byte.
     *
     * @param code the unsigned kind byte
     * @param offset the kind byte offset
     * @param context {@code import} or {@code export}
     * @return the corresponding external kind
     * @throws DecodeFailure if the byte is outside zero through four
     */
    @NotNull
    private static ExternKind externKind(final int code, final int offset, @NotNull final String context) {
        for (final ExternKind kind : EXTERN_KINDS) {
            if (kind.byteCode() == code) {
                return kind;
            }
        }
        throw malformed(offset, "malformed " + context + " kind " + hexByte(code));
    }

    /**
     * Creates a general malformed-module failure.
     *
     * @param offset the failing byte offset
     * @param detail the bounded grammar detail
     * @return the stackless failure to throw
     */
    @NotNull
    private static DecodeFailure malformed(final int offset, @NotNull final String detail) {
        return new DecodeFailure(new WasmProblem(
                WasmCodes.MALFORMED_MODULE,
                offset,
                List.of(Arg.text("detail", detail))));
    }

    /**
     * Creates a sized-construct mismatch failure.
     *
     * @param offset the construct's first byte offset
     * @param construct the bounded construct name
     * @param detail the bounded mismatch detail
     * @return the stackless failure to throw
     */
    @NotNull
    private static DecodeFailure sizeMismatch(final int offset, @NotNull final String construct,
                                              @NotNull final String detail) {
        return new DecodeFailure(new WasmProblem(
                WasmCodes.SIZE_MISMATCH,
                offset,
                List.of(Arg.text("construct", construct), Arg.text("detail", detail))));
    }

    /**
     * Creates a physical module-truncation failure.
     *
     * @param offset the terminal or enclosing offset
     * @param detail the bounded truncation detail
     * @return the stackless failure to throw
     */
    @NotNull
    private static DecodeFailure unexpectedEnd(final int offset, @NotNull final String detail) {
        return new DecodeFailure(new WasmProblem(
                WasmCodes.UNEXPECTED_END,
                offset,
                List.of(Arg.text("detail", detail))));
    }

    /**
     * Creates a decoder resource-limit failure.
     *
     * @param offset the construct offset
     * @param limit the bounded limit name
     * @param actual the observed value
     * @param maximum the configured maximum
     * @return the stackless failure to throw
     */
    @NotNull
    static DecodeFailure limitExceeded(final int offset, @NotNull final String limit, final long actual,
                                       final long maximum) {
        return new DecodeFailure(new WasmProblem(
                WasmCodes.DECODE_LIMIT_EXCEEDED,
                offset,
                List.of(
                        Arg.text("limit", limit),
                        Arg.number("actual", actual),
                        Arg.number("maximum", maximum))));
    }

    /**
     * Renders one unsigned byte as a stable two-digit hexadecimal value.
     *
     * @param value the unsigned byte
     * @return text in the form {@code 0x0a}
     */
    @NotNull
    private static String hexByte(final int value) {
        final String digits = Integer.toHexString(value & 0xFF);
        return digits.length() == 1 ? "0x0" + digits : "0x" + digits;
    }

    /**
     * Renders one 32-bit word as eight lower-case hexadecimal digits.
     *
     * @param value the raw word
     * @return text in the form {@code 0x0001000d}
     */
    @NotNull
    private static String hexWord(final int value) {
        final String digits = Integer.toHexString(value);
        return "0x" + "0".repeat(8 - digits.length()) + digits;
    }
}
