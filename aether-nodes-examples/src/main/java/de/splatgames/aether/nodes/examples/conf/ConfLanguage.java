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

package de.splatgames.aether.nodes.examples.conf;

import de.splatgames.aether.nodes.Language;
import de.splatgames.aether.nodes.kit.config.KitConfigCodes;
import de.splatgames.aether.nodes.kit.lines.KitLinesCodes;
import de.splatgames.aether.nodes.lex.Lexer;
import de.splatgames.aether.nodes.preprocess.PreprocessCodes;
import org.jetbrains.annotations.NotNull;

/**
 * Defines the lossless configuration example language and its diagnostic registry.
 *
 * <p>A file is a sequence of section headers, entries and physical directive lines. A header has the form
 * {@code [name]}; an entry has the form {@code key = value}. Names begin with an ASCII letter or underscore and
 * continue with ASCII letters, digits, underscores, dots or hyphens. A dot is part of a name rather than a nested-table
 * separator. Values extend to the physical line end, exclude surrounding horizontal blanks and may be empty. A number
 * sign starts a comment only outside a value. CR, LF and CRLF are accepted and retained losslessly.
 *
 * <p>{@link ConfCheck} preprocesses directives and substitutions before parsing, then resolves and validates typed
 * configuration values. {@link ConfFormatter} parses the physical source so directives remain visible nodes and
 * comments remain attached to their syntax. Malformed input always produces a recovered tree and ordered diagnostics.
 * String parsing treats a leading U+FEFF as input and reports {@code AN0100}; file loading strips a recognized
 * byte-order mark.
 *
 * <h2>Thread safety</h2>
 * The language facade and all registered declarations are immutable and safe for concurrent use. Each parse owns its
 * mutable lexer, parser and diagnostic state.
 *
 * <h2>Performance</h2>
 * Tokenization and parsing are linear in source length. The grammar contains no recursive rule.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ConfCheck
 * @see ConfFormatter
 */
public final class ConfLanguage {

    // @formatter:off
    // @start region="confLanguage"
    /**
     * Reusable language facade configured for preprocessing, configuration and line-kit diagnostics.
     */
    @NotNull
    public static final Language LANGUAGE = Language.builder(
                    "conf", ConfKind.KINDS, Lexer.of(ConfKind.KINDS, new ConfLexer()))
            .tree(ConfKind.FILE, ConfParser::new, ConfParser::file)
            .codes(ConfCodes.class)
            .codes(PreprocessCodes.class)
            .codes(KitConfigCodes.class)
            .codes(KitLinesCodes.class)
            .explainCommand("conf --explain")
            .build();
    // @end
    // @formatter:on

    /**
     * Prevents construction of the language container.
     */
    private ConfLanguage() {
    }
}
