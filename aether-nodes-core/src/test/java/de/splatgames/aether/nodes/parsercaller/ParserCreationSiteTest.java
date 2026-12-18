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

package de.splatgames.aether.nodes.parsercaller;

import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.kind.EnumKinds;
import de.splatgames.aether.nodes.kind.KindDeclaration;
import de.splatgames.aether.nodes.kind.KindSpec;
import de.splatgames.aether.nodes.lex.TokenBuffer;
import de.splatgames.aether.nodes.parse.ParseOptions;
import de.splatgames.aether.nodes.parse.Parser;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThatIllegalStateException;

/**
 * Verifies debug marker creation sites from an external grammar caller.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ParserCreationSiteTest {

    @Test
    @DisplayName("debug open-marker failures identify the external grammar caller")
    void reportsOpenMarkerCreationSite() {
        final SourceUnit unit = SourceUnit.standalone(SourceText.of("caller.test", "x"));
        final TokenBuffer.Builder builder = TokenBuffer.builder(unit, CallerKind.KINDS.vocabulary());
        builder.add(CallerKind.KINDS.kind(CallerKind.TOKEN), 0, 0);
        final Parser parser = Parser.create(builder.build(1), ParseOptions.tree().withDebug(true),
                Diagnostics.create());
        parser.open();

        assertThatIllegalStateException().isThrownBy(parser::finish)
                .withMessageContaining("event 0 created at "
                        + "de.splatgames.aether.nodes.parsercaller.ParserCreationSiteTest"
                        + ".reportsOpenMarkerCreationSite(");
    }

    /**
     * Declares the tiny vocabulary needed by the external grammar caller.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @SuppressWarnings("ImmutableEnumChecker")
    private enum CallerKind implements KindDeclaration {

        /**
         * Ordinary token.
         */
        TOKEN(KindSpec.token()),

        /**
         * Required error token.
         */
        ERROR_TOKEN(KindSpec.errorToken()),

        /**
         * Required end-of-file token.
         */
        EOF(KindSpec.eof()),

        /**
         * Root node.
         */
        ROOT(KindSpec.node()),

        /**
         * Required error node.
         */
        ERROR_NODE(KindSpec.errorNode());

        /**
         * Enum mapping and vocabulary.
         */
        @NotNull
        private static final EnumKinds<CallerKind> KINDS = EnumKinds.of(CallerKind.class);

        /**
         * Immutable kind properties copied during registration.
         */
        @NotNull
        private final KindSpec spec;

        /**
         * Creates one tiny vocabulary declaration.
         *
         * @param spec immutable declaration properties
         */
        CallerKind(@NotNull final KindSpec spec) {
            this.spec = spec;
        }

        /**
         * Returns properties copied into the registry.
         *
         * @return immutable declaration properties
         */
        @NotNull
        @Override
        public KindSpec spec() {
            return this.spec;
        }
    }
}
