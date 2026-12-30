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
import de.splatgames.aether.nodes.ide.FeatureContext;
import de.splatgames.aether.nodes.ide.FileId;
import de.splatgames.aether.nodes.ide.FileRange;
import de.splatgames.aether.nodes.ide.ParsedFile;
import de.splatgames.aether.nodes.preprocess.IncludeEdge;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.nodes.source.text.TextRange;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Finds the places in configuration files where a macro name is written.
 *
 * <p>A name stands behind {@code @define}, inside {@code ${...}} and in the condition of {@code @if} and
 * {@code @elif}. The search reads the text and not the result of the preprocessor. The preprocessor skips inactive
 * branches, but a name in them has to change with all the others.
 *
 * <h2>Thread safety</h2>
 * The class is stateless and safe for concurrent requests.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class ConfMacros {

    /**
     * Grammar of a macro name.
     */
    private static final String NAME = "[A-Za-z_][A-Za-z0-9_.-]*";

    /**
     * Complete macro name.
     */
    private static final Pattern WHOLE_NAME = Pattern.compile(NAME);

    /**
     * Definition, condition, escaped substitution or substitution, tried in this order at every offset.
     *
     * <p>An escaped substitution has no name; it is matched so that the search continues behind it.
     */
    private static final Pattern PLACES = Pattern.compile(
            "(?<![^\\r\\n])[ \\t]*+@define[ \\t]++(?<defined>" + NAME + ")"
                    + "|(?<![^\\r\\n])[ \\t]*+@(?:if|elif)(?![A-Za-z0-9_])(?<condition>[^\\r\\n]*+)"
                    + "|\\$\\$\\{"
                    + "|\\$\\{(?<used>" + NAME + ")");

    /**
     * Words of a condition that are no macro names.
     */
    @NotNull
    private static final List<String> CONDITION_WORDS = List.of("defined", "true", "false", "and", "or", "not");

    /**
     * Prevents construction of the stateless search.
     */
    private ConfMacros() {
    }

    /**
     * Holds one written macro name.
     *
     * @param name the macro name
     * @param place the file and the characters of the name
     * @author Erik Pförtner
     * @since 0.2.0
     */
    record Mention(@NotNull String name, @NotNull FileRange place) {
    }

    /**
     * Reports whether a text can name a macro everywhere, also in a condition.
     *
     * @param text the text to check
     * @return {@code true} for a valid name that is no word of a condition
     * @throws NullPointerException if {@code text} is {@code null}
     */
    static boolean isName(@NotNull final String text) {
        Objects.requireNonNull(text, "text");
        return WHOLE_NAME.matcher(text).matches() && !CONDITION_WORDS.contains(text);
    }

    /**
     * Finds the macro name that contains a caret or ends at it.
     *
     * @param context the active request context
     * @param offset the UTF-16 caret offset
     * @return the name, or {@code null} when no macro name stands there
     * @throws NullPointerException if {@code context} is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @Nullable
    static Mention at(@NotNull final FeatureContext context, final int offset) {
        Objects.requireNonNull(context, "context");
        for (final Mention mention : inText(context.file(), context.text(), context.cancellation())) {
            final TextRange range = mention.place().range();
            if (range.start() <= offset && offset <= range.end()) {
                return mention;
            }
        }
        return null;
    }

    /**
     * Finds every macro name in the files that share macros with the requested one.
     *
     * <p>A macro is visible in a file, in what the file includes and in what includes the file. The search starts at
     * the requested file and at every open one, follows the active includes, and keeps the files that hang together
     * with the requested one. A closed file that includes it is not found; a language with an index of its workspace
     * finds that one as well.
     *
     * @param context the active request context
     * @return the names, file by file and in source order, the requested file first
     * @throws NullPointerException if {@code context} is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    @Unmodifiable
    static List<Mention> inConnectedFiles(@NotNull final FeatureContext context) {
        Objects.requireNonNull(context, "context");
        final List<Map<FileId, SourceUnit>> others = new ArrayList<>();
        for (final FileId open : context.analysis().openFiles()) {
            final ParsedFile parsed = context.syntax(open);
            if (parsed != null) {
                others.add(withIncludes(context, open,
                        context.unit().map().unit(parsed.tree().root().span().unit())));
            }
        }
        final Map<FileId, SourceUnit> connected = withIncludes(context, context.file(), context.unit());
        boolean grown = true;
        while (grown) {
            context.cancellation().checkCancelled();
            grown = others.removeIf(files -> join(connected, files));
        }
        final List<Mention> result = new ArrayList<>();
        connected.forEach((file, unit) -> result.addAll(inText(file, unit.text(), context.cancellation())));
        return List.copyOf(result);
    }

    /**
     * Adds files to a group when both share one.
     *
     * @param group the group that grows
     * @param files the files to add
     * @return whether the files were added
     */
    private static boolean join(@NotNull final Map<FileId, SourceUnit> group,
                                @NotNull final Map<FileId, SourceUnit> files) {
        if (Collections.disjoint(group.keySet(), files.keySet())) {
            return false;
        }
        files.forEach(group::putIfAbsent);
        return true;
    }

    /**
     * Collects a file and everything that it includes.
     *
     * @param context the active request context
     * @param file the file to start from
     * @param unit the current text of the file in the source map of the host
     * @return a mutable map with the file first, then its includes in preprocessing order
     */
    @NotNull
    private static Map<FileId, SourceUnit> withIncludes(@NotNull final FeatureContext context,
                                                        @NotNull final FileId file,
                                                        @NotNull final SourceUnit unit) {
        final Map<FileId, SourceUnit> files = new LinkedHashMap<>();
        files.put(file, unit);
        for (final IncludeEdge edge : ConfServer.expand(context, unit).report().includes()) {
            context.cancellation().checkCancelled();
            if (edge.unit() != null) {
                final SourceUnit included = unit.map().unit(edge.unit());
                final FileRange start = context.locate(included.span(0, 0));
                if (start != null) {
                    files.putIfAbsent(start.file(), included);
                }
            }
        }
        return files;
    }

    /**
     * Finds every macro name in one text.
     *
     * @param file the file of the text
     * @param text the text to search
     * @param cancellation the cancellation of the active request
     * @return the names in source order
     */
    @NotNull
    @Unmodifiable
    private static List<Mention> inText(@NotNull final FileId file, @NotNull final SourceText text,
                                        @NotNull final Cancellation cancellation) {
        final List<Mention> result = new ArrayList<>();
        final Matcher places = PLACES.matcher(text.asString());
        while (places.find()) {
            cancellation.checkCancelled();
            if (places.group("condition") != null) {
                final Matcher names = WHOLE_NAME.matcher(text.asString())
                        .region(places.start("condition"), places.end("condition"));
                while (names.find()) {
                    if (!CONDITION_WORDS.contains(names.group())) {
                        result.add(mention(file, names, 0));
                    }
                }
            } else if (places.group("defined") != null) {
                result.add(mention(file, places, places.start("defined") - places.start()));
            } else if (places.group("used") != null) {
                result.add(mention(file, places, places.start("used") - places.start()));
            }
        }
        return List.copyOf(result);
    }

    /**
     * Creates the mention for a match that ends with a name.
     *
     * @param file the file of the text
     * @param match the current match
     * @param prefix the number of characters in front of the name
     * @return the name with its place
     */
    @NotNull
    private static Mention mention(@NotNull final FileId file, @NotNull final Matcher match, final int prefix) {
        return new Mention(match.group().substring(prefix),
                new FileRange(file, TextRange.of(match.start() + prefix, match.end())));
    }
}
