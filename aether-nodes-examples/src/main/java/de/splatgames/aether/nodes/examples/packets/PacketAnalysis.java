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

package de.splatgames.aether.nodes.examples.packets;

import de.splatgames.aether.nodes.analysis.Declared;
import de.splatgames.aether.nodes.analysis.Resolution;
import de.splatgames.aether.nodes.analysis.ResolutionDiagnostics;
import de.splatgames.aether.nodes.analysis.scope.Scope;
import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.diagnostic.Label;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.diagnostic.report.ErrorReported;
import de.splatgames.aether.nodes.pipeline.ArtifactKey;
import de.splatgames.aether.nodes.pipeline.ErrorPolicy;
import de.splatgames.aether.nodes.pipeline.Phase;
import de.splatgames.aether.nodes.pipeline.PhaseContext;
import de.splatgames.aether.nodes.pipeline.Pipeline;
import de.splatgames.aether.nodes.pipeline.PipelineResult;
import de.splatgames.aether.nodes.pipeline.RunOptions;
import de.splatgames.aether.nodes.pipeline.query.InputDef;
import de.splatgames.aether.nodes.pipeline.query.QueryContext;
import de.splatgames.aether.nodes.pipeline.query.QueryCycleException;
import de.splatgames.aether.nodes.pipeline.query.QueryDef;
import de.splatgames.aether.nodes.pipeline.query.QueryDepthException;
import de.splatgames.aether.nodes.pipeline.query.QueryEvaluator;
import de.splatgames.aether.nodes.source.Span;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static de.splatgames.aether.nodes.examples.packets.PacketSyntax.Field;
import static de.splatgames.aether.nodes.examples.packets.PacketSyntax.Layout;
import static de.splatgames.aether.nodes.examples.packets.PacketSyntax.Ns;

/**
 * Resolves packet declarations and computes bounded fixed byte sizes.
 *
 * <p>The two-phase pipeline first records all declarations and resolves fields, retaining an {@link ErrorReported}
 * proof for each unresolved field. The layout phase then uses one memoized query evaluator for cycle detection, depth
 * bounding and fixed-size reuse. Ordered maps preserve source order for every backend.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class PacketAnalysis {

    /**
     * Size sentinel for an unresolved, poisoned or cyclic layout.
     */
    static final int UNKNOWN = -1;

    /**
     * Size sentinel for a layout exceeding the signed-integer byte range.
     */
    static final int TOO_LARGE = -2;

    /**
     * Primitive packet field types keyed by source spelling.
     */
    @NotNull
    static final Map<String, Builtin> BUILTINS = Map.of(
            "u8", new Builtin("u8", 1, "int"),
            "u16", new Builtin("u16", 2, "int"),
            "i32", new Builtin("i32", 4, "int"),
            "i64", new Builtin("i64", 8, "long"));

    /**
     * Record component names forbidden by the Java language.
     */
    @NotNull
    private static final Set<String> RECORD_MEMBERS = Set.of(
            "clone", "finalize", "getClass", "hashCode", "notify", "notifyAll", "toString", "wait");

    /**
     * Maximum generated record-component parameter slots after the implicit receiver reserves one JVM slot.
     */
    private static final int MAX_RECORD_COMPONENT_SLOTS = 254;

    /**
     * Run seed carrying the generated holder's simple name.
     */
    @NotNull
    static final ArtifactKey<String> HOLDER = ArtifactKey.of("holder");

    /**
     * Query input mapping each layout to field types in declaration order.
     */
    @NotNull
    static final InputDef<Layout, List<FieldType>> FIELDS = InputDef.of("fields");

    // @formatter:off
    // @start region="packetSizeQuery"
    /**
     * Memoized fixed-size query used for nested layouts.
     */
    @NotNull
    static final QueryDef<Layout, Integer> FIXED_SIZE = QueryDef
            .builder("fixedSize", PacketAnalysis::fixedSize)
            .describe(layout -> "computing the size of " + layout.name().text())
            .build();

    /**
     * Computes one layout's byte size and delegates nested structures through the evaluator.
     *
     * <p>The first negative child size wins, so poison suppresses dependent cycles and overflow diagnostics.
     * Accumulation uses {@code long} to detect the first layout that exceeds the supported signed-integer range.
     *
     * @param context active query context
     * @param layout layout whose field input is read
     * @return non-negative byte count, {@link #UNKNOWN}, or {@link #TOO_LARGE}
     */
    @NotNull
    static Integer fixedSize(@NotNull final QueryContext context, @NotNull final Layout layout) {
        long total = 0L;
        for (final FieldType field : context.input(FIELDS, layout)) {
            final int size = switch (field) {
                case Builtin builtin -> builtin.bytes();
                case Nested nested -> context.get(FIXED_SIZE, nested.target());
                case Poison _ -> UNKNOWN;
            };
            if (size < 0) {
                return size;
            }
            total += size;
            if (total > Integer.MAX_VALUE) {
                return TOO_LARGE;
            }
        }
        return (int) total;
    }
    // @end
    // @formatter:on

    // @formatter:off
    // @start region="packetPipeline"
    /**
     * Resolution and fixed-layout phases shared by library and driver entry points.
     */
    @NotNull
    static final Pipeline<List<Layout>, Resolved> ANALYZE = Pipeline.start(
                    Phase.<List<Layout>, Typed>of("resolve", PacketAnalysis::resolve)
                            .withErrorPolicy(ErrorPolicy.CONTINUE))
            .then("layout", PacketAnalysis::layout);
    // @end
    // @formatter:on

    /**
     * Prevents construction of the stateless analysis namespace.
     */
    private PacketAnalysis() {
    }

    /**
     * Represents a resolved field type or an already diagnosed poison value.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    sealed interface FieldType permits Builtin, Nested, Poison {
    }

    /**
     * Describes one primitive wire representation and its generated Java type.
     *
     * @param name packet-language spelling
     * @param bytes fixed wire byte count
     * @param javaType generated Java component type
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Builtin(@NotNull String name, int bytes, @NotNull String javaType) implements FieldType {
    }

    /**
     * Refers to a structure whose fixed size is queried on demand.
     *
     * @param target resolved structure declaration
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Nested(@NotNull Layout target) implements FieldType {
    }

    /**
     * Suppresses dependent failures after field-type resolution already emitted an error.
     *
     * @param proof unforgeable proof of the earlier error
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Poison(@NotNull ErrorReported proof) implements FieldType {
    }

    /**
     * Carries resolved field types from the first pipeline phase.
     *
     * @param layouts immutable declarations in source order
     * @param fields immutable insertion-ordered field-type mapping
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Typed(@NotNull List<Layout> layouts, @NotNull Map<Layout, List<FieldType>> fields) {

        /**
         * Copies the declaration list and preserves map insertion order behind an unmodifiable view.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        Typed {
            layouts = List.copyOf(layouts);
            fields = Collections.unmodifiableMap(new LinkedHashMap<>(fields));
        }
    }

    /**
     * Carries ordered declarations, resolved fields and computed fixed sizes to backends.
     *
     * @param layouts immutable declarations in source order
     * @param fields immutable insertion-ordered field-type mapping
     * @param sizes immutable insertion-ordered fixed-size mapping
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Resolved(@NotNull List<Layout> layouts, @NotNull Map<Layout, List<FieldType>> fields,
                    @NotNull Map<Layout, Integer> sizes) {

        /**
         * Copies lists and preserves both map insertion orders behind unmodifiable views.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        Resolved {
            layouts = List.copyOf(layouts);
            fields = Collections.unmodifiableMap(new LinkedHashMap<>(fields));
            sizes = Collections.unmodifiableMap(new LinkedHashMap<>(sizes));
        }
    }

    /**
     * Runs both analysis phases with caller-owned diagnostics and cancellation.
     *
     * @param layouts parsed declarations in source order
     * @param holder generated holder simple name used by naming checks
     * @param diagnostics open caller-owned diagnostic collector
     * @param cancellation cooperative cancellation token
     * @return terminal pipeline result
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    static PipelineResult<Resolved> analyze(@NotNull final List<Layout> layouts, @NotNull final String holder,
                                            @NotNull final Diagnostics diagnostics,
                                            @NotNull final Cancellation cancellation) {
        return ANALYZE.run(layouts, RunOptions.defaults()
                .withDiagnostics(diagnostics)
                .withCancellation(cancellation)
                .withSeed(HOLDER, holder));
    }

    /**
     * Declares layouts, validates generated names and record-component slots, and resolves every field type.
     *
     * @param context active resolve-phase context
     * @param layouts parsed declarations in source order
     * @return ordered layouts and their resolved field types
     */
    @NotNull
    static Typed resolve(@NotNull final PhaseContext context, @NotNull final List<Layout> layouts) {
        // @formatter:off
        // @start region="packetResolveDeclare"
        final Diagnostics diagnostics = context.diagnostics();
        final Scope<Layout> types = Scope.root();
        final Map<Integer, Layout> ids = new HashMap<>();
        final String holder = context.require(HOLDER);
        for (final Layout layout : layouts) {
            final Declared<Layout> declared = types.declare(layout);
            if (declared instanceof Declared.Duplicate<Layout> duplicate) {
                ResolutionDiagnostics.duplicate(
                        diagnostics,
                        duplicate.rejected().nameSpan(),
                        duplicate.existing().nameSpan(),
                        duplicate.rejected().name());
            }
            validateTypeName(diagnostics, layout, holder);
            if (layout.packet() && layout.packetId() >= 0) {
                final Layout previous = ids.putIfAbsent(layout.packetId(), layout);
                if (previous != null) {
                    final ErrorReported _ = diagnostics.build(
                                    PacketCodes.DUPLICATE_PACKET_ID,
                                    layout.idSpan(),
                                    PacketCodes.DUPLICATE_PACKET_ID.message(
                                            Arg.number("id", layout.packetId()),
                                            Arg.code("name", previous.name().text())))
                            .label(Label.secondary(previous.idSpan(), "first used here"))
                            .emitError();
                }
            }
        }
        types.freeze();
        // @end
        // @formatter:on

        // @formatter:off
        // @start region="packetResolveMembers"
        final Map<Layout, List<FieldType>> fields = new LinkedHashMap<>();
        for (final Layout layout : layouts) {
            final Scope<Field> members = Scope.root();
            final List<FieldType> resolved = new ArrayList<>();
            for (final Field field : layout.fields()) {
                context.checkCancelled();
                final Declared<Field> declared = members.declare(field);
                if (declared instanceof Declared.Duplicate<Field> duplicate) {
                    ResolutionDiagnostics.duplicate(
                            diagnostics,
                            duplicate.rejected().nameSpan(),
                            duplicate.existing().nameSpan(),
                            duplicate.rejected().name());
                }
                validateFieldName(diagnostics, field);
                resolved.add(resolveField(diagnostics, types, field));
            }
            members.freeze();
            validateRecordComponentSlots(diagnostics, layout, resolved);
            fields.putIfAbsent(layout, List.copyOf(resolved));
        }
        return new Typed(layouts, fields);
        // @end
        // @formatter:on
    }

    /**
     * Computes all fixed sizes and emits canonical cycle, depth and overflow diagnostics.
     *
     * @param context active layout-phase context
     * @param typed resolved field types
     * @return ordered layouts, field types and fixed sizes
     */
    @NotNull
    static Resolved layout(@NotNull final PhaseContext context, @NotNull final Typed typed) {
        final QueryEvaluator.Builder builder = QueryEvaluator.builder().cancellation(context.cancellation());
        for (final Layout layout : typed.layouts()) {
            builder.input(FIELDS, layout, typed.fields().get(layout));
        }
        final QueryEvaluator evaluator = builder.build();
        // @formatter:off
        // @start region="packetLayoutCycles"
        final Map<Layout, Integer> sizes = new LinkedHashMap<>();
        boolean depthReported = false;
        for (final Layout layout : typed.layouts()) {
            int size;
            try {
                size = evaluator.get(FIXED_SIZE, layout);
            } catch (final QueryCycleException cycle) {
                if (cycle.cycle().isCanonicalMember(FIXED_SIZE, layout)) {
                    context.diagnostics().emit(cycle.toDiagnostic(layout.nameSpan()));
                }
                size = UNKNOWN;
            } catch (final QueryDepthException depth) {
                if (!depthReported) {
                    context.diagnostics().emit(depth.toDiagnostic(layout.nameSpan()));
                    depthReported = true;
                }
                size = UNKNOWN;
            }
            sizes.put(layout, size);
        }
        // @end
        // @formatter:on
        for (final Layout layout : typed.layouts()) {
            if (sizes.get(layout) == TOO_LARGE && isOverflowOrigin(layout, typed.fields(), sizes)) {
                final ErrorReported _ = context.diagnostics().build(
                                PacketCodes.LAYOUT_TOO_LARGE,
                                layout.nameSpan(),
                                PacketCodes.LAYOUT_TOO_LARGE.message(Arg.code("name", layout.name().text())))
                        .emitError();
            }
        }
        return new Resolved(typed.layouts(), typed.fields(), sizes);
    }

    /**
     * Reports a layout that cannot become a Java record because its canonical constructor has too many slots.
     *
     * <p>Poisoned fields already prevent emission, so they suppress this dependent generated-source diagnostic.
     *
     * @param diagnostics open collector
     * @param layout declaration whose generated record is checked
     * @param fields resolved field types aligned with the layout fields
     */
    private static void validateRecordComponentSlots(@NotNull final Diagnostics diagnostics,
                                                     @NotNull final Layout layout,
                                                     @NotNull final List<FieldType> fields) {
        if (exceedsRecordComponentSlots(fields)) {
            final ErrorReported _ = diagnostics.build(
                            PacketCodes.TOO_MANY_COMPONENT_SLOTS,
                            layout.nameSpan(),
                            PacketCodes.TOO_MANY_COMPONENT_SLOTS.message(Arg.code("name", layout.name().text())))
                    .help("split the layout or use nested structures")
                    .emitError();
        }
    }

    /**
     * Checks the canonical-constructor slot count without needlessly traversing all oversized layouts.
     *
     * @param fields resolved field types aligned with one layout's fields
     * @return {@code true} when generated record components exceed the JVM limit
     */
    private static boolean exceedsRecordComponentSlots(@NotNull final List<FieldType> fields) {
        int slots = 0;
        for (final FieldType field : fields) {
            switch (field) {
                case Builtin builtin -> slots += builtin.name().equals("i64") ? 2 : 1;
                case Nested _ -> slots++;
                case Poison _ -> {
                    return false;
                }
            }
            if (slots > MAX_RECORD_COMPONENT_SLOTS) {
                return true;
            }
        }
        return false;
    }

    /**
     * Validates one type name against generated holder and Java nesting constraints.
     *
     * @param diagnostics open collector
     * @param layout declaration to validate
     * @param holder generated holder simple name
     */
    private static void validateTypeName(@NotNull final Diagnostics diagnostics, @NotNull final Layout layout,
                                         @NotNull final String holder) {
        final String name = layout.name().text();
        if (name.charAt(0) < 'A' || name.charAt(0) > 'Z') {
            reportReserved(
                    diagnostics, layout.nameSpan(), name, "type", "type names start with an upper-case letter");
        }
        if (name.equals(holder)) {
            reportReserved(
                    diagnostics,
                    layout.nameSpan(),
                    name,
                    "type",
                    "the generated holder class is named " + holder);
        }
    }

    /**
     * Validates one field name against generated source and record-component constraints.
     *
     * @param diagnostics open collector
     * @param field field declaration to validate
     */
    private static void validateFieldName(@NotNull final Diagnostics diagnostics, @NotNull final Field field) {
        final String name = field.name().text();
        if (name.charAt(0) < 'a' || name.charAt(0) > 'z') {
            reportReserved(
                    diagnostics, field.nameSpan(), name, "field", "field names start with a lower-case letter");
        }
        if (RECORD_MEMBERS.contains(name)) {
            reportReserved(
                    diagnostics,
                    field.nameSpan(),
                    name,
                    "field",
                    "records cannot have a component named " + name);
        }
        if (name.equals("java")) {
            reportReserved(
                    diagnostics,
                    field.nameSpan(),
                    name,
                    "field",
                    "a field named java hides the java package in the generated code");
        }
    }

    /**
     * Emits the common generated-name diagnostic with a specific actionable help line.
     *
     * @param diagnostics open collector
     * @param span rejected name span
     * @param name rejected name text
     * @param role {@code type} or {@code field}
     * @param help actionable naming rule
     */
    private static void reportReserved(@NotNull final Diagnostics diagnostics, @NotNull final Span span,
                                       @NotNull final String name, @NotNull final String role,
                                       @NotNull final String help) {
        final ErrorReported _ = diagnostics.build(
                        PacketCodes.RESERVED_NAME,
                        span,
                        PacketCodes.RESERVED_NAME.message(
                                Arg.code("name", name), Arg.text("role", role)))
                .help(help)
                .emitError();
    }

    /**
     * Resolves one field type, preserving an error proof rather than emitting dependent failures.
     *
     * @param diagnostics open collector
     * @param types frozen layout scope
     * @param field unresolved field
     * @return primitive, nested structure or poison field type
     */
    @NotNull
    private static FieldType resolveField(@NotNull final Diagnostics diagnostics, @NotNull final Scope<Layout> types,
                                          @NotNull final Field field) {
        final Builtin builtin = BUILTINS.get(field.type().text());
        if (builtin != null) {
            return builtin;
        }
        return switch (types.resolve(field.type(), Ns.TYPE)) {
            case Resolution.Found<Layout>(final Layout target) when !target.packet() -> new Nested(target);
            case Resolution.Found<Layout>(final Layout target) -> new Poison(diagnostics.build(
                            PacketCodes.PACKET_AS_FIELD,
                            field.typeSpan(),
                            PacketCodes.PACKET_AS_FIELD.message(Arg.code("name", target.name().text())))
                    .label(Label.secondary(target.nameSpan(), "declared as a packet here"))
                    .emitError());
            case Resolution.NotFound<Layout> missing -> new Poison(ResolutionDiagnostics.notFound(
                    diagnostics, field.typeSpan(), Ns.TYPE, missing, Layout::nameSpan));
            default -> new Poison(diagnostics.bug(field.typeSpan(), "unexpected resolution result"));
        };
    }

    /**
     * Distinguishes the first layout whose own addition exceeds the size range from dependent layouts.
     *
     * @param layout overflowed layout
     * @param fields resolved fields for every layout
     * @param sizes computed sizes for every layout
     * @return {@code true} when no nested field already carries {@link #TOO_LARGE}
     */
    private static boolean isOverflowOrigin(@NotNull final Layout layout,
                                            @NotNull final Map<Layout, List<FieldType>> fields,
                                            @NotNull final Map<Layout, Integer> sizes) {
        for (final FieldType field : fields.get(layout)) {
            if (field instanceof Nested nested && sizes.get(nested.target()) == TOO_LARGE) {
                return false;
            }
        }
        return true;
    }
}
