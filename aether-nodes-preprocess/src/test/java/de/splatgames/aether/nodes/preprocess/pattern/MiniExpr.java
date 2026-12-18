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

package de.splatgames.aether.nodes.preprocess.pattern;

import de.splatgames.aether.nodes.parse.Parser;
import de.splatgames.aether.nodes.parse.grammar.ParserBase;
import org.jetbrains.annotations.NotNull;

/**
 * Parses a fixture expression consisting of identifiers joined by plus or minus operators.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class MiniExpr extends ParserBase<MiniRules.Kind> {

    /**
     * Creates one expression grammar over the supplied parser cursor.
     *
     * @param parser the parser cursor
     */
    MiniExpr(@NotNull final Parser parser) {
        super(parser, MiniRules.KINDS);
    }

    /**
     * Parses one partial expression and returns its operand count.
     *
     * @return the positive operand count
     */
    int expression() {
        this.expect(MiniRules.Kind.IDENT);
        int operands = 1;
        while (this.at(MiniRules.Kind.PLUS) || this.at(MiniRules.Kind.MINUS)) {
            this.bump();
            this.expect(MiniRules.Kind.IDENT);
            operands++;
        }
        return operands;
    }
}
