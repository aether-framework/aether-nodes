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

package de.splatgames.aether.nodes.examples.conf.ide;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.ide.Analysis;
import de.splatgames.aether.nodes.ide.AnalysisHost;
import de.splatgames.aether.nodes.ide.FileId;
import de.splatgames.aether.nodes.ide.FilePosition;
import de.splatgames.aether.nodes.ide.TextReplacement;
import de.splatgames.aether.nodes.ide.WorkspaceEdit;
import de.splatgames.aether.nodes.ide.assist.CodeAction;
import de.splatgames.aether.nodes.ide.assist.CodeActionKind;
import de.splatgames.aether.nodes.ide.assist.CodeActionRequest;
import de.splatgames.aether.nodes.ide.completion.CompletionList;
import de.splatgames.aether.nodes.ide.completion.CompletionTrigger;
import de.splatgames.aether.nodes.ide.rename.RenameRefusal;
import de.splatgames.aether.nodes.ide.rename.RenameResult;
import de.splatgames.aether.nodes.source.text.TextRange;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.BiFunction;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Verifies completion, fixes, rename and inlay hints of the configuration language.
 *
 * <p>A {@code |} in the text of {@code app.conf} marks the caret and is no part of the file.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@Timeout(60)
class ConfAssistTest {

    @ParameterizedTest(name = "{0}")
    @DisplayName("completes section names, keys and macros by the text in front of the caret")
    @CsvSource(delimiter = '~', textBlock = """
            [server];ho|                                 ~ 9..11 host = [string], port = [integer in 1..65535]
            [server];ho| = a                             ~ 9..11 host[string], port[integer in 1..65535]
            [server];host = a;|                          ~ 18..18 port = [integer in 1..65535]
            [server];host = a;port = 1;|                 ~ 27..27
            |                                            ~ 0..0
            [other];|                                    ~ 8..8
            @define S server;[${S}];|                    ~ 24..24
            [se|                                         ~ 1..3 server]
            [|]                                          ~ 1..1 server
            [server];host = |                            ~ 16..16
            @define B 2;@define A 1;[server];port = ${|  ~ 42..42 A}[1], B}[2]
            @define A 1;[server];port = ${|}             ~ 30..30 A[1]
            @define A 1;[server];host = $${|             ~ 31..31
            """)
    void completesByTheTextInFrontOfTheCaret(@NotNull final String text, @NotNull final String expected) {
        final CompletionList list = atCaret(Map.of("app.conf", text.replace(';', '\n')), (analysis, position) ->
                analysis.completion(position, CompletionTrigger.invoked(), Cancellation.NONE));

        final List<String> items = list.items().stream()
                .map(item -> item.insertText() + (item.detail() == null ? "" : "[" + item.detail() + "]"))
                .toList();
        assertEquals(expected, (list.range().start() + ".." + list.range().end() + " "
                + String.join(", ", items)).strip());
    }

    @Test
    @DisplayName("completes macros that an included file defines")
    void completesMacrosOfAnInclude() {
        final CompletionList list = atCaret(files(
                "app.conf", "@include \"defaults.conf\"\n[server]\nport = ${|}\n",
                "defaults.conf", "@define PORT 8080\n"), (analysis, position) ->
                analysis.completion(position, CompletionTrigger.invoked(), Cancellation.NONE));

        assertEquals(List.of("PORT"), list.items().stream().map(item -> item.label()).toList());
    }

    @Test
    @DisplayName("offers the similar key by name and does not prefer it")
    void offersTheSimilarKey() {
        final String text = "[server]\nhots = a\n";

        final List<CodeAction> actions = actions(text);

        final CodeAction change = actions.stream()
                .filter(action -> action.title().equals("a key with a similar name exists: `host`"))
                .findFirst().orElseThrow();
        assertAll(
                () -> assertEquals(CodeActionKind.QUICK_FIX, change.kind()),
                () -> assertFalse(change.isPreferred()),
                () -> assertEquals(1, change.solved().size()),
                () -> assertEquals("[server]\nhost = a\n", apply(text, change)));
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("adds a missing key where it takes effect")
    @CsvSource(delimiter = '~', textBlock = """
            [server] # main;port = 1; ~ [server] # main;host = ;port = 1;
            [server]                  ~ [server];host =
            '# x'                     ~ '# x;[server];host = ;'
            @if defined NO;[server];@endif; ~ @if defined NO;[server];@endif;[server];host = ;
            @define S server;[${S}];port = 1; ~ @define S server;[${S}];host = ;port = 1;
            """)
    void addsAMissingKey(@NotNull final String text, @NotNull final String expected) {
        final String source = text.replace(';', '\n');

        final CodeAction action = actions(source).getFirst();

        assertAll(
                () -> assertEquals("Add `server.host`", action.title()),
                () -> assertEquals(1, action.solved().size()),
                () -> assertEquals(expected.replace(';', '\n').strip(), apply(source, action).strip()));
    }

    @Test
    @DisplayName("adds a missing key with the line ends of the file")
    void addsAMissingKeyWithTheLineEndsOfTheFile() {
        final String text = "[server]\r\nport = 1\r\n";

        assertEquals("[server]\r\nhost = \r\nport = 1\r\n", apply(text, actions(text).getFirst()));
    }

    @Test
    @DisplayName("offers nothing for a file without problems")
    void offersNothingForAValidFile() {
        assertTrue(actions("[server]\nhost = a\n").isEmpty());
    }

    @Test
    @DisplayName("renames a macro in definitions, uses, conditions and inactive branches, but not when escaped")
    void renamesEveryMention() {
        final String text = "@define HO|ST a\n@define B ${HOST}\n@if defined HOST and not defined HOST_2\n[server]\n"
                + "host = $${HOST}\n@else\nhost = ${HOST}\n@endif\n";

        assertEquals(List.of("app.conf: @define NAME a\n@define B ${NAME}\n"
                + "@if defined NAME and not defined HOST_2\n[server]\n"
                + "host = $${HOST}\n@else\nhost = ${NAME}\n@endif\n"), renamed(files("app.conf", text), "NAME"));
    }

    @Test
    @DisplayName("renames a macro in every open file that shares it")
    void renamesInConnectedFiles() {
        assertEquals(List.of(
                "app.conf: @include \"defaults.conf\"\n[server]\nport = ${PORT}\n",
                "defaults.conf: @define PORT 1\n",
                "other.conf: @include \"defaults.conf\"\n[server]\nport = ${PORT}\n"), renamed(files(
                "app.conf", "@include \"defaults.conf\"\n[server]\nport = ${|P}\n",
                "alone.conf", "@define P 2\n",
                "defaults.conf", "@define P 1\n",
                "other.conf", "@include \"defaults.conf\"\n[server]\nport = ${P}\n"), "PORT"));
    }

    @Test
    @DisplayName("refuses a used macro name and names the place")
    void refusesAUsedName() {
        final RenameRefusal refusal = refused("@define A 1\n@define B 2\n[server]\nport = ${|A}\n", "B");

        assertAll(
                () -> assertEquals("the macro `B` is already used", refusal.reason()),
                () -> assertEquals(List.of(TextRange.of(20, 21)),
                        refusal.places().stream().map(place -> place.range()).toList()));
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("refuses text that cannot name a macro")
    @CsvSource({"1x", "a b", "defined", "not"})
    void refusesAnInvalidName(@NotNull final String name) {
        assertEquals("`" + name + "` is not a macro name", refused("@define |A 1\n", name).reason());
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("has nothing to rename away from a macro name")
    @CsvSource({"[ser|ver]", "$${A|}", "@if def|ined A", "@def|ine A 1"})
    void hasNothingToRenameElsewhere(@NotNull final String text) {
        assertNull(atCaret(files("app.conf", text), (analysis, position) ->
                analysis.prepareRename(position, Cancellation.NONE)));
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("shows the value behind an entry that uses a macro")
    @CsvSource(delimiter = '~', textBlock = """
            @define P 80;[server];port = ${P};host = a ~ 33 = 80
            @define A a;[server];host = x-${A}.${A}-y  ~ 41 = x-a.a-y
            @define A a;@define B ${A};[server];host = ${B} ~ 47 = a
            @define A;[server];host = ${A}             ~ ''
            @define A a;@if defined NO;host = ${A};@endif ~ ''
            [server];host = $${A}                      ~ ''
            """)
    void showsExpandedValues(@NotNull final String text, @NotNull final String expected) {
        assertEquals(expected, String.join(", ", hints(text.replace(';', '\n'), null)));
    }

    @Test
    @DisplayName("shows hints only for the requested part of the file")
    void showsHintsInTheRequestedRange() {
        final String text = "@define P 80\n[server]\nhost = ${P}\nport = ${P}\n";

        assertEquals(List.of("45 = 80"), hints(text, TextRange.of(34, 46)));
    }

    /**
     * Opens files and asks one question at the caret of {@code app.conf}.
     *
     * @param files the texts by file name
     * @param question the request to run
     * @param <T> the type of the answer
     * @return the answer, {@code null} when the request has none
     */
    @Nullable
    private static <T> T atCaret(@NotNull final Map<String, String> files,
                                 @NotNull final BiFunction<Analysis, FilePosition, T> question) {
        final int caret = files.get("app.conf").indexOf('|');
        final Map<String, String> texts = new LinkedHashMap<>(files);
        texts.replaceAll((name, text) -> text.replace("|", ""));
        try (AnalysisHost host = AnalysisHost.builder(ConfServer.features()).build()) {
            final Analysis analysis = ConfIdeFixtures.open(host, texts);
            return question.apply(analysis, new FilePosition(ConfIdeFixtures.file(analysis, "app.conf"), caret));
        }
    }

    /**
     * Requests every action for a whole file.
     *
     * @param text the text of the file
     * @return the offered actions
     */
    @NotNull
    private static List<CodeAction> actions(@NotNull final String text) {
        try (AnalysisHost host = AnalysisHost.builder(ConfServer.features()).build()) {
            final Analysis analysis = ConfIdeFixtures.open(host, files("app.conf", text));
            final FileId file = ConfIdeFixtures.file(analysis, "app.conf");
            return analysis.codeActions(
                    CodeActionRequest.of(file, TextRange.of(0, text.length())), Cancellation.NONE);
        }
    }

    /**
     * Applies an action that changes one file.
     *
     * @param text the current text of the file
     * @param action the action to apply
     * @return the changed text
     */
    @NotNull
    private static String apply(@NotNull final String text, @NotNull final CodeAction action) {
        final WorkspaceEdit edit = Objects.requireNonNull(action.edit(), "edit");
        assertEquals(1, edit.files().size());
        return apply(text, edit.edits(edit.files().iterator().next()));
    }

    /**
     * Applies replacements that are sorted by their place.
     *
     * @param text the current text
     * @param edits the replacements in source order
     * @return the changed text
     */
    @NotNull
    private static String apply(@NotNull final String text, @NotNull final List<TextReplacement> edits) {
        String result = text;
        for (final TextReplacement edit : edits.reversed()) {
            result = edit.applyTo(result);
        }
        return result;
    }

    /**
     * Renames the macro at the caret and applies the edit.
     *
     * @param files the texts by file name
     * @param newName the new name
     * @return each changed file as its name and its new text, sorted by name
     */
    @NotNull
    private static List<String> renamed(@NotNull final Map<String, String> files, @NotNull final String newName) {
        return atCaret(files, (analysis, position) -> {
            final WorkspaceEdit edit = assertInstanceOf(RenameResult.Edits.class,
                    analysis.rename(position, newName, Cancellation.NONE)).edit();
            final List<String> result = new ArrayList<>();
            files.forEach((name, text) -> {
                final FileId file = ConfIdeFixtures.file(analysis, name);
                if (edit.files().contains(file)) {
                    result.add(name + ": " + apply(text.replace("|", ""), edit.edits(file)));
                }
            });
            return result.stream().sorted().toList();
        });
    }

    /**
     * Requests a rename that the language refuses.
     *
     * @param text the text of the file with the caret
     * @param newName the new name
     * @return the refusal
     */
    @NotNull
    private static RenameRefusal refused(@NotNull final String text, @NotNull final String newName) {
        return assertInstanceOf(RenameRefusal.class, atCaret(files("app.conf", text), (analysis, position) ->
                analysis.rename(position, newName, Cancellation.NONE)));
    }

    /**
     * Requests the inlay hints of one file.
     *
     * @param text the text of the file
     * @param range the visible part, or {@code null} for the whole file
     * @return the offset and the label of each hint
     */
    @NotNull
    private static List<String> hints(@NotNull final String text, @Nullable final TextRange range) {
        try (AnalysisHost host = AnalysisHost.builder(ConfServer.features()).build()) {
            final Analysis analysis = ConfIdeFixtures.open(host, files("app.conf", text));
            return analysis.inlayHints(ConfIdeFixtures.file(analysis, "app.conf"), range, Cancellation.NONE).stream()
                    .map(hint -> hint.offset() + " " + hint.label())
                    .toList();
        }
    }

    /**
     * Pairs file names with their texts.
     *
     * @param namesAndTexts names and texts in turn
     * @return the texts by name in the given order
     */
    @NotNull
    private static Map<String, String> files(@NotNull final String... namesAndTexts) {
        final Map<String, String> result = new LinkedHashMap<>();
        for (int index = 0; index < namesAndTexts.length; index += 2) {
            result.put(namesAndTexts[index], namesAndTexts[index + 1]);
        }
        return result;
    }
}
