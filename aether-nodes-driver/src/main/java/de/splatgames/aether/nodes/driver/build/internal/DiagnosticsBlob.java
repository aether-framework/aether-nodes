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

package de.splatgames.aether.nodes.driver.build.internal;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.control.CancelledException;
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import de.splatgames.aether.nodes.diagnostic.code.CodeRegistry;
import de.splatgames.aether.nodes.driver.input.UnitId;
import de.splatgames.aether.nodes.driver.internal.StrictUtf8;
import de.splatgames.aether.nodes.driver.report.JsonLinesDiagnosticReader;
import de.splatgames.aether.nodes.driver.report.JsonLinesDiagnosticWriter;
import de.splatgames.aether.nodes.driver.report.JsonLinesReadResult;
import de.splatgames.aether.nodes.driver.report.UnitNumbering;
import de.splatgames.aether.nodes.json.Json;
import de.splatgames.aether.nodes.json.JsonArray;
import de.splatgames.aether.nodes.json.JsonNumber;
import de.splatgames.aether.nodes.json.JsonObject;
import de.splatgames.aether.nodes.json.JsonString;
import de.splatgames.aether.nodes.json.JsonValue;
import de.splatgames.aether.nodes.json.JsonWriter;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.SourceId;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceOrigin;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.load.LoadResult;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.StringReader;
import java.io.StringWriter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Serializes finished job diagnostics together with a replayable source-unit table.
 *
 * <p>The final JSON Lines record maps dense wire unit numbers to planned roots, root-relative resources, or included
 * resources and their directive spans. Replay rebuilds parent chains iteratively and rejects every malformed, lossy, or
 * unknown reference as cache corruption.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class DiagnosticsBlob {

    /**
     * Maximum included-parent chain accepted from cache data.
     */
    private static final int MAX_PARENT_DEPTH = 4_096;

    /**
     * Prevents construction of the format utility.
     */
    private DiagnosticsBlob() {
    }

    /**
     * Writes a replayable diagnostics stream that permits every planned root source.
     *
     * @param diagnostics finished job diagnostics
     * @param sources source lineage
     * @param scannedRoots planned root ids mapped to units
     * @param resolver root-relative reference mapper
     * @param codes registry used by the trial replay
     * @param cancellation cancellation token
     * @return strict UTF-8 blob, or {@code null} when any model value cannot be replayed exactly
     * @throws NullPointerException if an argument is {@code null}
     * @throws CancelledException if cancellation is observed
     */
    @Nullable
    static byte[] write(@NotNull final DiagnosticList diagnostics,
            @NotNull final SourceMap sources,
            @NotNull final Map<SourceId, UnitId> scannedRoots,
            @NotNull final RecordingResolver resolver,
            @NotNull final CodeRegistry codes,
            @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(scannedRoots, "scannedRoots");
        return write(
                diagnostics, sources, scannedRoots, Set.copyOf(scannedRoots.values()), resolver, codes, cancellation);
    }

    /**
     * Writes a replayable diagnostics stream limited to roots whose text participates in the owner job's action key.
     *
     * @param diagnostics finished job diagnostics
     * @param sources source lineage
     * @param scannedRoots planned root ids mapped to units
     * @param cacheableUnits units of the job owning the diagnostic list
     * @param resolver root-relative reference mapper
     * @param codes registry used by the trial replay
     * @param cancellation cancellation token
     * @return strict UTF-8 blob, or {@code null} when any model value cannot be replayed exactly
     * @throws NullPointerException if an argument is {@code null}
     * @throws CancelledException if cancellation is observed
     */
    static byte @Nullable [] write(@NotNull final DiagnosticList diagnostics,
            @NotNull final SourceMap sources,
            @NotNull final Map<SourceId, UnitId> scannedRoots,
            @NotNull final Set<UnitId> cacheableUnits,
            @NotNull final RecordingResolver resolver,
            @NotNull final CodeRegistry codes,
            @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(diagnostics, "diagnostics");
        Objects.requireNonNull(sources, "sources");
        Objects.requireNonNull(scannedRoots, "scannedRoots");
        Objects.requireNonNull(cacheableUnits, "cacheableUnits");
        Objects.requireNonNull(resolver, "resolver");
        Objects.requireNonNull(codes, "codes");
        Objects.requireNonNull(cancellation, "cancellation");
        for (final Diagnostic diagnostic : diagnostics) {
            cancellation.checkCancelled();
            if (diagnostic.payload() != null) {
                return null;
            }
        }
        final StringWriter text = new StringWriter();
        final UnitNumbering numbering = UnitNumbering.create();
        try (JsonLinesDiagnosticWriter writer = JsonLinesDiagnosticWriter.builder(text, sources)
                .unitNumbering(numbering)
                .build()) {
            for (final Diagnostic diagnostic : diagnostics) {
                cancellation.checkCancelled();
                writer.accept(diagnostic);
            }
        }
        final String diagnosticsText = text.toString();
        if (!diagnostics.isEmpty()) {
            final JsonLinesReadResult trial = JsonLinesDiagnosticReader.read(
                    new StringReader(diagnosticsText), sources, codes, numbering::find, cancellation);
            if (!trial.isExact() || !trial.diagnostics().equals(diagnostics)) {
                return null;
            }
        }
        final List<UnitRecord> records = new ArrayList<>();
        for (int number = 0; number < numbering.size(); number++) {
            cancellation.checkCancelled();
            final SourceId id = Objects.requireNonNull(numbering.find(number), "numbered source");
            final SourceUnit unit = sources.findUnit(id);
            if (unit == null) {
                return null;
            }
            final UnitId planned = scannedRoots.get(id);
            if (unit.origin() instanceof SourceOrigin.Root && planned != null) {
                if (!cacheableUnits.contains(planned)) {
                    return null;
                }
                records.add(UnitRecord.unit(number, planned));
                continue;
            }
            final ResourceId resource = unit.resource();
            if (unit.origin() instanceof SourceOrigin.Root) {
                if (resource == null || !resolver.isRootRelative(resource) || !resolver.hasRecordedLoad(resource)) {
                    return null;
                }
                records.add(UnitRecord.resource(number, resolver.reference(resource)));
                continue;
            }
            if (unit.origin() instanceof SourceOrigin.Included included) {
                if (resource == null || !resolver.isRootRelative(resource) || !resolver.hasRecordedLoad(resource)) {
                    return null;
                }
                final Span directive = included.directive();
                records.add(UnitRecord.included(
                        number,
                        resolver.reference(resource),
                        numbering.applyAsInt(directive.unit()),
                        directive.start(),
                        directive.end()));
                continue;
            }
            return null;
        }
        final JsonWriter table = JsonWriter.compact().beginObject()
                .name("type").value("cache-units")
                .name("version").value(1)
                .name("units").beginArray();
        for (final UnitRecord record : records) {
            table.beginObject()
                    .name("number").value(record.number())
                    .name("kind").value(record.kind());
            if (record.unit() != null) {
                table.name("unit").value(record.unit().toWire());
            }
            if (record.resource() != null) {
                table.name("resource").value(record.resource());
            }
            if (record.parent() >= 0) {
                table.name("parent").value(record.parent())
                        .name("start").value(record.start())
                        .name("end").value(record.end());
            }
            table.endObject();
        }
        table.endArray().endObject();
        text.append(table.toJson()).append('\n');
        return StrictUtf8.encode(text.toString());
    }

    /**
     * Replays a diagnostics blob against the current build lineage.
     *
     * @param blob cached bytes
     * @param sources source lineage
     * @param units planned units
     * @param resolver resource snapshot and reference mapper
     * @param codes diagnostic code registry
     * @param cancellation cancellation token
     * @return exact list or corruption detail
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    static Replay replay(@NotNull final byte @NotNull [] blob,
            @NotNull final SourceMap sources,
            @NotNull final Map<UnitId, LoadedUnit> units,
            @NotNull final RecordingResolver resolver,
            @NotNull final CodeRegistry codes,
            @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(blob, "blob");
        Objects.requireNonNull(sources, "sources");
        Objects.requireNonNull(units, "units");
        Objects.requireNonNull(resolver, "resolver");
        Objects.requireNonNull(codes, "codes");
        Objects.requireNonNull(cancellation, "cancellation");
        final String text;
        try {
            text = java.nio.charset.StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(java.nio.charset.CodingErrorAction.REPORT)
                    .onUnmappableCharacter(java.nio.charset.CodingErrorAction.REPORT)
                    .decode(java.nio.ByteBuffer.wrap(blob))
                    .toString();
        } catch (final java.nio.charset.CharacterCodingException _) {
            return Replay.corrupt("malformed UTF-8");
        }
        final int logicalEnd = text.endsWith("\n") ? text.length() - 1 : text.length();
        final int separator = text.lastIndexOf('\n', logicalEnd - 1);
        final String diagnosticsText = separator < 0 ? "" : text.substring(0, separator + 1);
        final String tableText = text.substring(separator + 1, logicalEnd);
        final List<UnitRecord> records = parseTable(tableText);
        if (records == null) {
            return Replay.corrupt("missing or malformed unit table");
        }
        final SourceId[] ids = new SourceId[records.size()];
        final byte[] states = new byte[records.size()];
        for (int index = 0; index < records.size(); index++) {
            cancellation.checkCancelled();
            if (!materialize(index, records, ids, states, sources, units, resolver, cancellation)) {
                return Replay.corrupt("unrestorable unit " + index);
            }
        }
        final JsonLinesReadResult read;
        try {
            read = JsonLinesDiagnosticReader.read(
                    new StringReader(diagnosticsText), sources, codes,
                    number -> number < 0 || number >= ids.length ? null : ids[number], cancellation);
        } catch (final CancelledException cancelled) {
            throw cancelled;
        } catch (final RuntimeException _) {
            return Replay.corrupt("malformed diagnostic stream");
        }
        if (!read.isExact()) {
            return Replay.corrupt("dropped " + read.droppedDiagnostics() + " diagnostics, "
                    + read.droppedLocations() + " locations, " + read.malformedRecords()
                    + " malformed, " + read.adHocCodes() + " ad-hoc codes");
        }
        return Replay.exact(read.diagnostics());
    }

    /**
     * Materializes one record and any unresolved parent chain without recursion.
     *
     * @param start record index
     * @param records parsed records
     * @param ids materialized source ids
     * @param states zero unseen, one active, two complete
     * @param sources source map
     * @param units planned unit state
     * @param resolver resource resolver
     * @param cancellation cancellation token
     * @return whether the chain was valid and materialized
     */
    private static boolean materialize(final int start,
            @NotNull final List<UnitRecord> records,
            @NotNull final SourceId @NotNull [] ids,
            @NotNull final byte @NotNull [] states,
            @NotNull final SourceMap sources,
            @NotNull final Map<UnitId, LoadedUnit> units,
            @NotNull final RecordingResolver resolver,
            @NotNull final Cancellation cancellation) {
        if (states[start] == 2) {
            return true;
        }
        final int[] stack = new int[Math.min(records.size(), MAX_PARENT_DEPTH + 1)];
        int size = 0;
        int current = start;
        while (states[current] != 2) {
            cancellation.checkCancelled();
            if (states[current] == 1 || size == stack.length || size >= MAX_PARENT_DEPTH) {
                return false;
            }
            states[current] = 1;
            stack[size++] = current;
            final UnitRecord record = records.get(current);
            if (record.parent() < 0) {
                break;
            }
            if (record.parent() >= records.size()) {
                return false;
            }
            current = record.parent();
        }
        while (size > 0) {
            final int index = stack[--size];
            final UnitRecord record = records.get(index);
            final SourceUnit source;
            try {
                source = switch (record.kind()) {
                    case "unit" -> {
                        final LoadedUnit unit = units.get(record.unit());
                        yield unit == null ? null : unit.source();
                    }
                    case "resource" -> loadRoot(record, sources, resolver, cancellation);
                    case "included" -> loadIncluded(record, ids, sources, resolver, cancellation);
                    default -> null;
                };
            } catch (final CancelledException cancelled) {
                throw cancelled;
            } catch (final RuntimeException _) {
                return false;
            }
            if (source == null) {
                return false;
            }
            ids[index] = source.id();
            states[index] = 2;
        }
        return true;
    }

    /**
     * Loads or finds one resource root.
     *
     * @param record resource record
     * @param sources source map
     * @param resolver resolver
     * @param cancellation token
     * @return source unit or {@code null}
     */
    @Nullable
    private static SourceUnit loadRoot(@NotNull final UnitRecord record,
            @NotNull final SourceMap sources,
            @NotNull final RecordingResolver resolver,
            @NotNull final Cancellation cancellation) {
        final ResourceId resource = resolver.parseReference(record.resource());
        if (resource == null) {
            return null;
        }
        final SourceUnit existing = sources.findRoot(resource);
        if (existing != null) {
            return existing;
        }
        return switch (resolver.loadUnrecorded(resource, cancellation)) {
            case LoadResult.Loaded loaded -> sources.addRoot(loaded.text(), resource);
            case LoadResult.Failed _ -> null;
        };
    }

    /**
     * Loads one included resource after its parent was materialized.
     *
     * @param record included record
     * @param ids materialized ids
     * @param sources source map
     * @param resolver resolver
     * @param cancellation token
     * @return included unit or {@code null}
     */
    @Nullable
    private static SourceUnit loadIncluded(@NotNull final UnitRecord record,
            @NotNull final SourceId @NotNull [] ids,
            @NotNull final SourceMap sources,
            @NotNull final RecordingResolver resolver,
            @NotNull final Cancellation cancellation) {
        final ResourceId resource = resolver.parseReference(record.resource());
        final SourceId parent = ids[record.parent()];
        if (resource == null || parent == null) {
            return null;
        }
        final SourceUnit parentUnit = sources.findUnit(parent);
        if (parentUnit == null) {
            return null;
        }
        final Span directive = parentUnit.span(record.start(), record.end());
        return switch (resolver.loadUnrecorded(resource, cancellation)) {
            case LoadResult.Loaded loaded -> sources.addIncluded(directive, loaded.text(), resource);
            case LoadResult.Failed _ -> null;
        };
    }

    /**
     * Parses and validates the final cache-unit table.
     *
     * @param text final JSON line
     * @return dense records, or {@code null}
     */
    @Nullable
    private static List<UnitRecord> parseTable(@NotNull final String text) {
        try {
            final JsonValue value = Json.parse(text);
            if (!(value instanceof JsonObject object)
                    || !string(object.find("type"), "cache-units")
                    || integer(object.find("version")) != 1
                    || !(object.find("units") instanceof JsonArray units)) {
                return null;
            }
            final UnitRecord[] records = new UnitRecord[units.size()];
            for (final JsonValue item : units.elements()) {
                if (!(item instanceof JsonObject record)) {
                    return null;
                }
                final int number = integer(record.find("number"));
                final String kind = string(record.find("kind"));
                if (number < 0 || number >= records.length || records[number] != null || kind == null) {
                    return null;
                }
                records[number] = switch (kind) {
                    case "unit" -> UnitRecord.unit(number, UnitId.parse(requiredString(record, "unit")));
                    case "resource" -> UnitRecord.resource(number, requiredString(record, "resource"));
                    case "included" -> UnitRecord.included(
                            number,
                            requiredString(record, "resource"),
                            integer(record.find("parent")),
                            integer(record.find("start")),
                            integer(record.find("end")));
                    default -> null;
                };
                if (records[number] == null || records[number].parent() < -1
                        || records[number].start() < 0 || records[number].end() < records[number].start()) {
                    return null;
                }
            }
            if (Arrays.asList(records).contains(null)) {
                return null;
            }
            return List.of(records);
        } catch (final RuntimeException _) {
            return null;
        }
    }

    /**
     * Reads one required JSON string member.
     *
     * @param object object
     * @param name member name
     * @return string value
     * @throws IllegalArgumentException if the member is absent or not a string
     */
    @NotNull
    private static String requiredString(@NotNull final JsonObject object, @NotNull final String name) {
        final String value = string(object.find(name));
        if (value == null) {
            throw new IllegalArgumentException("missing string " + name);
        }
        return value;
    }

    /**
     * Extracts a string or returns {@code null}.
     *
     * @param value JSON value
     * @return text or {@code null}
     */
    @Nullable
    private static String string(@Nullable final JsonValue value) {
        return value instanceof JsonString text ? text.value() : null;
    }

    /**
     * Tests one JSON string against a literal.
     *
     * @param value JSON value
     * @param expected expected text
     * @return whether equal
     */
    private static boolean string(@Nullable final JsonValue value, @NotNull final String expected) {
        return value instanceof JsonString text && text.value().equals(expected);
    }

    /**
     * Extracts one exact integer, returning a sentinel for non-numbers.
     *
     * @param value JSON value
     * @return integer or {@link Integer#MIN_VALUE}
     */
    private static int integer(@Nullable final JsonValue value) {
        if (!(value instanceof JsonNumber number)) {
            return Integer.MIN_VALUE;
        }
        try {
            return number.intValueExact();
        } catch (final ArithmeticException _) {
            return Integer.MIN_VALUE;
        }
    }

    /**
     * Describes one unit-table row.
     *
     * @param number dense wire number
     * @param kind unit, resource, or included
     * @param unit planned unit for unit rows
     * @param resource stable resource reference
     * @param parent included parent number, or negative
     * @param start directive start
     * @param end directive end
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record UnitRecord(int number,
            @NotNull String kind,
            @Nullable UnitId unit,
            @Nullable String resource,
            int parent,
            int start,
            int end) {

        /**
         * Validates required kind text.
         *
         * @throws NullPointerException if {@code kind} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        private UnitRecord {
            Objects.requireNonNull(kind, "kind");
        }

        /**
         * Creates a planned-unit row.
         *
         * @param number dense number
         * @param unit planned unit id
         * @return row
         * @throws NullPointerException if {@code unit} is {@code null}
         */
        @NotNull
        static UnitRecord unit(final int number, @NotNull final UnitId unit) {
            return new UnitRecord(number, "unit", Objects.requireNonNull(unit, "unit"), null, -1, 0, 0);
        }

        /**
         * Creates a resource-root row.
         *
         * @param number dense number
         * @param resource stable reference
         * @return row
         * @throws NullPointerException if {@code resource} is {@code null}
         */
        @NotNull
        static UnitRecord resource(final int number, @NotNull final String resource) {
            return new UnitRecord(number, "resource", null,
                    Objects.requireNonNull(resource, "resource"), -1, 0, 0);
        }

        /**
         * Creates an included-resource row.
         *
         * @param number dense number
         * @param resource stable reference
         * @param parent parent number
         * @param start directive start
         * @param end directive end
         * @return row
         * @throws NullPointerException if {@code resource} is {@code null}
         */
        @NotNull
        static UnitRecord included(final int number,
                @NotNull final String resource,
                final int parent,
                final int start,
                final int end) {
            return new UnitRecord(number, "included", null,
                    Objects.requireNonNull(resource, "resource"), parent, start, end);
        }
    }

    /**
     * Carries either an exact replay list or deterministic corruption detail.
     *
     * @param diagnostics exact diagnostics or {@code null}
     * @param detail corruption detail or {@code null}
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Replay(@Nullable DiagnosticList diagnostics, @Nullable String detail) {

        /**
         * Requires exactly one result component.
         *
         * @throws IllegalArgumentException if both or neither component is present
         */
        @SuppressWarnings("RequireJavadocComplete")
        Replay {
            if ((diagnostics == null) == (detail == null)) {
                throw new IllegalArgumentException("replay must be exact or corrupt");
            }
        }

        /**
         * Creates an exact replay.
         *
         * @param diagnostics exact list
         * @return exact result
         * @throws NullPointerException if {@code diagnostics} is {@code null}
         */
        @NotNull
        static Replay exact(@NotNull final DiagnosticList diagnostics) {
            return new Replay(Objects.requireNonNull(diagnostics, "diagnostics"), null);
        }

        /**
         * Creates a corrupt replay.
         *
         * @param detail corruption detail
         * @return corrupt result
         * @throws NullPointerException if {@code detail} is {@code null}
         */
        @NotNull
        static Replay corrupt(@NotNull final String detail) {
            return new Replay(null, Objects.requireNonNull(detail, "detail"));
        }

        /**
         * Reports whether replay was exact.
         *
         * @return exactness flag
         */
        boolean exact() {
            return this.diagnostics != null;
        }
    }
}
