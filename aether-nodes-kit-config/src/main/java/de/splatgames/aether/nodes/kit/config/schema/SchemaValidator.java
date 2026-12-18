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

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.diagnostic.message.Message;
import de.splatgames.aether.nodes.diagnostic.report.DiagnosticBuilder;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.diagnostic.report.ErrorReported;
import de.splatgames.aether.nodes.diagnostic.report.Speculation;
import de.splatgames.aether.nodes.kit.config.ConfigPath;
import de.splatgames.aether.nodes.kit.config.Definition;
import de.splatgames.aether.nodes.kit.config.KitConfigCodes;
import de.splatgames.aether.nodes.kit.config.Layer;
import de.splatgames.aether.nodes.kit.config.ResolvedConfig;
import de.splatgames.aether.nodes.kit.config.ResolvedEntry;
import de.splatgames.aether.nodes.kit.config.internal.ResolvedConfigAccess;
import de.splatgames.aether.nodes.kit.config.internal.ValueText;
import de.splatgames.aether.nodes.kit.config.suggest.NameSuggester;
import de.splatgames.aether.nodes.kit.config.value.ConfigValue;
import de.splatgames.aether.nodes.kit.config.value.DeferredValue;
import de.splatgames.aether.nodes.kit.config.value.StringValue;
import de.splatgames.aether.nodes.kit.config.value.TableValue;
import de.splatgames.aether.nodes.kit.config.value.UnknownValue;
import de.splatgames.aether.nodes.source.Span;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Executes one single-threaded schema-validation run with deterministic iterative path and instance walks.
 *
 * <p>Instances separate a reusable table schema from each concrete configuration prefix. Static instances are created
 * in schema depth-first order; additional-key table instances are appended on first visit. Membership sets use hash
 * lookup,
 * while every emitted sequence follows entry, marker, schema declaration, or instance creation order.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class SchemaValidator {

    /**
     * Maximum work units between cancellation checks.
     */
    private static final long POLL_INTERVAL = 256;

    /**
     * Owning immutable schema.
     */
    @NotNull
    private final ConfigSchema schema;

    /**
     * Input resolved configuration.
     */
    @NotNull
    private final ResolvedConfig config;

    /**
     * Validation behavior.
     */
    @NotNull
    private final ValidationOptions options;

    /**
     * Child diagnostic collector for this run.
     */
    @NotNull
    private final Diagnostics diagnostics;

    /**
     * Cooperative cancellation signal.
     */
    @NotNull
    private final Cancellation cancellation;

    /**
     * Per-run first-wins indexes for tables reached only through user code.
     */
    @NotNull
    private final IdentityHashMap<TableSchema, SchemaIndex> dynamicIndexes = new IdentityHashMap<>();

    /**
     * Surviving table markers in configuration order.
     */
    @NotNull
    private final List<Definition> markers;

    /**
     * First surviving marker at each exact path.
     */
    @NotNull
    private final Map<ConfigPath, Definition> firstMarkers = new LinkedHashMap<>();

    /**
     * First surviving marker at each exact path and sequence.
     */
    @NotNull
    private final Map<MarkerKey, Definition> markersBySequence = new HashMap<>();

    /**
     * Unknown prefixes already reported.
     */
    @NotNull
    private final Set<ConfigPath> reportedUnknown = new HashSet<>();

    /**
     * Scalar/table boundaries already reported.
     */
    @NotNull
    private final Set<ConfigPath> reportedShape = new HashSet<>();

    /**
     * Deprecated resolved key paths already reported.
     */
    @NotNull
    private final Set<ConfigPath> reportedDeprecated = new HashSet<>();

    /**
     * Table instances in required-diagnostic order.
     */
    @NotNull
    private final List<TableInstance> instances = new ArrayList<>();

    /**
     * Root table instance.
     */
    @NotNull
    private final TableInstance root;

    /**
     * Number of described top-level entries.
     */
    private int checkedEntries;

    /**
     * Work units observed across all proportional loops.
     */
    private long work;

    /**
     * Next work count requiring a cancellation check.
     */
    private long nextPoll = POLL_INTERVAL;

    /**
     * Creates fresh run state without traversing caller-sized input.
     *
     * @param schema owning configuration schema
     * @param config resolved configuration
     * @param options validation options
     * @param diagnostics child diagnostic collector
     * @param cancellation cancellation signal
     */
    SchemaValidator(@NotNull final ConfigSchema schema,
            @NotNull final ResolvedConfig config,
            @NotNull final ValidationOptions options,
            @NotNull final Diagnostics diagnostics,
            @NotNull final Cancellation cancellation
    ) {
        this.schema = schema;
        this.config = config;
        this.options = options;
        this.diagnostics = diagnostics;
        this.cancellation = cancellation;
        this.markers = ResolvedConfigAccess.markers(config);
        this.root = new TableInstance(schema.root(), null, null, null);
        this.instances.add(this.root);
    }

    /**
     * Validates entries, markers, required declarations, and constructs the selected remainder.
     *
     * @return an immutable result snapshot
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    ValidationResult validate() {
        this.cancellation.checkCancelled();
        this.prepareMarkers();
        this.initializeStaticSubtree(this.root);
        for (final ResolvedEntry entry : this.config.entries()) {
            this.pollWork();
            if (!this.validateEntry(entry)) {
                this.checkedEntries++;
            }
        }
        for (final Definition marker : this.markers) {
            this.pollWork();
            this.validateMarker(marker);
        }
        this.validateRequiredKeys();
        final ResolvedConfig remainder = this.options.mode() == ValidationMode.PARTIAL
                ? ResolvedConfigAccess.retain(this.config, this::isUndescribed)
                : ResolvedConfigAccess.retain(this.config, path -> false);
        return new ValidationResult(this.diagnostics.snapshot(), remainder, this.checkedEntries);
    }

    /**
     * Returns the child collector exposed to active contexts.
     *
     * @return the validation fork
     */
    @NotNull
    Diagnostics diagnostics() {
        return this.diagnostics;
    }

    /**
     * Runs one known nested value type inside an error-observing speculation frame.
     *
     * @param type value type
     * @param value known or unavailable value
     * @param entry top-level resolved entry
     * @param pathText current diagnostic path
     * @param valueSpan current value span, or {@code null}
     * @return validity, with unavailable values accepted
     */
    boolean checkNested(@NotNull final ValueType type,
            @NotNull final ConfigValue value,
            @NotNull final ResolvedEntry entry,
            @NotNull final String pathText,
            @Nullable final Span valueSpan
    ) {
        return this.checkNested(type, value, entry, pathText, valueSpan, valueSpan != null);
    }

    /**
     * Runs one known nested value type with explicit source-edit trust.
     *
     * @param type value type
     * @param value known or unavailable value
     * @param entry top-level resolved entry
     * @param pathText current diagnostic path
     * @param valueSpan current value span, or {@code null}
     * @param valueSpanTrusted whether the span covers exactly this value's source spelling
     * @return validity, with unavailable values accepted
     */
    boolean checkNested(@NotNull final ValueType type,
            @NotNull final ConfigValue value,
            @NotNull final ResolvedEntry entry,
            @NotNull final String pathText,
            @Nullable final Span valueSpan,
            final boolean valueSpanTrusted
    ) {
        try (Speculation speculation = this.diagnostics.speculate()) {
            final boolean valid = this.checkNestedInSpeculation(
                    type, value, entry, pathText, valueSpan, valueSpanTrusted, speculation);
            speculation.commit();
            return valid;
        }
    }

    /**
     * Runs one nested type in an alternative's already-open speculation frame.
     *
     * @param type value type
     * @param value known or unavailable value
     * @param entry top-level resolved entry
     * @param pathText current diagnostic path
     * @param valueSpan current value span, or {@code null}
     * @param valueSpanTrusted whether the span covers exactly this value's source spelling
     * @param speculation fresh frame observing this type's diagnostics
     * @return validity, with unavailable values accepted
     */
    boolean checkNestedInSpeculation(@NotNull final ValueType type,
            @NotNull final ConfigValue value,
            @NotNull final ResolvedEntry entry,
            @NotNull final String pathText,
            @Nullable final Span valueSpan,
            final boolean valueSpanTrusted,
            @NotNull final Speculation speculation
    ) {
        this.pollWork();
        if (value instanceof UnknownValue || value instanceof DeferredValue) {
            this.reportUnavailable(value, pathText, valueSpan);
            return true;
        }
        final ValidationContext context = new ValidationContext(this, entry, pathText, valueSpan, valueSpanTrusted);
        try {
            final boolean valid = type.check(value, context);
            if (!valid && !speculation.hasErrors()) {
                this.typeMismatch(context, requireDescription(type), value.typeName());
            }
            return valid;
        } finally {
            context.close();
        }
    }

    /**
     * Emits the standard type mismatch for an active context.
     *
     * @param context active location
     * @param expected expected description
     * @param found found type name
     * @return emitted error proof
     */
    @SuppressWarnings("CheckReturnValue")
    @NotNull
    ErrorReported typeMismatch(@NotNull final ValidationContext context,
            @NotNull final String expected,
            @NotNull final String found
    ) {
        final Span span = context.valueSpan();
        final Message message = KitConfigCodes.TYPE_MISMATCH.template().bind(
                Arg.code("path", context.pathText()),
                Arg.text("expected", expected),
                Arg.text("found", found));
        final DiagnosticBuilder builder = this.diagnostics.build(KitConfigCodes.TYPE_MISMATCH, span, message);
        if (span != null) {
            builder.primaryLabel("expected " + expected);
        }
        if (context.entry().provenance().winner().layer().equals(Layer.SCHEMA_DEFAULTS)) {
            builder.note("the value is a schema default");
        }
        return builder.emitError();
    }

    /**
     * Emits one inclusive integer range violation.
     *
     * @param context active location
     * @param value actual value
     * @param minimum inclusive minimum
     * @param maximum inclusive maximum
     */
    @SuppressWarnings("CheckReturnValue")
    void outOfRange(@NotNull final ValidationContext context,
            final long value,
            final long minimum,
            final long maximum
    ) {
        final Span span = context.valueSpan();
        final Message message = KitConfigCodes.OUT_OF_RANGE.template().bind(
                Arg.code("path", context.pathText()),
                Arg.number("value", value),
                Arg.number("min", minimum),
                Arg.number("max", maximum));
        final DiagnosticBuilder builder = this.diagnostics.build(KitConfigCodes.OUT_OF_RANGE, span, message);
        if (span != null) {
            builder.primaryLabel("outside " + minimum + ".." + maximum);
        }
        builder.emitError();
    }

    /**
     * Emits one finite-choice violation with textual help.
     *
     * @param context active location
     * @param value rejected value
     * @param choices original choices
     */
    @SuppressWarnings("CheckReturnValue")
    void notAChoice(@NotNull final ValidationContext context,
            @NotNull final String value,
            @NotNull final List<String> choices
    ) {
        final Span span = context.valueSpan();
        final Message message = KitConfigCodes.NOT_A_CHOICE.template().bind(
                Arg.code("path", context.pathText()),
                Arg.text("choices", choiceText(choices)));
        final DiagnosticBuilder builder = this.diagnostics.build(KitConfigCodes.NOT_A_CHOICE, span, message);
        if (span != null) {
            builder.primaryLabel("not an allowed choice");
        }
        final String suggestion = NameSuggester.bestMatch(value, choices);
        if (suggestion != null) {
            if (span != null && context.valueSpanTrusted()) {
                builder.suggestReplace(span, suggestion, "a similar value is allowed");
            } else {
                builder.help("did you mean `" + suggestion + "`?");
            }
        }
        builder.emitError();
    }

    /**
     * Emits one inclusive list-size violation.
     *
     * @param context active location
     * @param count actual count
     * @param minimum inclusive minimum
     * @param maximum inclusive maximum
     */
    @SuppressWarnings("CheckReturnValue")
    void listSize(@NotNull final ValidationContext context,
            final int count,
            final int minimum,
            final int maximum
    ) {
        final Span span = context.valueSpan();
        final Message message = KitConfigCodes.LIST_SIZE.template().bind(
                Arg.code("path", context.pathText()),
                Arg.number("count", count),
                Arg.number("min", minimum),
                Arg.number("max", maximum));
        final DiagnosticBuilder builder = this.diagnostics.build(KitConfigCodes.LIST_SIZE, span, message);
        if (span != null) {
            builder.primaryLabel(count + " elements");
        }
        builder.emitError();
    }

    /**
     * Builds exact marker indexes before source-trust checks begin.
     */
    private void prepareMarkers() {
        for (final Definition marker : this.markers) {
            this.pollWork();
            this.firstMarkers.putIfAbsent(marker.path(), marker);
            this.markersBySequence.putIfAbsent(new MarkerKey(marker.path(), marker.sequence()), marker);
        }
    }

    /**
     * Creates every statically implied table instance in deterministic depth-first order.
     *
     * @param start root of the new static subtree
     */
    private void initializeStaticSubtree(@NotNull final TableInstance start) {
        final Deque<InstanceFrame> pending = new ArrayDeque<>();
        pending.push(new InstanceFrame(start, 0));
        while (!pending.isEmpty()) {
            this.pollWork();
            final InstanceFrame frame = pending.pop();
            if (frame.index >= frame.instance.schema.entries().size()) {
                continue;
            }
            pending.push(new InstanceFrame(frame.instance, frame.index + 1));
            final TableSchema.Entry declaration = frame.instance.schema.entries().get(frame.index);
            final TableSchema nested = ConfigSchema.staticDeclaredTable(declaration);
            if (nested != null && this.schema.hasStaticRequired(nested)) {
                final ConfigPath prefix = frame.instance.prefix == null
                        ? ConfigPath.of(declaration.name())
                        : frame.instance.prefix.child(declaration.name());
                final TableInstance child = new TableInstance(nested, frame.instance, declaration, prefix);
                frame.instance.declaredChildren.put(declaration, child);
                this.instances.add(child);
                pending.push(new InstanceFrame(child, 0));
            }
        }
    }

    /**
     * Validates one resolved leaf and returns whether its first unknown or unconstrained boundary makes it undescribed.
     *
     * @param entry resolved entry
     * @return {@code true} when the path belongs in a partial remainder
     */
    private boolean validateEntry(@NotNull final ResolvedEntry entry) {
        final List<String> segments = entry.path().segments();
        TableInstance table = this.root;
        final Definition winner = entry.provenance().winner();
        for (int index = 0; index < segments.size(); index++) {
            this.pollWork();
            final String segment = segments.get(index);
            final boolean last = index + 1 == segments.size();
            final TableSchema.Entry declaration = this.index(table.schema).find(segment);
            if (declaration == null) {
                final ValueType additional = table.schema.additionalKeys();
                if (additional == null) {
                    final ConfigPath unknownPath = prefix(segments, index + 1);
                    if (this.options.mode() == ValidationMode.EXHAUSTIVE) {
                        this.reportUnknown(unknownPath, segment, table, winner);
                    }
                    return true;
                }
                if (last) {
                    this.checkTopLevel(additional, entry);
                    return false;
                }
                final BuiltinType.Descent descent = descent(additional);
                if (descent == null) {
                    this.reportShape(prefix(segments, index + 1), additional, winner);
                    return false;
                }
                if (descent.isAny()) {
                    return false;
                }
                final TableSchema nested = Objects.requireNonNull(descent.table());
                table = this.dynamicChild(table, segment, nested, prefix(segments, index + 1));
                table.observe(winner);
                continue;
            }
            table.present.put(declaration, Boolean.TRUE);
            table.observe(winner);
            if (declaration.deprecated() && !winner.layer().equals(Layer.SCHEMA_DEFAULTS)) {
                this.reportDeprecated(prefix(segments, index + 1), declaration, winner);
            }
            if (declaration.table() != null) {
                final TableInstance child = this.declaredChild(
                        table, declaration, declaration.table(), prefix(segments, index + 1));
                child.observe(winner);
                if (last) {
                    this.checkDeclaredTable(entry, child);
                    return false;
                }
                table = child;
                continue;
            }
            final ValueType type = Objects.requireNonNull(declaration.type());
            if (last) {
                this.checkTopLevel(type, entry);
                final BuiltinType.Descent finalDescent = descent(type);
                if (finalDescent != null && !finalDescent.isAny()
                        && (entry.value() instanceof TableValue
                        || entry.value() instanceof UnknownValue
                        || entry.value() instanceof DeferredValue)) {
                    final TableInstance child = table.declaredChildren.get(declaration);
                    if (child != null) {
                        this.handleInValueOrUnavailableTable(child, entry.value(), winner);
                    }
                }
                return false;
            }
            final BuiltinType.Descent descent = descent(type);
            if (descent == null) {
                this.reportShape(prefix(segments, index + 1), type, winner);
                return false;
            }
            if (descent.isAny()) {
                return false;
            }
            table = this.declaredChild(
                    table, declaration, Objects.requireNonNull(descent.table()), prefix(segments, index + 1));
            table.observe(winner);
        }
        return false;
    }

    /**
     * Validates one surviving marker as table evidence without counting it as a checked leaf.
     *
     * @param marker surviving table marker
     */
    private void validateMarker(@NotNull final Definition marker) {
        final List<String> segments = marker.path().segments();
        TableInstance table = this.root;
        for (int index = 0; index < segments.size(); index++) {
            this.pollWork();
            final String segment = segments.get(index);
            final boolean last = index + 1 == segments.size();
            final TableSchema.Entry declaration = this.index(table.schema).find(segment);
            if (declaration == null) {
                final ValueType additional = table.schema.additionalKeys();
                if (additional == null) {
                    if (this.options.mode() == ValidationMode.EXHAUSTIVE) {
                        this.reportUnknown(prefix(segments, index + 1), segment, table, marker);
                    }
                    return;
                }
                final BuiltinType.Descent descent = descent(additional);
                if (descent == null) {
                    this.reportShape(prefix(segments, index + 1), additional, marker);
                    return;
                }
                if (descent.isAny()) {
                    return;
                }
                table = this.dynamicChild(
                        table, segment, Objects.requireNonNull(descent.table()), prefix(segments, index + 1));
                table.observe(marker);
                if (last) {
                    return;
                }
                continue;
            }
            table.present.put(declaration, Boolean.TRUE);
            table.observe(marker);
            if (declaration.deprecated() && !marker.layer().equals(Layer.SCHEMA_DEFAULTS)) {
                this.reportDeprecated(prefix(segments, index + 1), declaration, marker);
            }
            if (declaration.table() != null) {
                final TableInstance child = this.declaredChild(
                        table, declaration, declaration.table(), prefix(segments, index + 1));
                child.observe(marker);
                table = child;
                if (last) {
                    return;
                }
                continue;
            }
            final ValueType type = Objects.requireNonNull(declaration.type());
            final BuiltinType.Descent descent = descent(type);
            if (descent == null) {
                this.reportShape(prefix(segments, index + 1), type, marker);
                return;
            }
            if (descent.isAny()) {
                return;
            }
            table = this.declaredChild(
                    table, declaration, Objects.requireNonNull(descent.table()), prefix(segments, index + 1));
            table.observe(marker);
            if (last) {
                return;
            }
        }
    }

    /**
     * Validates all absent required declarations in table-instance creation order.
     */
    private void validateRequiredKeys() {
        for (final TableInstance instance : this.instances) {
            this.pollWork();
            if (instance.requiredHandled) {
                continue;
            }
            for (final TableSchema.Entry declaration : instance.schema.entries()) {
                this.pollWork();
                if (declaration.required() && !instance.present.containsKey(declaration)) {
                    final ConfigPath instancePrefix = instance.pathPrefix();
                    final String pathText = instancePrefix == null
                            ? ConfigPath.of(declaration.name()).toString()
                            : instancePrefix.child(declaration.name()).toString();
                    final Span anchor = instancePrefix == null ? null : spanOf(instance.firstDefinition);
                    this.reportMissing(
                            pathText, declaration.name(), anchor, declaration.documentation());
                }
            }
        }
    }

    /**
     * Checks a direct declared sub-table value and its in-value required keys.
     *
     * @param entry resolved table entry
     * @param child declared table instance
     */
    private void checkDeclaredTable(@NotNull final ResolvedEntry entry, @NotNull final TableInstance child) {
        final Definition winner = entry.provenance().winner();
        child.observePrefix(entry.path());
        final Span span = valueSpan(winner);
        if (entry.value() instanceof UnknownValue || entry.value() instanceof DeferredValue) {
            this.reportUnavailable(entry.value(), entry.path().toString(), span);
            this.handleInValueOrUnavailableTable(child, entry.value(), winner);
            return;
        }
        if (!(entry.value() instanceof final TableValue tableValue)) {
            this.reportTypeMismatch(
                    entry.path().toString(), "table", entry.value().typeName(), span, winner.layer());
            return;
        }
        final ValidationContext context = new ValidationContext(
                this, entry, entry.path().toString(), span, this.trustedValueSite(winner));
        try {
            this.checkTableValue(context, tableValue, child.schema);
        } finally {
            context.close();
        }
        this.handleInValueOrUnavailableTable(child, tableValue, winner);
    }

    /**
     * Suppresses static required-key checks after an in-value walk or unavailable table boundary.
     *
     * <p>An in-value walk checks the complete contained schema subtree itself. An unavailable value cannot establish
     * whether any descendant is absent, so it suppresses the same speculative static checks. Both cases mark all
     * statically implied descendants because the required-key pass visits them independently.
     *
     * @param start table instance reached by the value
     * @param value contained table value, or unavailable boundary value
     * @param winner source definition reaching the boundary
     */
    private void handleInValueOrUnavailableTable(@NotNull final TableInstance start,
            @NotNull final ConfigValue value,
            @NotNull final Definition winner
    ) {
        final Deque<TableInstance> pending = new ArrayDeque<>();
        pending.push(start);
        while (!pending.isEmpty()) {
            this.pollWork();
            final TableInstance instance = pending.pop();
            instance.requiredHandled = true;
            instance.observe(winner);
            if (instance == start && value instanceof final TableValue tableValue) {
                instance.validatedValue = tableValue;
            }
            for (final TableInstance child : instance.declaredChildren.values()) {
                pending.push(child);
            }
        }
    }

    /**
     * Checks one top-level resolved value through the public SPI wrapper.
     *
     * @param type expected value type
     * @param entry resolved entry
     */
    private void checkTopLevel(@NotNull final ValueType type, @NotNull final ResolvedEntry entry) {
        final Definition winner = entry.provenance().winner();
        this.checkNested(
                type, entry.value(), entry, entry.path().toString(), valueSpan(winner), this.trustedValueSite(winner));
    }

    /**
     * Finds a static declared child or creates one for a conditional table descent reached at runtime.
     *
     * @param parent containing instance
     * @param declaration matched key declaration
     * @param nested descended table schema
     * @param prefix concrete configuration prefix
     * @return stable child instance
     */
    @NotNull
    private TableInstance declaredChild(@NotNull final TableInstance parent,
            @NotNull final TableSchema.Entry declaration,
            @NotNull final TableSchema nested,
            @NotNull final ConfigPath prefix
    ) {
        TableInstance child = parent.declaredChildren.get(declaration);
        if (child == null) {
            child = new TableInstance(nested, parent, declaration, prefix);
            parent.declaredChildren.put(declaration, child);
            this.instances.add(child);
            this.initializeStaticSubtree(child);
        }
        child.observePrefix(prefix);
        return child;
    }

    /**
     * Finds or creates an additional-key table instance.
     *
     * @param parent containing table instance
     * @param segment concrete dynamic segment
     * @param nested nested table schema
     * @param prefix concrete configuration prefix
     * @return one stable per-prefix instance
     */
    @NotNull
    private TableInstance dynamicChild(@NotNull final TableInstance parent,
            @NotNull final String segment,
            @NotNull final TableSchema nested,
            @NotNull final ConfigPath prefix
    ) {
        TableInstance child = parent.dynamicChildren.get(segment);
        if (child == null) {
            child = new TableInstance(nested, parent, null, prefix);
            parent.dynamicChildren.put(segment, child);
            this.instances.add(child);
            this.initializeStaticSubtree(child);
        }
        return child;
    }

    /**
     * Validates the entries and required declarations of one table value.
     *
     * @param outer active enclosing context
     * @param value table value
     * @param tableSchema expected table schema
     * @return {@code true} when no effective error was emitted for this table
     */
    boolean checkTableValue(@NotNull final ValidationContext outer,
            @NotNull final TableValue value,
            @NotNull final TableSchema tableSchema
    ) {
        final Deque<ValueTableFrame> pending = new ArrayDeque<>();
        pending.push(new ValueTableFrame(
                value, tableSchema, outer.pathText(), outer.valueSpan()));
        boolean result = true;
        while (!pending.isEmpty()) {
            this.pollWork();
            final ValueTableFrame frame = pending.peek();
            if (frame.index < frame.value.entries().size()) {
                final TableValue.Entry nested = frame.value.entries().get(frame.index);
                frame.index++;
                final String pathText = nestedPath(frame.pathText, nested.key());
                final Span nestedSpan = nested.valueSite() == null ? frame.fallbackSpan : nested.valueSite();
                final boolean nestedSpanTrusted = nested.valueSite() != null
                        && !nested.valueSite().equals(frame.fallbackSpan);
                final String normalizedKey = this.config.normalizer()
                        .normalizePath(ConfigPath.of(nested.key())).segments().getFirst();
                final TableSchema.Entry declaration = this.index(frame.schema).find(normalizedKey);
                if (declaration == null) {
                    final ValueType additional = frame.schema.additionalKeys();
                    if (additional == null) {
                        final boolean error = this.isEffectiveError(KitConfigCodes.UNKNOWN_KEY, nested.keySite());
                        this.reportNestedUnknown(nested.key(), frame.pathText, frame.schema, nested.keySite());
                        frame.valid &= !error;
                    } else {
                        frame.valid &= this.checkNested(
                                additional, nested.value(), outer.entry(), pathText, nestedSpan, nestedSpanTrusted);
                    }
                    continue;
                }
                frame.present.put(declaration, Boolean.TRUE);
                if (declaration.deprecated()
                        && !outer.entry().provenance().winner().layer().equals(Layer.SCHEMA_DEFAULTS)) {
                    final boolean error = this.isEffectiveError(KitConfigCodes.DEPRECATED_KEY, nested.keySite());
                    this.reportNestedDeprecated(pathText, declaration, nested.keySite());
                    frame.valid &= !error;
                }
                if (declaration.table() != null) {
                    if (nested.value() instanceof UnknownValue || nested.value() instanceof DeferredValue) {
                        this.reportUnavailable(nested.value(), pathText, nestedSpan);
                    } else if (nested.value() instanceof final TableValue nestedTable) {
                        pending.push(new ValueTableFrame(
                                nestedTable, declaration.table(), pathText, nestedSpan));
                    } else {
                        this.reportTypeMismatch(pathText, "table", nested.value().typeName(), nestedSpan, null);
                        frame.valid = false;
                    }
                } else {
                    frame.valid &= this.checkNested(
                            Objects.requireNonNull(declaration.type()), nested.value(), outer.entry(), pathText,
                            nestedSpan, nestedSpanTrusted);
                }
                continue;
            }
            while (frame.requiredIndex < frame.schema.entries().size()) {
                this.pollWork();
                final TableSchema.Entry declaration = frame.schema.entries().get(frame.requiredIndex);
                frame.requiredIndex++;
                if (!frame.present.containsKey(declaration)) {
                    final String pathText = nestedPath(frame.pathText, declaration.name());
                    if (declaration.required()) {
                        this.reportMissing(
                                pathText, declaration.name(), frame.fallbackSpan, declaration.documentation());
                        frame.valid = false;
                    }
                    final TableSchema nested = ConfigSchema.staticDeclaredTable(declaration);
                    if (nested != null && this.schema.hasStaticRequired(nested)) {
                        frame.valid &= this.reportAbsentRequiredDescendants(nested, pathText, frame.fallbackSpan);
                    }
                }
            }
            pending.pop();
            if (pending.isEmpty()) {
                result = frame.valid;
            } else {
                pending.peek().valid &= frame.valid;
            }
        }
        return result;
    }

    /**
     * Reports required declarations below an absent nested table in a contained table value.
     *
     * <p>The static pass cannot report these declarations after the containing value has been checked, because that
     * pass would duplicate entries that were present inside the value. This walk therefore follows only nested schemas
     * with a required declaration and emits their absent required keys in the same depth-first schema order.
     *
     * @param tableSchema schema of the absent table
     * @param tablePath diagnostic path of the absent table
     * @param fallbackSpan inherited containing value span, or {@code null}
     * @return {@code false} when the absent subtree has a required declaration
     */
    private boolean reportAbsentRequiredDescendants(@NotNull final TableSchema tableSchema,
            @NotNull final String tablePath,
            @Nullable final Span fallbackSpan
    ) {
        final Deque<RequiredTableFrame> pending = new ArrayDeque<>();
        pending.push(new RequiredTableFrame(tableSchema, tablePath));
        boolean valid = true;
        while (!pending.isEmpty()) {
            this.pollWork();
            final RequiredTableFrame frame = pending.pop();
            final List<TableSchema.Entry> entries = frame.schema.entries();
            for (final TableSchema.Entry declaration : entries) {
                this.pollWork();
                if (declaration.required()) {
                    final String pathText = nestedPath(frame.pathText, declaration.name());
                    this.reportMissing(pathText, declaration.name(), fallbackSpan, declaration.documentation());
                    valid = false;
                }
            }
            for (int index = entries.size() - 1; index >= 0; index--) {
                this.pollWork();
                final TableSchema.Entry declaration = entries.get(index);
                final TableSchema nested = ConfigSchema.staticDeclaredTable(declaration);
                if (nested != null && this.schema.hasStaticRequired(nested)) {
                    pending.push(new RequiredTableFrame(nested, nestedPath(frame.pathText, declaration.name())));
                }
            }
        }
        return valid;
    }

    /**
     * Reports an unavailable value only when requested and not already poisoned.
     *
     * @param value unknown or deferred value
     * @param pathText diagnostic path
     * @param span best label span, or {@code null}
     */
    @SuppressWarnings("CheckReturnValue")
    private void reportUnavailable(@NotNull final ConfigValue value,
            @NotNull final String pathText,
            @Nullable final Span span
    ) {
        if (this.options.unknownValues() != ValidationOptions.UnknownValues.REPORT
                || value instanceof final UnknownValue unknown && unknown.isPoisoned()) {
            return;
        }
        final Message message = KitConfigCodes.UNKNOWN_VALUE_NOT_VALIDATED.template().bind(
                Arg.code("path", pathText));
        final DiagnosticBuilder builder = this.diagnostics.build(
                KitConfigCodes.UNKNOWN_VALUE_NOT_VALIDATED, span, message);
        if (span != null) {
            builder.primaryLabel("not validated");
        }
        builder.emit();
    }

    /**
     * Reports one resolved unknown-key prefix with deterministic deduplication.
     *
     * @param unknownPath first undescribed prefix
     * @param segment unknown final segment
     * @param table containing schema instance
     * @param fallback fallback entry or marker definition
     */
    @SuppressWarnings("CheckReturnValue")
    private void reportUnknown(@NotNull final ConfigPath unknownPath,
            @NotNull final String segment,
            @NotNull final TableInstance table,
            @NotNull final Definition fallback
    ) {
        if (!this.reportedUnknown.add(unknownPath)) {
            return;
        }
        final Definition exactMarker = this.firstMarkers.get(unknownPath);
        final Definition anchorDefinition = exactMarker == null ? fallback : exactMarker;
        final Span span;
        if (exactMarker != null) {
            span = this.trustedKeySite(exactMarker) ? exactMarker.keySite() : exactMarker.site();
        } else if (fallback.path().equals(unknownPath)) {
            span = keyLabelSpan(fallback);
        } else {
            span = fallback.site();
        }
        final ConfigPath tablePrefix = table.pathPrefix();
        final String tableText = tablePrefix == null ? "the top level" : tablePrefix.toString();
        final Message message = KitConfigCodes.UNKNOWN_KEY.template().bind(
                Arg.code("key", segment),
                tablePrefix == null
                        ? Arg.text("table", tableText)
                        : Arg.code("table", tableText));
        final DiagnosticBuilder builder = this.diagnostics.build(KitConfigCodes.UNKNOWN_KEY, span, message);
        if (span != null) {
            builder.primaryLabel("unknown key");
        }
        final String suggestion = NameSuggester.bestMatch(segment, table.schema.keyNames());
        if (suggestion != null) {
            if (anchorDefinition.path().equals(unknownPath)
                    && anchorDefinition.keySite() != null
                    && this.trustedKeySite(anchorDefinition)) {
                builder.suggestReplace(
                        anchorDefinition.keySite(), suggestion, "a key with a similar name exists");
            } else {
                builder.help("a key with a similar name exists: `" + suggestion + "`");
            }
        }
        builder.emit();
    }

    /**
     * Reports one unknown direct member of a table value.
     *
     * @param key exact nested key
     * @param tablePath containing diagnostic path
     * @param tableSchema containing schema
     * @param keySite own key site, or {@code null}
     */
    @SuppressWarnings("CheckReturnValue")
    private void reportNestedUnknown(@NotNull final String key,
            @NotNull final String tablePath,
            @NotNull final TableSchema tableSchema,
            @Nullable final Span keySite
    ) {
        final Message message = KitConfigCodes.UNKNOWN_KEY.template().bind(
                Arg.code("key", key),
                Arg.code("table", tablePath));
        final DiagnosticBuilder builder = this.diagnostics.build(KitConfigCodes.UNKNOWN_KEY, keySite, message);
        if (keySite != null) {
            builder.primaryLabel("unknown key");
        }
        final String suggestion = NameSuggester.bestMatch(key, tableSchema.keyNames());
        if (suggestion != null) {
            if (keySite != null) {
                builder.suggestReplace(keySite, suggestion, "a key with a similar name exists");
            } else {
                builder.help("a key with a similar name exists: `" + suggestion + "`");
            }
        }
        builder.emit();
    }

    /**
     * Reports one scalar/table path boundary once.
     *
     * @param keyPath scalar key prefix
     * @param type expected scalar type
     * @param source entry or marker definition
     */
    private void reportShape(@NotNull final ConfigPath keyPath,
            @NotNull final ValueType type,
            @NotNull final Definition source
    ) {
        if (!this.reportedShape.add(keyPath)) {
            return;
        }
        final Span span = this.trustedKeySite(source) ? source.keySite() : source.site();
        this.reportTypeMismatch(
                keyPath.toString(), requireDescription(type), "table", span, source.layer());
    }

    /**
     * Emits one type mismatch outside a callback context.
     *
     * @param pathText diagnostic path
     * @param expected expected type description
     * @param found found type name
     * @param span label span, or {@code null}
     * @param layer winning layer, or {@code null} for a nested table value
     */
    @SuppressWarnings("CheckReturnValue")
    private void reportTypeMismatch(@NotNull final String pathText,
            @NotNull final String expected,
            @NotNull final String found,
            @Nullable final Span span,
            @Nullable final Layer layer
    ) {
        final Message message = KitConfigCodes.TYPE_MISMATCH.template().bind(
                Arg.code("path", pathText),
                Arg.text("expected", expected),
                Arg.text("found", found));
        final DiagnosticBuilder builder = this.diagnostics.build(KitConfigCodes.TYPE_MISMATCH, span, message);
        if (span != null) {
            builder.primaryLabel("expected " + expected);
        }
        if (Layer.SCHEMA_DEFAULTS.equals(layer)) {
            builder.note("the value is a schema default");
        }
        builder.emitError();
    }

    /**
     * Reports one absent required key.
     *
     * @param pathText complete required path
     * @param name exact required key name
     * @param span containing table span, or {@code null}
     * @param documentation optional key documentation
     */
    @SuppressWarnings("CheckReturnValue")
    private void reportMissing(@NotNull final String pathText,
            @NotNull final String name,
            @Nullable final Span span,
            @Nullable final String documentation
    ) {
        final Message message = KitConfigCodes.MISSING_REQUIRED_KEY.template().bind(
                Arg.code("path", pathText));
        final DiagnosticBuilder builder = this.diagnostics.build(KitConfigCodes.MISSING_REQUIRED_KEY, span, message);
        if (span != null) {
            builder.primaryLabel("required key `" + name + "` is not set in this table");
        }
        builder.help("set `" + pathText + "`");
        if (documentation != null) {
            builder.note(documentation);
        }
        builder.emitError();
    }

    /**
     * Reports one resolved deprecated key path once.
     *
     * @param path normalized key path
     * @param declaration deprecated declaration
     * @param source winning definition or marker
     */
    private void reportDeprecated(@NotNull final ConfigPath path,
            @NotNull final TableSchema.Entry declaration,
            @NotNull final Definition source
    ) {
        if (!this.reportedDeprecated.add(path)) {
            return;
        }
        final Span span = source.keySite() == null ? source.site() : source.keySite();
        this.emitDeprecated(path.toString(), declaration, span);
    }

    /**
     * Reports one nested deprecated table-value key once.
     *
     * @param pathText nested path
     * @param declaration deprecated declaration
     * @param keySite own key site, or {@code null}
     */
    private void reportNestedDeprecated(@NotNull final String pathText,
            @NotNull final TableSchema.Entry declaration,
            @Nullable final Span keySite
    ) {
        this.emitDeprecated(pathText, declaration, keySite);
    }

    /**
     * Emits one deprecation warning at a resolved or nested path.
     *
     * @param pathText diagnostic path
     * @param declaration deprecated declaration
     * @param span key span, or {@code null}
     */
    @SuppressWarnings("CheckReturnValue")
    private void emitDeprecated(@NotNull final String pathText,
            @NotNull final TableSchema.Entry declaration,
            @Nullable final Span span
    ) {
        final Message message = KitConfigCodes.DEPRECATED_KEY.template().bind(Arg.code("path", pathText));
        final DiagnosticBuilder builder = this.diagnostics.build(KitConfigCodes.DEPRECATED_KEY, span, message);
        if (span != null) {
            builder.primaryLabel("deprecated key");
        }
        if (declaration.replacement() != null) {
            builder.help("use `" + declaration.replacement() + "` instead");
        }
        builder.emit();
    }

    /**
     * Classifies a path for partial retention without emitting diagnostics or mutating instance state.
     *
     * @param path normalized configuration path
     * @return {@code true} when its first unmatched boundary is undescribed
     */
    private boolean isUndescribed(@NotNull final ConfigPath path) {
        TableSchema table = this.schema.root();
        final List<String> segments = path.segments();
        for (int index = 0; index < segments.size(); index++) {
            this.pollWork();
            final boolean last = index + 1 == segments.size();
            final TableSchema.Entry declaration = this.index(table).find(segments.get(index));
            final ValueType type;
            if (declaration == null) {
                type = table.additionalKeys();
                if (type == null) {
                    return true;
                }
            } else if (declaration.table() != null) {
                if (last) {
                    return false;
                }
                table = declaration.table();
                continue;
            } else {
                type = Objects.requireNonNull(declaration.type());
            }
            if (last) {
                return false;
            }
            final BuiltinType.Descent descent = descent(type);
            if (descent == null || descent.isAny()) {
                return false;
            }
            table = Objects.requireNonNull(descent.table());
        }
        return false;
    }

    /**
     * Returns the applicable prebuilt or per-run table index.
     *
     * @param table table schema
     * @return normalized declaration index
     */
    @NotNull
    private SchemaIndex index(@NotNull final TableSchema table) {
        return this.schema.index(table, this.dynamicIndexes);
    }

    /**
     * Returns framework-known flattened descent for one type.
     *
     * @param type value type
     * @return its descent or {@code null}
     */
    @Nullable
    private static BuiltinType.Descent descent(@NotNull final ValueType type) {
        return type instanceof final BuiltinType builtin ? builtin.descent() : null;
    }

    /**
     * Validates one user-visible type description at its message-time call.
     *
     * @param type value type
     * @return one-line non-null description
     * @throws NullPointerException if the implementation returns {@code null}
     * @throws IllegalArgumentException if the implementation returns more than one line
     */
    @NotNull
    private static String requireDescription(@NotNull final ValueType type) {
        final String description = Objects.requireNonNull(type.describe(), "type.describe()");
        if (description.indexOf('\n') >= 0 || description.indexOf('\r') >= 0) {
            throw new IllegalArgumentException("type description must be one line");
        }
        return description;
    }

    /**
     * Constructs a normalized prefix without retaining a caller-owned view.
     *
     * @param segments complete path segments
     * @param count number of leading segments
     * @return immutable path prefix
     */
    @NotNull
    private static ConfigPath prefix(@NotNull final List<String> segments, final int count) {
        return ConfigPath.of(new ArrayList<>(segments.subList(0, count)));
    }

    /**
     * Constructs a nested table-value diagnostic path using configuration path quoting.
     *
     * @param parent parent diagnostic path
     * @param key exact table key
     * @return nested path text
     */
    @NotNull
    private static String nestedPath(@NotNull final String parent, @NotNull final String key) {
        return parent + "." + ConfigPath.of(key);
    }

    /**
     * Returns the best value label span of one definition.
     *
     * @param definition source definition
     * @return value site, complete site, or {@code null}
     */
    @Nullable
    private static Span valueSpan(@NotNull final Definition definition) {
        return definition.valueSite() == null ? definition.site() : definition.valueSite();
    }

    /**
     * Returns the best key label span of one definition.
     *
     * @param definition source definition
     * @return key site, complete site, or {@code null}
     */
    @Nullable
    private static Span keyLabelSpan(@NotNull final Definition definition) {
        return definition.keySite() == null ? definition.site() : definition.keySite();
    }

    /**
     * Returns a containing instance's first usable label span.
     *
     * @param definition first source, or {@code null}
     * @return key or complete source span, or {@code null}
     */
    @Nullable
    private static Span spanOf(@Nullable final Definition definition) {
        return definition == null ? null : keyLabelSpan(definition);
    }

    /**
     * Reports whether a definition key site was not inherited from its parent marker.
     *
     * @param definition candidate definition
     * @return {@code true} when non-null and safe for an edit
     */
    private boolean trustedKeySite(@NotNull final Definition definition) {
        if (definition.keySite() == null) {
            return false;
        }
        final ConfigPath parent = definition.path().parent();
        if (parent == null) {
            return true;
        }
        final Definition marker = this.markersBySequence.get(new MarkerKey(parent, definition.sequence()));
        return marker == null || !Objects.equals(definition.keySite(), marker.keySite());
    }

    /**
     * Reports whether a definition value site was not inherited from its parent marker.
     *
     * @param definition candidate definition
     * @return {@code true} when non-null and safe for a value replacement edit
     */
    private boolean trustedValueSite(@NotNull final Definition definition) {
        if (definition.valueSite() == null) {
            return false;
        }
        final ConfigPath parent = definition.path().parent();
        if (parent == null) {
            return true;
        }
        final Definition marker = this.markersBySequence.get(new MarkerKey(parent, definition.sequence()));
        return marker == null || !Objects.equals(definition.valueSite(), marker.valueSite());
    }

    /**
     * Renders the bounded finite choice list without the type-description prefix.
     *
     * @param choices original choices
     * @return quoted choice text
     */
    @NotNull
    private static String choiceText(@NotNull final List<String> choices) {
        final StringBuilder text = new StringBuilder();
        final int shown = Math.min(choices.size(), 16);
        for (int index = 0; index < shown; index++) {
            if (index != 0) {
                text.append(", ");
            }
            text.append(ValueText.describe(StringValue.of(choices.get(index))));
        }
        if (choices.size() > shown) {
            text.append(", and ").append(choices.size() - shown).append(" more");
        }
        return text.toString();
    }

    /**
     * Checks whether a diagnostic would remain an effective error under the active policy.
     *
     * @param code diagnostic code
     * @param anchor primary anchor, or {@code null}
     * @return {@code true} when emitted at error severity
     */
    private boolean isEffectiveError(@NotNull final KitConfigCodes code,
            @Nullable final Span anchor
    ) {
        final Severity severity = this.diagnostics.effectiveSeverity(code, anchor);
        return severity != null && severity.isError();
    }

    /**
     * Accounts one proportional unit and observes cancellation at the fixed cadence.
     *
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    private void pollWork() {
        this.work++;
        if (this.work >= this.nextPoll) {
            this.cancellation.checkCancelled();
            this.nextPoll += POLL_INTERVAL;
        }
    }

    /**
     * Stores one explicit static instance-tree traversal frame.
     *
     * @param instance current table instance
     * @param index next declaration index
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record InstanceFrame(@NotNull TableInstance instance, int index) {

        /**
         * Rejects a null instance.
         *
         * @throws NullPointerException if {@code instance} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        private InstanceFrame {
            Objects.requireNonNull(instance, "instance");
        }
    }

    /**
     * Stores one absent static table and its diagnostic path during a required-key walk.
     *
     * @param schema absent table schema
     * @param pathText diagnostic path of the absent table
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record RequiredTableFrame(@NotNull TableSchema schema, @NotNull String pathText) {

        /**
         * Rejects null frame values.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        private RequiredTableFrame {
            Objects.requireNonNull(schema, "schema");
            Objects.requireNonNull(pathText, "pathText");
        }
    }

    /**
     * Stores one explicit in-value table traversal frame.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class ValueTableFrame {

        /**
         * Current table value.
         */
        @NotNull
        private final TableValue value;

        /**
         * Schema for the current table value.
         */
        @NotNull
        private final TableSchema schema;

        /**
         * Diagnostic path of the current table value.
         */
        @NotNull
        private final String pathText;

        /**
         * Fallback span inherited from the containing value.
         */
        @Nullable
        private final Span fallbackSpan;

        /**
         * Present declarations by identity.
         */
        @NotNull
        private final IdentityHashMap<TableSchema.Entry, Boolean> present = new IdentityHashMap<>();

        /**
         * Next table-value entry index.
         */
        private int index;

        /**
         * Next declaration index for the required-key pass.
         */
        private int requiredIndex;

        /**
         * Whether the completed subtree has no effective error.
         */
        private boolean valid = true;

        /**
         * Creates one table walk frame.
         *
         * @param value current table value
         * @param schema current table schema
         * @param pathText diagnostic path
         * @param fallbackSpan inherited fallback span, or {@code null}
         */
        private ValueTableFrame(@NotNull final TableValue value,
                @NotNull final TableSchema schema,
                @NotNull final String pathText,
                @Nullable final Span fallbackSpan
        ) {
            this.value = value;
            this.schema = schema;
            this.pathText = pathText;
            this.fallbackSpan = fallbackSpan;
        }
    }

    /**
     * Identifies one surviving marker source without depending on mutable definition identity.
     *
     * @param path exact normalized marker path
     * @param sequence insertion sequence
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record MarkerKey(@NotNull ConfigPath path, long sequence) {

        /**
         * Rejects a null path.
         *
         * @throws NullPointerException if {@code path} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        private MarkerKey {
            Objects.requireNonNull(path, "path");
        }
    }

    /**
     * Stores mutable per-prefix validation state for one immutable table schema.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class TableInstance {

        /**
         * Table schema used at this concrete prefix.
         */
        @NotNull
        private final TableSchema schema;

        /**
         * Parent table instance, or {@code null} at the root.
         */
        @Nullable
        private final TableInstance parent;

        /**
         * Declaration that introduced the instance, or {@code null} for root and additional-key instances.
         */
        @Nullable
        private final TableSchema.Entry declaration;

        /**
         * Declared or dynamic prefix, or {@code null} at the root.
         */
        @Nullable
        private final ConfigPath prefix;

        /**
         * First concrete normalized prefix observed for a static instance.
         */
        @Nullable
        private ConfigPath observedPrefix;

        /**
         * Statically declared child instances by declaration identity.
         */
        @NotNull
        private final IdentityHashMap<TableSchema.Entry, TableInstance> declaredChildren = new IdentityHashMap<>();

        /**
         * Additional-key child instances by concrete configuration segment.
         */
        @NotNull
        private final Map<String, TableInstance> dynamicChildren = new LinkedHashMap<>();

        /**
         * Key declarations reached by at least one entry or marker.
         */
        @NotNull
        private final IdentityHashMap<TableSchema.Entry, Boolean> present = new IdentityHashMap<>();

        /**
         * First entry or marker definition reaching this table.
         */
        @Nullable
        private Definition firstDefinition;

        /**
         * Whether required keys were already validated inside a table value.
         */
        private boolean requiredHandled;

        /**
         * Table value validated at this instance, retained to make duplicate marking explicit.
         */
        @Nullable
        private TableValue validatedValue;

        /**
         * Creates empty state for one prefix.
         *
         * @param schema table schema
         * @param parent parent instance, or {@code null}
         * @param declaration introducing declaration, or {@code null}
         * @param prefix prefix, or {@code null} at the root
         */
        private TableInstance(@NotNull final TableSchema schema,
                @Nullable final TableInstance parent,
                @Nullable final TableSchema.Entry declaration,
                @Nullable final ConfigPath prefix
        ) {
            this.schema = schema;
            this.parent = parent;
            this.declaration = declaration;
            this.prefix = prefix;
        }

        /**
         * Records the first concrete normalized prefix that reaches this instance.
         *
         * @param concretePrefix reached configuration prefix
         */
        private void observePrefix(@NotNull final ConfigPath concretePrefix) {
            if (this.observedPrefix == null) {
                this.observedPrefix = concretePrefix;
            }
        }

        /**
         * Returns the concrete prefix, adapting absent descendants below an observed parent.
         *
         * @return effective prefix, or {@code null} at the root
         */
        @Nullable
        private ConfigPath pathPrefix() {
            final Deque<String> suffix = new ArrayDeque<>();
            TableInstance current = this;
            ConfigPath base;
            while (true) {
                if (current.observedPrefix != null) {
                    base = current.observedPrefix;
                    break;
                }
                if (current.parent != null && current.declaration != null) {
                    suffix.push(current.declaration.name());
                    current = current.parent;
                } else {
                    base = current.prefix;
                    break;
                }
            }
            while (!suffix.isEmpty()) {
                final String segment = suffix.pop();
                base = base == null ? ConfigPath.of(segment) : base.child(segment);
            }
            return base;
        }

        /**
         * Records the first source that reaches this table.
         *
         * @param definition entry or marker definition
         */
        private void observe(@NotNull final Definition definition) {
            if (this.firstDefinition == null) {
                this.firstDefinition = definition;
            }
        }
    }
}
