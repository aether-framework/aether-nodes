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

package de.splatgames.aether.nodes.format;

import com.code_intelligence.jazzer.api.FuzzedDataProvider;
import com.code_intelligence.jazzer.junit.FuzzTest;
import de.splatgames.aether.nodes.control.Cancellation;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Fuzzes bounded document trees against determinism, coordinates, whitespace, and value invariants.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class DocPrinterFuzzTest {

    /**
     * Text fragments that contain no whitespace or physical line terminator.
     */
    @NotNull
    private static final List<String> TEXT_FRAGMENTS = List.of(
            "a", "b", "c", "0", "1", "(", ")", ",", ";", "日", "😀");

    @FuzzTest
    @DisplayName("random documents print deterministically with valid nested listener coordinates")
    void randomDocs(@NotNull final FuzzedDataProvider data) {
        final GroupId[] groupIds = {
                GroupId.create("g0"), GroupId.create("g1"), GroupId.create("g2"), GroupId.create("g3")
        };
        final int[] budget = {200};
        final Doc doc = randomDoc(data, groupIds, budget, 0);
        final PrintOptions options = PrintOptions.defaults()
                .withLineWidth(data.consumeInt(1, 40))
                .withTabs(data.consumeBoolean())
                .withLineSeparator(data.consumeBoolean() ? "\n" : "\r\n");
        final DocPrinter printer = DocPrinter.create(options);

        final String first = printer.print(doc);
        final String second = printer.print(doc);
        final ArrayList<Event> events = new ArrayList<>();
        final StringBuilder appended = new StringBuilder();
        printer.print(doc, appended, 0, recording(events), Cancellation.NONE);
        final int startIndent = data.consumeInt(0, 8);
        final ArrayList<Event> indentedEvents = new ArrayList<>();
        final StringBuilder indented = new StringBuilder();
        printer.print(doc, indented, startIndent, recording(indentedEvents), Cancellation.NONE);

        final Doc copy = copy(doc);
        assertThat(second).isEqualTo(first);
        assertThat(appended).hasToString(first);
        assertThat(copy).isEqualTo(doc);
        assertThat(copy.hashCode()).isEqualTo(doc.hashCode());
        assertNoGeneratedTrailingWhitespace(first, options.lineSeparator());
        assertNoGeneratedTrailingWhitespace(indented.toString(), options.lineSeparator());
        assertValidEvents(events, first, options.lineSeparator());
        assertValidEvents(indentedEvents, indented.toString(), options.lineSeparator());
    }

    /**
     * Builds one bounded random document tree from the provider.
     *
     * @param data the fuzz input provider
     * @param groupIds the reusable group identities
     * @param budget the remaining node count in a mutable one-element array
     * @param depth the current tree depth
     * @return a generated document
     */
    @NotNull
    private static Doc randomDoc(@NotNull final FuzzedDataProvider data, @NotNull final GroupId[] groupIds,
                                 @NotNull final int[] budget, final int depth) {
        budget[0]--;
        if (budget[0] <= 0 || depth >= 64) {
            return randomText(data);
        }
        return switch (data.consumeInt(0, 11)) {
            case 0 -> randomText(data);
            case 1 -> new Doc.Line(Doc.LineKind.values()[data.consumeInt(0, 3)]);
            case 2 -> new Doc.Concat(randomChildren(data, groupIds, budget, depth, 4));
            case 3 -> new Doc.Group(randomDoc(data, groupIds, budget, depth + 1), data.consumeBoolean(),
                    data.consumeBoolean() ? groupIds[data.consumeInt(0, groupIds.length - 1)] : null);
            case 4 -> new Doc.Indent(randomDoc(data, groupIds, budget, depth + 1));
            case 5 -> new Doc.Align(data.consumeInt(1, 1_000),
                    randomDoc(data, groupIds, budget, depth + 1));
            case 6 -> new Doc.IfBreak(
                    randomDoc(data, groupIds, budget, depth + 1),
                    randomDoc(data, groupIds, budget, depth + 1),
                    data.consumeBoolean() ? groupIds[data.consumeInt(0, groupIds.length - 1)] : null);
            case 7 -> new Doc.Fill(randomChildren(data, groupIds, budget, depth, 6));
            case 8 -> new Doc.LineSuffix(randomDoc(data, groupIds, budget, depth + 1));
            case 9 -> new Doc.LineSuffixBoundary();
            case 10 -> new Doc.BreakParent();
            case 11 -> new Doc.Annotated(new String("annotation-" + data.consumeInt(0, 7)),
                    randomDoc(data, groupIds, budget, depth + 1));
            default -> throw new AssertionError("unreachable document kind");
        };
    }

    /**
     * Builds a bounded child list while honoring the shared node budget.
     *
     * @param data the fuzz input provider
     * @param groupIds the reusable group identities
     * @param budget the remaining node count
     * @param depth the parent depth
     * @param exclusiveLimit one beyond the maximum requested child count
     * @return the generated children
     */
    @NotNull
    private static List<Doc> randomChildren(@NotNull final FuzzedDataProvider data,
                                            @NotNull final GroupId[] groupIds, @NotNull final int[] budget,
                                            final int depth, final int exclusiveLimit) {
        final int count = data.consumeInt(0, exclusiveLimit - 1);
        final ArrayList<Doc> children = new ArrayList<>(count);
        for (int index = 0; index < count && budget[0] > 0; index++) {
            children.add(randomDoc(data, groupIds, budget, depth + 1));
        }
        return children;
    }

    /**
     * Builds a short whitespace-free text from the fixed fuzz alphabet.
     *
     * @param data the fuzz input provider
     * @return a valid text document
     */
    @NotNull
    private static Doc.Text randomText(@NotNull final FuzzedDataProvider data) {
        final int length = data.consumeInt(0, 8);
        final StringBuilder text = new StringBuilder(length * 2);
        for (int index = 0; index < length; index++) {
            text.append(TEXT_FRAGMENTS.get(data.consumeInt(0, TEXT_FRAGMENTS.size() - 1)));
        }
        return new Doc.Text(text.toString());
    }

    /**
     * Rebuilds a bounded fuzz tree while retaining identity-valued group ids and annotations.
     *
     * @param doc the document to copy
     * @return a structurally equal fresh root
     */
    @NotNull
    private static Doc copy(@NotNull final Doc doc) {
        return switch (doc) {
            case final Doc.Text text -> new Doc.Text(text.text());
            case final Doc.Line line -> new Doc.Line(line.kind());
            case final Doc.Concat concat -> new Doc.Concat(copyList(concat.parts()));
            case final Doc.Group group -> new Doc.Group(copy(group.contents()), group.shouldBreak(), group.id());
            case final Doc.Indent indent -> new Doc.Indent(copy(indent.contents()));
            case final Doc.Align align -> new Doc.Align(align.spaces(), copy(align.contents()));
            case final Doc.IfBreak ifBreak -> new Doc.IfBreak(
                    copy(ifBreak.breakContents()), copy(ifBreak.flatContents()), ifBreak.group());
            case final Doc.Fill fill -> new Doc.Fill(copyList(fill.parts()));
            case final Doc.LineSuffix suffix -> new Doc.LineSuffix(copy(suffix.contents()));
            case final Doc.LineSuffixBoundary _ -> new Doc.LineSuffixBoundary();
            case final Doc.BreakParent _ -> new Doc.BreakParent();
            case final Doc.Annotated annotated -> new Doc.Annotated(
                    annotated.annotation(), copy(annotated.contents()));
        };
    }

    /**
     * Copies one bounded fuzz child list.
     *
     * @param docs the source children
     * @return fresh child roots in the same order
     */
    @NotNull
    private static List<Doc> copyList(@NotNull final List<Doc> docs) {
        final ArrayList<Doc> copies = new ArrayList<>(docs.size());
        for (final Doc doc : docs) {
            copies.add(copy(doc));
        }
        return copies;
    }

    /**
     * Asserts that every completed line ends in source text rather than generated whitespace.
     *
     * @param output the printer output
     * @param separator the configured line separator
     */
    private static void assertNoGeneratedTrailingWhitespace(@NotNull final String output,
                                                            @NotNull final String separator) {
        int start = 0;
        int end = output.indexOf(separator, start);
        while (end >= 0) {
            if (end > start) {
                final char last = output.charAt(end - 1);
                assertThat(last).isNotIn(' ', '\t');
            }
            start = end + separator.length();
            end = output.indexOf(separator, start);
        }
    }

    /**
     * Asserts nesting, monotonicity, bounds, and recomputed coordinates for listener events.
     *
     * @param events the recorded events
     * @param output the complete output
     * @param separator the configured line separator
     */
    private static void assertValidEvents(@NotNull final List<Event> events, @NotNull final String output,
                                          @NotNull final String separator) {
        final ArrayDeque<Object> open = new ArrayDeque<>();
        int previousOffset = 0;
        for (final Event event : events) {
            assertThat(event.position().offset()).isBetween(previousOffset, output.length());
            assertThat(event.position()).isEqualTo(positionAt(output, separator, event.position().offset()));
            if (event.enter()) {
                open.push(event.annotation());
            } else {
                assertThat(open).isNotEmpty();
                assertThat(open.pop()).isSameAs(event.annotation());
            }
            previousOffset = event.position().offset();
        }
        assertThat(open).isEmpty();
    }

    /**
     * Recomputes output-relative coordinates at one UTF-16 offset.
     *
     * @param output the complete output
     * @param separator the configured separator
     * @param offset the event offset
     * @return the literal coordinates at that offset
     */
    @NotNull
    private static PrintPosition positionAt(@NotNull final String output, @NotNull final String separator,
                                            final int offset) {
        int line = 0;
        int lineStart = 0;
        int search = 0;
        int found = output.indexOf(separator, search);
        while (found >= 0 && found + separator.length() <= offset) {
            line++;
            lineStart = found + separator.length();
            search = lineStart;
            found = output.indexOf(separator, search);
        }
        return new PrintPosition(offset, line, offset - lineStart);
    }

    /**
     * Creates a listener that stores every event without transforming annotation identity.
     *
     * @param events the destination list
     * @return the recording listener
     */
    @NotNull
    private static DocPrintListener recording(@NotNull final List<Event> events) {
        return new DocPrintListener() {
            @Override
            public void enter(@NotNull final Object annotation, @NotNull final PrintPosition position) {
                events.add(new Event(true, annotation, position));
            }

            @Override
            public void exit(@NotNull final Object annotation, @NotNull final PrintPosition position) {
                events.add(new Event(false, annotation, position));
            }
        };
    }

    /**
     * Stores one recorded listener event.
     *
     * @param enter whether this is an enter event
     * @param annotation the original annotation instance
     * @param position the reported position
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Event(boolean enter, @NotNull Object annotation, @NotNull PrintPosition position) {
    }
}
