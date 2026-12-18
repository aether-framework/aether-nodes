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

package de.splatgames.aether.nodes.driver.report;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.code.CodeSpace;
import de.splatgames.aether.nodes.diagnostic.code.DiagnosticCode;
import de.splatgames.aether.nodes.diagnostic.code.LintInfo;
import de.splatgames.aether.nodes.diagnostic.report.DiagnosticSink;
import de.splatgames.aether.nodes.json.JsonWriter;
import de.splatgames.aether.nodes.source.SourceMap;
import org.jetbrains.annotations.Blocking;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.io.Writer;
import java.net.URI;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;

/**
 * Buffers diagnostics and writes one deterministic SARIF 2.1.0 log.
 *
 * <p>Each call to {@link #accept(Diagnostic)} immediately freezes source-dependent locations, snippets, provenance and
 * fixes. A later sweep of the source map therefore cannot change output. Rules are collected by id and assigned sorted
 * component-local indices only when the writer closes. Framework {@code AN} rules live in an {@code aether-nodes}
 * extension; all other rules live in the tool driver. Literal braces in every emitted SARIF message string are doubled
 * so viewers cannot interpret rendered diagnostic text as argument placeholders.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=sarifLog :
 * final StringWriter out = new StringWriter();
 * final SourceMap sources = SourceMap.create();
 * final SourceUnit unit = sources.addRoot(SourceText.of("main.calc", "1 +"));
 * final SarifOptions options = SarifOptions.builder()
 *         .prettyPrint(false)
 *         .fingerprints(false)
 *         .build();
 * try (SarifLogWriter writer = SarifLogWriter.create(
 *         out,
 *         sources,
 *         new ToolDescriptor("example-compiler", "1.0", URI.create("https://example.test/compiler")),
 *         options)) {
 *     writer.accept(de.splatgames.aether.nodes.diagnostic.Diagnostic.error(
 *             unit.span(2, 3), "expected an operand"));
 * }
 * return out.toString();
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Lifecycle and ownership</h2>
 * The writer is confined to one thread. {@link #close()} marks it closed before writing, emits exactly one complete
 * log, appends LF, flushes but never closes the caller's {@link Writer}, and is idempotent. An I/O failure becomes
 * {@link UncheckedIOException}; a second close does not retry a partial write. Work performed by {@code accept} is
 * linear in the supplied diagnostic model and uses provenance operations bounded by the core source model.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class SarifLogWriter implements DiagnosticSink, AutoCloseable {

    /**
     * SARIF 2.1.0 errata schema URI.
     */
    @NotNull
    private static final String SCHEMA =
            "https://docs.oasis-open.org/sarif/sarif/v2.1.0/errata01/os/schemas/sarif-schema-2.1.0.json";

    /**
     * SARIF format version.
     */
    @NotNull
    private static final String VERSION = "2.1.0";

    /**
     * Caller-owned destination.
     */
    @NotNull
    private final Writer out;

    /**
     * Source lineage consulted only while accepting diagnostics.
     */
    @NotNull
    private final SourceMap sources;

    /**
     * Tool identity written into the run.
     */
    @NotNull
    private final ToolDescriptor tool;

    /**
     * Immutable output options.
     */
    @NotNull
    private final SarifOptions options;

    /**
     * Frozen results in acceptance order.
     */
    @NotNull
    private final List<SarifResults.Result> results = new ArrayList<>();

    /**
     * First-seen non-framework rule by id, sorted at close.
     */
    @NotNull
    private final TreeMap<String, DiagnosticCode> driverRules = new TreeMap<>();

    /**
     * First-seen framework rule by id, sorted at close.
     */
    @NotNull
    private final TreeMap<String, DiagnosticCode> frameworkRules = new TreeMap<>();

    /**
     * Tool-execution notifications in occurrence order.
     */
    @NotNull
    private final List<String> notifications = new ArrayList<>();

    /**
     * Optional process exit code; the last value wins.
     */
    @Nullable
    private Integer exitCode;

    /**
     * Whether any BUG or explicit abort made execution unsuccessful.
     */
    private boolean unsuccessful;

    /**
     * Whether close has begun.
     */
    private boolean closed;

    /**
     * Creates one thread-confined writer.
     *
     * @param out caller-owned output destination
     * @param sources live source map used during acceptance
     * @param tool tool identity
     * @param options immutable output options
     */
    private SarifLogWriter(@NotNull final Writer out,
            @NotNull final SourceMap sources,
            @NotNull final ToolDescriptor tool,
            @NotNull final SarifOptions options) {
        this.out = out;
        this.sources = sources;
        this.tool = tool;
        this.options = options;
    }

    /**
     * Creates a SARIF writer over a caller-owned character destination.
     *
     * <p>The caller chooses the destination encoding, which should be UTF-8 for interoperable SARIF files.
     *
     * @param out caller-owned destination
     * @param sources source lineage used to freeze locations during acceptance
     * @param tool tool identity
     * @param options immutable output options
     * @return new open writer
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Contract(value = "_, _, _, _ -> new", pure = true)
    public static SarifLogWriter create(@NotNull final Writer out,
            @NotNull final SourceMap sources,
            @NotNull final ToolDescriptor tool,
            @NotNull final SarifOptions options) {
        return new SarifLogWriter(
                Objects.requireNonNull(out, "out"),
                Objects.requireNonNull(sources, "sources"),
                Objects.requireNonNull(tool, "tool"),
                Objects.requireNonNull(options, "options"));
    }

    /**
     * Freezes and buffers one result.
     *
     * <p>A BUG result also adds an error tool-execution notification containing only its headline and marks the
     * invocation unsuccessful.
     *
     * @param diagnostic diagnostic to report
     * @throws NullPointerException if {@code diagnostic} is {@code null}
     * @throws IllegalStateException if this writer is closed
     */
    @Override
    public void accept(@NotNull final Diagnostic diagnostic) {
        Objects.requireNonNull(diagnostic, "diagnostic");
        this.requireOpen();
        final SarifResults.Result result = SarifResults.freeze(diagnostic, this.sources, this.options);
        this.results.add(result);
        final DiagnosticCode code = result.code();
        if (code != null) {
            this.rulesFor(code).putIfAbsent(code.id(), code);
        }
        if (diagnostic.severity() == Severity.BUG) {
            this.notifications.add(diagnostic.message().toPlainString());
            this.unsuccessful = true;
        }
    }

    /**
     * Adds an error execution notification and marks the invocation unsuccessful.
     *
     * @param reason stable abort explanation
     * @throws NullPointerException if {@code reason} is {@code null}
     * @throws IllegalStateException if this writer is closed
     */
    public void markAborted(@NotNull final String reason) {
        Objects.requireNonNull(reason, "reason");
        this.requireOpen();
        this.notifications.add(reason);
        this.unsuccessful = true;
    }

    /**
     * Records the process exit code written with the invocation.
     *
     * <p>The last call before close wins.
     *
     * @param code process exit code
     * @throws IllegalStateException if this writer is closed
     */
    public void exitCode(final int code) {
        this.requireOpen();
        this.exitCode = code;
    }

    /**
     * Writes, LF-terminates and flushes the complete SARIF log.
     *
     * @throws UncheckedIOException if writing or flushing fails
     */
    @Override
    @Blocking
    public void close() {
        if (this.closed) {
            return;
        }
        this.closed = true;
        final Map<String, SarifResults.RuleBinding> bindings = this.bindings();
        final JsonWriter json = this.options.prettyPrint() ? JsonWriter.pretty() : JsonWriter.compact();
        this.writeLog(json, bindings);
        final String text = json.toJson() + '\n';
        try {
            this.out.write(text);
            this.out.flush();
        } catch (final IOException failure) {
            throw new UncheckedIOException(failure);
        }
    }

    /**
     * Returns a bounded lifecycle description without buffered diagnostic content.
     *
     * @return result, notification and closed state
     */
    @NotNull
    @Override
    public String toString() {
        return "SarifLogWriter[results=" + this.results.size()
                + ", notifications=" + this.notifications.size()
                + ", closed=" + this.closed + ']';
    }

    /**
     * Writes the top-level log and single run in deterministic key order.
     *
     * @param json destination JSON builder
     * @param bindings final sorted rule bindings
     */
    private void writeLog(@NotNull final JsonWriter json,
            @NotNull final Map<String, SarifResults.RuleBinding> bindings) {
        json.beginObject()
                .name("$schema").value(SCHEMA)
                .name("version").value(VERSION)
                .name("runs").beginArray().beginObject()
                .name("tool").beginObject()
                .name("driver");
        this.writeToolComponent(
                json, this.tool.name(), this.tool.version(), this.tool.informationUri(), this.driverRules);
        if (!this.frameworkRules.isEmpty()) {
            json.name("extensions").beginArray();
            this.writeToolComponent(json, "aether-nodes", null, null, this.frameworkRules);
            json.endArray();
        }
        json.endObject().name("invocations").beginArray();
        this.writeInvocation(json);
        json.endArray();
        if (this.options.emitAbsoluteRoot()) {
            json.name("originalUriBaseIds").beginObject()
                    .name("SRCROOT").beginObject()
                    .name("uri").value(SarifLocations.sourceRootUri(
                            Objects.requireNonNull(this.options.sourceRoot(), "sourceRoot")))
                    .endObject().endObject();
        }
        json.name("columnKind").value("utf16CodeUnits")
                .name("results").beginArray();
        for (final SarifResults.Result result : this.results) {
            final SarifResults.RuleBinding binding = result.code() == null
                    ? null : bindings.get(result.code().id());
            SarifResults.write(json, result, binding);
        }
        json.endArray().name("properties").beginObject()
                .name("aetherNodesSchema").value(1)
                .endObject().endObject().endArray().endObject();
    }

    /**
     * Writes one driver or extension tool component and its sorted rules.
     *
     * @param json destination JSON builder
     * @param name component name
     * @param version optional component version
     * @param informationUri optional information URI
     * @param rules sorted component rules
     */
    private void writeToolComponent(@NotNull final JsonWriter json,
            @NotNull final String name,
            @Nullable final String version,
            @Nullable final URI informationUri,
            @NotNull final Map<String, DiagnosticCode> rules) {
        json.beginObject().name("name").value(name);
        if (version != null) {
            json.name("version").value(version);
        }
        if (informationUri != null) {
            json.name("informationUri").value(informationUri.toASCIIString());
        }
        json.name("rules").beginArray();
        for (final DiagnosticCode code : rules.values()) {
            this.writeRule(json, code);
        }
        json.endArray().endObject();
    }

    /**
     * Writes one reporting descriptor.
     *
     * @param json destination JSON builder
     * @param code first-seen code metadata
     */
    private void writeRule(@NotNull final JsonWriter json, @NotNull final DiagnosticCode code) {
        json.beginObject().name("id").value(code.id());
        final LintInfo lint = code.lint();
        if (lint != null) {
            json.name("name").value(lint.name());
        }
        json.name("shortDescription").beginObject().name("text")
                .value(SarifResults.escapeMessageText(code.summary())).endObject();
        if (this.options.fullDescriptions()) {
            final String description = fullDescription(code);
            if (description != null) {
                json.name("fullDescription").beginObject().name("text")
                        .value(SarifResults.escapeMessageText(description)).endObject();
            }
        }
        final URI helpUri = code.space().documentationFor(code);
        if (helpUri != null) {
            json.name("helpUri").value(helpUri.toASCIIString());
        }
        json.name("defaultConfiguration").beginObject()
                .name("level").value(SarifResults.level(code.defaultSeverity()))
                .endObject();
        if (lint != null && lint.group() != null) {
            json.name("properties").beginObject().name("lintGroup").value(lint.group()).endObject();
        }
        json.endObject();
    }

    /**
     * Extracts the first explanatory Markdown paragraph for a rule.
     *
     * @param code diagnostic code
     * @return joined first paragraph, or {@code null} when unavailable or malformed
     */
    @Nullable
    private static String fullDescription(@NotNull final DiagnosticCode code) {
        final String explanation;
        try {
            explanation = code.space().explanation(code);
        } catch (final RuntimeException failure) {
            return null;
        }
        if (explanation == null) {
            return null;
        }
        final String[] lines = explanation.split("\\r\\n|\\r|\\n", -1);
        int index = 0;
        if (index < lines.length && lines[index].startsWith("# ")) {
            index++;
        }
        while (index < lines.length && lines[index].isBlank()) {
            index++;
        }
        final StringBuilder result = new StringBuilder();
        while (index < lines.length && !lines[index].isBlank()) {
            if (!result.isEmpty()) {
                result.append(' ');
            }
            result.append(lines[index].strip());
            index++;
        }
        return result.isEmpty() ? null : result.toString();
    }

    /**
     * Writes the single invocation object and optional notifications.
     *
     * @param json destination JSON builder
     */
    private void writeInvocation(@NotNull final JsonWriter json) {
        json.beginObject().name("executionSuccessful").value(!this.unsuccessful);
        if (this.exitCode != null) {
            json.name("exitCode").value(this.exitCode);
        }
        if (!this.notifications.isEmpty()) {
            json.name("toolExecutionNotifications").beginArray();
            for (final String notification : this.notifications) {
                json.beginObject().name("level").value("error")
                        .name("message").beginObject().name("text")
                        .value(SarifResults.escapeMessageText(notification)).endObject()
                        .endObject();
            }
            json.endArray();
        }
        json.endObject();
    }

    /**
     * Builds final component-local rule indices.
     *
     * @return binding by globally unique code id
     */
    @NotNull
    private Map<String, SarifResults.RuleBinding> bindings() {
        final Map<String, SarifResults.RuleBinding> result = new HashMap<>();
        int index = 0;
        for (final String id : this.driverRules.keySet()) {
            result.put(id, new SarifResults.RuleBinding(false, index++));
        }
        index = 0;
        for (final String id : this.frameworkRules.keySet()) {
            result.put(id, new SarifResults.RuleBinding(true, index++));
        }
        return result;
    }

    /**
     * Chooses the sorted component map for one code.
     *
     * @param code diagnostic code
     * @return framework or driver rule map
     */
    @NotNull
    private TreeMap<String, DiagnosticCode> rulesFor(@NotNull final DiagnosticCode code) {
        return CodeSpace.FRAMEWORK.key().equals(code.space().key()) ? this.frameworkRules : this.driverRules;
    }

    /**
     * Rejects mutation after close.
     *
     * @throws IllegalStateException if close has begun
     */
    private void requireOpen() {
        if (this.closed) {
            throw new IllegalStateException("SARIF writer is closed");
        }
    }
}
