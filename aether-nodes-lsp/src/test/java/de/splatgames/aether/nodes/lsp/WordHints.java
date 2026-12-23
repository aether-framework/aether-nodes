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

package de.splatgames.aether.nodes.lsp;

import de.splatgames.aether.nodes.ide.FeatureContext;
import de.splatgames.aether.nodes.ide.FileId;
import de.splatgames.aether.nodes.ide.IdeQueries;
import de.splatgames.aether.nodes.ide.hints.InlayHint;
import de.splatgames.aether.nodes.ide.hints.InlayHintProvider;
import de.splatgames.aether.nodes.ide.navigation.Markup;
import de.splatgames.aether.nodes.source.text.TextRange;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Shows behind every word how often it stands in the open files, so that a change of one file alters the hints of
 * another.
 *
 * <p>The data of a hint is the offset of its word, and its tooltip is the word in bold. The word {@code none} has no
 * tooltip, {@code now} has a complete one and no data, and {@code both} has both. The setting {@code tiny.hints} with
 * the value {@code false} switches the hints off.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class WordHints implements InlayHintProvider {

    /**
     * Finds the words of a text.
     */
    @NotNull
    private static final Pattern WORD = Pattern.compile("[A-Za-z][A-Za-z0-9]*");

    /**
     * Counts the word before every hint in the open files.
     *
     * @param context file context
     * @param range visible part
     * @return one hint for each word of the file
     */
    @NotNull
    @Override
    public List<InlayHint> hints(@NotNull final FeatureContext context, @NotNull final TextRange range) {
        final List<InlayHint> result = new ArrayList<>();
        if ("false".equals(context.settings().find("tiny.hints"))) {
            return result;
        }
        final Matcher word = WORD.matcher(context.text().asString());
        while (word.find()) {
            final InlayHint hint = InlayHint.type(word.end(), ": " + count(context, word.group()));
            final String data = Integer.toString(word.start());
            result.add(switch (word.group()) {
                case "now" -> hint.withTooltip(Markup.plaintext("at once"));
                case "both" -> hint.withTooltip(Markup.markdown("*at once*")).withData(data);
                default -> hint.withData(data);
            });
        }
        return result;
    }

    /**
     * Reads the word at the offset in the data.
     *
     * @param context file context
     * @param data offset of the word
     * @return the word in bold, or {@code null} for {@code none}
     */
    @Nullable
    @Override
    public Markup resolve(@NotNull final FeatureContext context, @NotNull final String data) {
        final Matcher word = WORD.matcher(context.text().asString());
        if (!word.find(Integer.parseInt(data)) || word.group().equals("none")) {
            return null;
        }
        return Markup.markdown("**" + word.group() + "**");
    }

    /**
     * Counts a word in the open files.
     *
     * @param context file context
     * @param wanted word
     * @return number of its places
     */
    private static long count(@NotNull final FeatureContext context, @NotNull final String wanted) {
        long result = 0;
        for (final FileId file : context.analysis().openFiles()) {
            result += WORD.matcher(context.query(IdeQueries.PARSE, file).text().asString()).results()
                    .filter(found -> found.group().equals(wanted)).count();
        }
        return result;
    }
}
