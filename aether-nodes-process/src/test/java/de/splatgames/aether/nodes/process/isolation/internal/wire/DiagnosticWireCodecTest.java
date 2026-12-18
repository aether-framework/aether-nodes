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

package de.splatgames.aether.nodes.process.isolation.internal.wire;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.DiagnosticTag;
import de.splatgames.aether.nodes.diagnostic.Label;
import de.splatgames.aether.nodes.diagnostic.Note;
import de.splatgames.aether.nodes.diagnostic.NoteKind;
import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.TraceFrame;
import de.splatgames.aether.nodes.diagnostic.code.CodeRegistry;
import de.splatgames.aether.nodes.diagnostic.code.CodeSpace;
import de.splatgames.aether.nodes.diagnostic.code.DiagnosticCode;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.diagnostic.message.Message;
import de.splatgames.aether.nodes.diagnostic.message.MessageTemplate;
import de.splatgames.aether.nodes.diagnostic.suggest.Applicability;
import de.splatgames.aether.nodes.diagnostic.suggest.Suggestion;
import de.splatgames.aether.nodes.diagnostic.suggest.SuggestionStyle;
import de.splatgames.aether.nodes.diagnostic.suggest.TextEdit;
import de.splatgames.aether.nodes.json.Json;
import de.splatgames.aether.nodes.json.JsonArray;
import de.splatgames.aether.nodes.json.JsonObject;
import de.splatgames.aether.nodes.json.JsonValue;
import de.splatgames.aether.nodes.json.codec.JsonCodec;
import de.splatgames.aether.nodes.json.codec.JsonCodecs;
import de.splatgames.aether.nodes.json.codec.JsonDecodeException;
import de.splatgames.aether.nodes.json.codec.JsonFields;
import de.splatgames.aether.nodes.process.isolation.IsolationProtocol;
import de.splatgames.aether.nodes.source.ExpansionKind;
import de.splatgames.aether.nodes.source.ExpansionLayout;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies the strict, source-aware diagnostic protocol codec.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class DiagnosticWireCodecTest {

    @Test
    void roundTripsCompleteStructuredDiagnosticAndRegistryIdentity() {
        final SourceUnit unit = source("abcdefghijklmnopqrstuvwxyz");
        final JsonCodec<Diagnostic> codec = codec(unit, CodeRegistry.builder().addEnum(TestCode.class).build());
        final Message headline = Message.format(
                MessageTemplate.of("invalid {port} for {type}"),
                Arg.number("port", 81),
                Arg.type("type", "Server"));
        final Message labelMessage = Message.format(
                MessageTemplate.of("found {value}"), Arg.code("value", "81"));
        final Suggestion suggestion = Suggestion.of(
                        Message.format(MessageTemplate.of("use {port}"), Arg.number("port", 80)),
                        Applicability.MAYBE_INCORRECT,
                        List.of(
                                TextEdit.replace(unit.span(1, 2), "B"),
                                TextEdit.replace(unit.span(3, 4), "D")))
                .withStyle(SuggestionStyle.DIFF);
        final Diagnostic original = Diagnostic.builder(TestCode.INVALID_PORT, headline)
                .label(Label.primary(unit.span(1, 3), labelMessage))
                .label(Label.secondary(unit.span(4, 6), "related"))
                .child(Note.of(NoteKind.NOTE, Message.text("note"),
                        List.of(Label.secondary(unit.span(7, 8), "here"))))
                .child(Note.of(NoteKind.HELP,
                        Message.format(MessageTemplate.of("try {word}"), Arg.keyword("word", "listen")),
                        List.of()))
                .suggest(suggestion)
                .trace(new TraceFrame(Message.text("inner"), unit.span(9, 10)))
                .trace(new TraceFrame(Message.text("outer"), null))
                .tag(DiagnosticTag.UNNECESSARY)
                .tag(DiagnosticTag.DEPRECATED)
                .payload("payload")
                .build();
        final Diagnostic decoded = codec.decode(codec.encode(original));
        assertAll(
                () -> assertThat(decoded).isEqualTo(original),
                () -> assertThat(decoded.code()).isSameAs(TestCode.INVALID_PORT));
    }

    @Test
    void encodesLiteralSourceKeyLocationInFixedOrder() {
        final SourceUnit unit = source("x".repeat(120));
        final JsonCodec<Diagnostic> codec = codec(unit, CodeRegistry.builder().addEnum(TestCode.class).build());
        final Diagnostic diagnostic = Diagnostic.builder(TestCode.INVALID_PORT, Message.text("invalid port"))
                .label(Label.primary(unit.span(95, 112)))
                .build();
        assertThat(Json.write(codec.encode(diagnostic))).isEqualTo(
                "{\"severity\":\"error\",\"code\":\"MC2004\",\"codeSpace\":\"MC\","
                        + "\"message\":\"invalid port\",\"location\":{\"source\":\"main\",\"start\":95,"
                        + "\"end\":112},\"labels\":[{\"style\":\"primary\",\"message\":null,"
                        + "\"location\":{\"source\":\"main\",\"start\":95,\"end\":112}}]}" );
    }

    @Test
    void decodesAdHocNumericAndFrameworkCodes() {
        final SourceUnit unit = source("text");
        final JsonCodec<Diagnostic> codec = codec(unit, CodeRegistry.empty());
        final Diagnostic numeric = Diagnostic.builder(
                        CodeSpace.numeric("MC").build().declare("MC2004", Severity.ERROR, "ad hoc"),
                        Message.text("message"))
                .build();
        final Diagnostic framework = codec.decode(Json.parse(
                "{\"severity\":\"warning\",\"code\":\"AN0799\",\"codeSpace\":\"AN\","
                        + "\"message\":\"worker\"}"));
        assertAll(
                () -> assertThat(codec.decode(codec.encode(numeric))).isEqualTo(numeric),
                () -> assertThat(framework.code()).isNotNull(),
                () -> assertThat(framework.code().space()).isSameAs(CodeSpace.FRAMEWORK),
                () -> assertThat(framework.code().id()).isEqualTo("AN0799"));
    }

    @Test
    void doesNotUseRegistryCaseFolding() {
        final SourceUnit unit = source("text");
        final JsonCodec<Diagnostic> codec = codec(unit, CodeRegistry.builder().addEnum(TestCode.class).build());
        assertDecodePath(codec,
                "{\"severity\":\"error\",\"code\":\"mc2004\",\"codeSpace\":\"MC\","
                        + "\"message\":\"message\"}", "/code");
    }

    @Test
    void rejectsEveryMalformedLocationAndModelInvariant() {
        final SourceUnit unit = source("abc");
        final JsonCodec<Diagnostic> codec = codec(unit, CodeRegistry.empty());
        assertDecodePath(codec, diagnosticWithLocation("other", "0", "1"), "/location/source");
        assertDecodePath(codec, diagnosticWithLocation("main", "-1", "1"), "/location/start");
        assertDecodePath(codec, diagnosticWithLocation("main", "2", "1"), "/location/end");
        assertDecodePath(codec, diagnosticWithLocation("main", "0", "4"), "/location/end");
        assertDecodePath(codec, diagnosticWithLocation("main", "2147483648", "2147483648"), "/location/start");
        assertDecodePath(codec,
                "{\"severity\":\"error\",\"message\":\"m\",\"labels\":[{\"style\":\"primary\","
                        + "\"message\":null,\"location\":{\"source\":\"main\",\"start\":0,\"end\":1}},"
                        + "{\"style\":\"secondary\",\"message\":\"bad\",\"location\":{\"source\":"
                        + "\"main\",\"start\":0,\"end\":4}}]}", "/labels/1/location/end");
        assertDecodePath(codec,
                "{\"severity\":\"error\",\"message\":\"m\",\"labels\":[{\"style\":\"secondary\","
                        + "\"message\":\"only\",\"location\":{\"source\":\"main\",\"start\":0,"
                        + "\"end\":1}}]}", "/labels");
        assertDecodePath(codec,
                "{\"severity\":\"error\",\"message\":\"m\",\"suggestions\":[{\"message\":\"s\","
                        + "\"applicability\":\"maybe-incorrect\",\"style\":\"diff\",\"edits\":[{"
                        + "\"location\":{\"source\":\"main\",\"start\":1,\"end\":1},"
                        + "\"replacement\":\"\"}]}]}", "/suggestions/0/edits");
    }

    @Test
    void rejectsUnknownVocabularyAndMalformedTemplates() {
        final JsonCodec<Diagnostic> codec = codec(source("abc"), CodeRegistry.empty());
        assertDecodePath(codec, "{\"severity\":\"fatal\",\"message\":\"m\"}", "/severity");
        assertDecodePath(codec,
                "{\"severity\":\"error\",\"message\":\"m\",\"template\":\"{x}\"}", "/args");
        assertDecodePath(codec,
                "{\"severity\":\"error\",\"message\":\"m\",\"template\":\"{x} {y}\","
                        + "\"args\":[{\"name\":\"x\",\"value\":\"v\",\"kind\":\"text\"}]}",
                "/template");
        assertDecodePath(codec,
                "{\"severity\":\"error\",\"message\":\"m\",\"tags\":[\"future\"]}", "/tags/0");
        assertDecodePath(codec,
                "{\"severity\":\"error\",\"message\":\"m\",\"labels\":[{\"style\":\"future\","
                        + "\"message\":null,\"location\":{\"source\":\"main\",\"start\":0,"
                        + "\"end\":1}}]}", "/labels/0/style");
        assertDecodePath(codec,
                "{\"severity\":\"error\",\"message\":\"m\",\"notes\":[{\"kind\":\"future\","
                        + "\"message\":\"n\",\"labels\":[]}]}", "/notes/0/kind");
        assertDecodePath(codec,
                "{\"severity\":\"error\",\"message\":\"m\",\"template\":\"{x}\","
                        + "\"args\":[{\"name\":\"x\",\"value\":\"v\",\"kind\":\"future\"}]}",
                "/args/0/kind");
        assertDecodePath(codec,
                suggestionWith("future", "diff"), "/suggestions/0/applicability");
        assertDecodePath(codec,
                suggestionWith("maybe-incorrect", "future"), "/suggestions/0/style");
    }

    @Test
    void truncatesTextAndArgumentsWithoutSplittingPairs() {
        final JsonCodec<Diagnostic> codec = codec(source("abc"), CodeRegistry.empty());
        final String longText = "x".repeat(5_000);
        final Diagnostic text = codec.decode(JsonObject.builder()
                .put("severity", "error")
                .put("message", longText)
                .build());
        final String paired = "x".repeat(4_095) + "😀tail";
        final Diagnostic pair = codec.decode(JsonObject.builder()
                .put("severity", "error")
                .put("message", paired)
                .build());
        final Diagnostic argument = codec.decode(Json.parse(
                "{\"severity\":\"error\",\"message\":\"ignored\",\"template\":\"{x}\","
                        + "\"args\":[{\"name\":\"x\",\"value\":\"" + longText
                        + "\",\"kind\":\"text\"}]}"));
        final Diagnostic lone = Diagnostic.builder(Severity.ERROR, Message.text("a\uD800b")).build();
        assertAll(
                () -> assertThat(text.message().toPlainString()).hasSize(4_096),
                () -> assertThat(pair.message().toPlainString()).hasSize(4_095),
                () -> assertThat(argument.message().toPlainString()).hasSize(4_096),
                () -> assertThat(codec.decode(codec.encode(lone))).isEqualTo(lone));
    }

    @Test
    void rejectsOversizedPayload() {
        final JsonCodec<Diagnostic> codec = codec(source("abc"), CodeRegistry.empty());
        final JsonValue value = JsonObject.builder()
                .put("severity", "error")
                .put("message", "m")
                .put("payload", "x".repeat(65_537))
                .build();
        assertThatExceptionOfType(JsonDecodeException.class)
                .isThrownBy(() -> codec.decode(value))
                .satisfies(failure -> assertThat(failure.path()).hasToString("/payload"));
    }

    @Test
    void dropsUnencodablePartsAndMapsSyntheticLocations() {
        final SourceMap map = SourceMap.create();
        final SourceUnit unit = map.addRoot(SourceText.of("main", "abcdef"));
        final SourceUnit synthetic = map.addSynthetic(SourceText.of("generated", "xyz"), "generated", unit.span(2, 4));
        final SourceMap foreignMap = SourceMap.create();
        foreignMap.addRoot(SourceText.of("dummy-1", "dummy"));
        foreignMap.addRoot(SourceText.of("dummy-2", "dummy"));
        foreignMap.addRoot(SourceText.of("dummy-3", "dummy"));
        final SourceUnit foreign = foreignMap.addRoot(SourceText.of("foreign", "foreign"));
        final JsonCodec<Diagnostic> codec = codec(unit, CodeRegistry.empty());
        final Diagnostic diagnostic = Diagnostic.builder(Severity.ERROR, Message.text("message"))
                .label(Label.primary(foreign.span(0, 1)))
                .label(Label.secondary(unit.span(0, 1), "valid but no primary"))
                .suggest(Suggestion.of(Message.text("mixed"), Applicability.MAYBE_INCORRECT,
                        List.of(TextEdit.replace(unit.span(0, 1), "A"),
                                TextEdit.replace(foreign.span(0, 1), "F"))))
                .trace(new TraceFrame(Message.text("foreign trace"), foreign.span(0, 1)))
                .trace(new TraceFrame(Message.text("synthetic trace"), synthetic.span(0, 1)))
                .build();
        final JsonObject encoded = (JsonObject) codec.encode(diagnostic);
        final String json = Json.write(encoded);
        assertAll(
                () -> assertThat(encoded.has("location")).isFalse(),
                () -> assertThat(encoded.has("labels")).isFalse(),
                () -> assertThat(encoded.has("suggestions")).isFalse(),
                () -> assertThat(json).contains("foreign trace").doesNotContain("foreign\",\"start"),
                () -> assertThat(json).contains("synthetic trace")
                        .contains("\"source\":\"main\",\"start\":2,\"end\":4"));
    }

    @Test
    void dropsSuggestionWhoseExpansionEditsCannotBeSpelledSafely() {
        final SourceMap map = SourceMap.create();
        final SourceUnit root = map.addRoot(SourceText.of("main", "FOO(x) rest"));
        final SourceUnit expansion = map.beginExpansion(root.span(0, 6), "FOO", ExpansionKind.FUNCTION_MACRO)
                .layout(ExpansionLayout.VIRTUAL)
                .appendSynthesized("ab cd")
                .finish();
        final JsonCodec<Diagnostic> codec = codec(root, CodeRegistry.empty());
        final Diagnostic diagnostic = Diagnostic.builder(Severity.ERROR, Message.text("message"))
                .suggest(Suggestion.of(
                        Message.text("replace expansion parts"),
                        Applicability.MACHINE_APPLICABLE,
                        List.of(
                                TextEdit.replace(expansion.span(0, 2), "x"),
                                TextEdit.replace(expansion.span(3, 5), "y"))))
                .build();

        final JsonObject encoded = (JsonObject) codec.encode(diagnostic);

        assertThat(encoded.has("suggestions")).isFalse();
    }

    @Test
    void reportsLabelsPointerWhenCodedDiagnosticHasNoPrimaryLabel() {
        final JsonCodec<Diagnostic> codec = codec(source("abc"), CodeRegistry.empty());

        assertDecodePath(codec,
                "{\"severity\":\"error\",\"code\":\"MC1000\",\"codeSpace\":\"MC\","
                        + "\"message\":\"m\",\"labels\":[{\"style\":\"secondary\",\"message\":\"only\","
                        + "\"location\":{\"source\":\"main\",\"start\":0,\"end\":1}}]}",
                "/labels");
    }

    @Test
    void truncatesEncodedMessagesAndArgumentValuesWithoutSplittingPairs() {
        final JsonCodec<Diagnostic> codec = codec(source("abc"), CodeRegistry.empty());
        final Diagnostic diagnostic = Diagnostic.builder(
                        Severity.ERROR,
                        Message.format(MessageTemplate.of("{value}"), Arg.text("value", "x".repeat(5_000))))
                .build();

        final JsonObject encoded = (JsonObject) codec.encode(diagnostic);
        final JsonArray arguments = (JsonArray) encoded.require("args");
        final JsonObject argument = (JsonObject) arguments.get(0);

        assertAll(
                () -> assertThat(JsonFields.require(encoded, "message", JsonCodecs.STRING)).hasSize(4_096),
                () -> assertThat(JsonFields.require(argument, "value", JsonCodecs.STRING)).hasSize(4_096));
    }

    @Test
    void usesFirstKeyForInternedSourceAndValidatesFactoryArguments() {
        final SourceMap map = SourceMap.create();
        final SourceUnit first = map.addRoot(SourceText.of("same", "text"));
        final SourceUnit second = map.addRoot(SourceText.of("same", "text"));
        final LinkedHashMap<String, SourceUnit> sources = new LinkedHashMap<>();
        sources.put("first", first);
        sources.put("second", second);
        final JsonCodec<Diagnostic> codec = IsolationProtocol.diagnosticCodec(sources, CodeRegistry.empty());
        final Diagnostic diagnostic = Diagnostic.error(second.span(0, 1), "message");
        final LinkedHashMap<String, SourceUnit> nullKey = new LinkedHashMap<>();
        nullKey.put(null, first);
        final LinkedHashMap<String, SourceUnit> nullValue = new LinkedHashMap<>();
        nullValue.put("x", null);
        final LinkedHashMap<String, SourceUnit> emptyKey = new LinkedHashMap<>();
        emptyKey.put("", first);
        final SourceUnit foreign = source("other");
        assertAll(
                () -> assertThat(first).isSameAs(second),
                () -> assertThat(Json.write(codec.encode(diagnostic))).contains("\"source\":\"first\""),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> IsolationProtocol.diagnosticCodec(null, CodeRegistry.empty())),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> IsolationProtocol.diagnosticCodec(sources, null)),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> IsolationProtocol.diagnosticCodec(nullKey, CodeRegistry.empty())),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> IsolationProtocol.diagnosticCodec(nullValue, CodeRegistry.empty())),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> IsolationProtocol.diagnosticCodec(emptyKey, CodeRegistry.empty())),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> IsolationProtocol.diagnosticCodec(
                        Map.of("main", first, "foreign", foreign), CodeRegistry.empty())));
    }

    @NotNull
    private static SourceUnit source(@NotNull final String text) {
        return SourceMap.create().addRoot(SourceText.of("source", text));
    }

    @NotNull
    private static JsonCodec<Diagnostic> codec(@NotNull final SourceUnit unit,
            @NotNull final CodeRegistry registry) {
        return IsolationProtocol.diagnosticCodec(Map.of("main", unit), registry);
    }

    private static void assertDecodePath(@NotNull final JsonCodec<Diagnostic> codec,
            @NotNull final String json,
            @NotNull final String expectedPath) {
        assertThatExceptionOfType(JsonDecodeException.class)
                .isThrownBy(() -> codec.decode(Json.parse(json)))
                .satisfies(failure -> assertThat(failure.path()).hasToString(expectedPath));
    }

    @NotNull
    private static String suggestionWith(@NotNull final String applicability,
            @NotNull final String style) {
        return "{\"severity\":\"error\",\"message\":\"m\",\"suggestions\":[{\"message\":\"s\","
                + "\"applicability\":\"" + applicability + "\",\"style\":\"" + style
                + "\",\"edits\":[{\"location\":{\"source\":\"main\",\"start\":0,\"end\":1},"
                + "\"replacement\":\"z\"}]}]}";
    }

    @NotNull
    private static String diagnosticWithLocation(@NotNull final String source,
            @NotNull final String start,
            @NotNull final String end) {
        return "{\"severity\":\"error\",\"message\":\"m\",\"location\":{\"source\":\"" + source
                + "\",\"start\":" + start + ",\"end\":" + end + "}}";
    }

    /**
     * Registry code fixture preserving enum identity across decoding.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @SuppressWarnings("ImmutableEnumChecker")
    private enum TestCode implements DiagnosticCode {

        /**
         * Invalid port fixture.
         */
        INVALID_PORT;

        /**
         * Shared numeric code space.
         */
        @NotNull
        private static final CodeSpace SPACE = CodeSpace.numeric("MC").build();

        /**
         * Returns the fixture wire id.
         *
         * @return {@code MC2004}
         */
        @NotNull
        @Override
        public String id() {
            return "MC2004";
        }

        /**
         * Returns the numeric fixture space.
         *
         * @return shared MC space
         */
        @NotNull
        @Override
        public CodeSpace space() {
            return SPACE;
        }

        /**
         * Returns error severity.
         *
         * @return error severity
         */
        @NotNull
        @Override
        public Severity defaultSeverity() {
            return Severity.ERROR;
        }

        /**
         * Returns the fixture summary.
         *
         * @return short summary
         */
        @NotNull
        @Override
        public String summary() {
            return "invalid port";
        }

        /**
         * Returns the wire id.
         *
         * @return stable id
         */
        @NotNull
        @Override
        public String toString() {
            return this.id();
        }
    }
}
