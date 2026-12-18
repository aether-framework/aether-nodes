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

import de.splatgames.aether.nodes.kind.KindSet;
import de.splatgames.aether.nodes.parse.Marker;
import de.splatgames.aether.nodes.parse.Parser;
import de.splatgames.aether.nodes.parse.grammar.ParserBase;
import org.jetbrains.annotations.NotNull;

/**
 * Records a resilient concrete-syntax event stream for the configuration language.
 *
 * <p>The grammar is flat and iterative. A file-level recovery loop consumes every unexpected token itself, including
 * unmatched closing brackets, so one malformed item cannot hide valid items later in the file.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ConfParser extends ParserBase<ConfKind> {

    /**
     * Significant token kinds that begin a file item.
     */
    @NotNull
    private static final KindSet ITEM_FIRST = ConfKind.KINDS.setOf(
            ConfKind.L_BRACKET, ConfKind.KEY, ConfKind.DIRECTIVE);

    /**
     * Binds the grammar helpers to one parser cursor.
     *
     * @param parser the single-use parser cursor
     */
    ConfParser(@NotNull final Parser parser) {
        super(parser, ConfKind.KINDS);
    }

    // @formatter:off
    // @start region="confParser"
    /**
     * Consumes the contents wrapped by the facade-owned file root.
     *
     * <p>Unexpected tokens become individual recovery nodes. The explicit progress assertion guards future changes to
     * item parsing from introducing a non-consuming loop.
     */
    void file() {
        while (!this.atEof()) {
            final int mark = this.parser().position();
            if (this.atAny(ITEM_FIRST)) {
                this.item();
            } else {
                this.bumpError("expected a section, an entry or a directive");
            }
            this.parser().requireAdvanced(mark);
        }
    }

    /**
     * Parses one section header, entry or physical directive item.
     */
    private void item() {
        final Marker item = this.open();
        if (this.eat(ConfKind.DIRECTIVE)) {
            this.complete(item, ConfKind.DIRECTIVE_LINE);
        } else if (this.eat(ConfKind.L_BRACKET)) {
            this.expect(ConfKind.KEY);
            this.expect(ConfKind.R_BRACKET);
            this.complete(item, ConfKind.HEADER);
        } else {
            this.expect(ConfKind.KEY);
            if (this.expect(ConfKind.EQ)) {
                this.eat(ConfKind.VALUE_TEXT);
            }
            this.complete(item, ConfKind.ENTRY);
        }
    }
    // @end
    // @formatter:on
}
