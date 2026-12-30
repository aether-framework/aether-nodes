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

import de.splatgames.aether.nodes.examples.conf.ConfCheck;
import de.splatgames.aether.nodes.examples.conf.ConfViews;
import de.splatgames.aether.nodes.ide.FeatureContext;
import de.splatgames.aether.nodes.ide.completion.CompletionItem;
import de.splatgames.aether.nodes.ide.completion.CompletionKind;
import de.splatgames.aether.nodes.ide.completion.CompletionList;
import de.splatgames.aether.nodes.ide.completion.CompletionTrigger;
import de.splatgames.aether.nodes.kit.config.schema.TableSchema;
import de.splatgames.aether.nodes.kit.config.schema.ValueType;
import de.splatgames.aether.nodes.preprocess.text.TemplateTextMacro;
import de.splatgames.aether.nodes.preprocess.text.TextMacro;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.nodes.source.text.TextRange;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Proposes keys, section names and macro names.
 *
 * <p>The text in front of the caret decides what fits. A half-written line rarely has a useful syntax node.
 *
 * <h2>Thread safety</h2>
 * The class is stateless and safe for concurrent requests.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class ConfCompletion {

    /**
     * Line up to the caret that opens a substitution and holds at most the start of its name.
     */
    private static final Pattern MACRO = Pattern.compile("(?<!\\$)\\$\\{[A-Za-z0-9_.-]*$");

    /**
     * Line up to the caret that opens a section header and holds at most the start of its name.
     */
    private static final Pattern SECTION = Pattern.compile("[ \\t]*\\[[ \\t]*[A-Za-z0-9_.-]*");

    /**
     * Line up to the caret that holds at most the start of a key.
     */
    private static final Pattern KEY = Pattern.compile("[ \\t]*[A-Za-z0-9_.-]*");

    /**
     * Prevents construction of the stateless provider.
     */
    private ConfCompletion() {
    }

    // @formatter:off
    // @start region="confCompletion"
    /**
     * Proposes the names that fit in front of the caret.
     *
     * @param context the active request context
     * @param offset the UTF-16 caret offset
     * @param trigger what made the client ask; the answer does not depend on it
     * @return the proposals, or an empty list where no name can stand
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    static CompletionList complete(@NotNull final FeatureContext context, final int offset,
                                   @NotNull final CompletionTrigger trigger) {
        Objects.requireNonNull(trigger, "trigger");
        final SourceText text = context.text();
        final TextRange word = CompletionList.wordRange(text, offset, ConfCompletion::isNamePart);
        final String line = text.slice(text.lines().lineStart(text.lines().lineOf(offset)), offset);
        if (MACRO.matcher(line).find()) {
            return CompletionList.of(word, macros(context, word));
        }
        if (SECTION.matcher(line).matches()) {
            return CompletionList.of(word, sections(text, word));
        }
        if (KEY.matcher(line).matches()) {
            return CompletionList.of(word, keys(context, word));
        }
        return CompletionList.empty(offset);
    }
    // @end
    // @formatter:on

    // @formatter:off
    // @start region="confCompletionKeys"
    /**
     * Proposes the keys that the schema knows and that the section does not have yet.
     *
     * @param context the active request context
     * @param word the characters that an accepted key replaces
     * @return the keys in the order of the schema
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    @Unmodifiable
    private static List<CompletionItem> keys(@NotNull final FeatureContext context,
                                             @NotNull final TextRange word) {
        final ConfServer.Section section = ConfServer.sectionAt(context, word.start());
        final SyntaxToken name = section == null ? null : section.header().name();
        final TableSchema table = name == null ? null : ConfCheck.SCHEMA.root().table(name.text());
        if (table == null) {
            return List.of();
        }
        final Set<String> present = new HashSet<>();
        for (final ConfViews.Entry entry : section.entries()) {
            if (entry.key() != null && !entry.key().range().equals(word)) {
                present.add(entry.key().text());
            }
        }
        final String assign = nextIs(context.text(), word.end(), '=') ? "" : " = ";
        final List<CompletionItem> items = new ArrayList<>();
        for (final String key : table.keyNames()) {
            final ValueType type = table.keyType(key);
            if (type != null && !present.contains(key)) {
                items.add(CompletionItem.of(key, CompletionKind.PROPERTY)
                        .withDetail(type.describe()).withInsertText(key + assign));
            }
        }
        return List.copyOf(items);
    }
    // @end
    // @formatter:on

    /**
     * Proposes the sections that the schema knows.
     *
     * @param text the text of the file
     * @param word the characters that an accepted name replaces
     * @return the sections in the order of the schema
     */
    @NotNull
    @Unmodifiable
    private static List<CompletionItem> sections(@NotNull final SourceText text, @NotNull final TextRange word) {
        final String close = nextIs(text, word.end(), ']') ? "" : "]";
        final TableSchema root = ConfCheck.SCHEMA.root();
        return root.keyNames().stream()
                .filter(name -> root.table(name) != null)
                .map(name -> CompletionItem.of(name, CompletionKind.MODULE).withInsertText(name + close))
                .toList();
    }

    /**
     * Proposes the macros of the file and of its includes.
     *
     * @param context the active request context
     * @param word the characters that an accepted name replaces
     * @return the macros in the order of their names, each with its value
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    @Unmodifiable
    private static List<CompletionItem> macros(@NotNull final FeatureContext context, @NotNull final TextRange word) {
        final String close = nextIs(context.text(), word.end(), '}') ? "" : "}";
        final List<CompletionItem> items = new ArrayList<>();
        for (final TextMacro macro : ConfServer.expand(context, context.unit()).macros().macros()) {
            final CompletionItem item = CompletionItem.of(macro.name(), CompletionKind.CONSTANT)
                    .withInsertText(macro.name() + close);
            items.add(macro instanceof TemplateTextMacro template ? item.withDetail(template.body()) : item);
        }
        return List.copyOf(items);
    }

    /**
     * Reports whether a character follows, at most separated by blanks.
     *
     * @param text the text of the file
     * @param offset the offset to look behind
     * @param wanted the character to find
     * @return whether it is the next character that is no blank
     */
    private static boolean nextIs(@NotNull final SourceText text, final int offset, final char wanted) {
        int next = offset;
        while (next < text.length() && (text.charAt(next) == ' ' || text.charAt(next) == '\t')) {
            next++;
        }
        return next < text.length() && text.charAt(next) == wanted;
    }

    /**
     * Reports whether a code point can stand in the name of a key, a section or a macro.
     *
     * @param codePoint the code point to classify
     * @return {@code true} for an ASCII letter or digit, underscore, dot and hyphen
     */
    private static boolean isNamePart(final int codePoint) {
        return codePoint >= 'A' && codePoint <= 'Z' || codePoint >= 'a' && codePoint <= 'z'
                || codePoint >= '0' && codePoint <= '9' || codePoint == '_' || codePoint == '.' || codePoint == '-';
    }
}
