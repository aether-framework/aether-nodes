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

package de.splatgames.aether.nodes.testkit.diagnostic;

import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.code.CodeSpace;
import de.splatgames.aether.nodes.diagnostic.code.DiagnosticCode;
import de.splatgames.aether.nodes.diagnostic.message.MessageTemplate;
import org.jetbrains.annotations.NotNull;

/**
 * Supplies label and non-label constants with line-breaking templates for V12 tests.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SuppressWarnings("ImmutableEnumChecker")
enum LabelCodes implements DiagnosticCode {

    /**
     * Label template that must remain on one line.
     */
    EXPECTED_LABEL("XL0001") {
        /**
         * Keeps the label active while exercising name lookup on a constant-specific class body.
         *
         * @return {@code false}
         */
        @Override
        public boolean retired() {
            return false;
        }
    },

    /**
     * Non-label template allowed to contain a line break.
     */
    EXPECTED("XL0002");

    /**
     * Shared owning space.
     */
    private static final CodeSpace SPACE = CodeSpace.numeric("XL").build();

    /**
     * Deliberately line-breaking template.
     */
    private static final MessageTemplate TEMPLATE = MessageTemplate.of("expected\nvalue");

    /**
     * Stable wire id.
     */
    @NotNull
    private final String id;

    /**
     * Creates one line-template fixture.
     *
     * @param id wire id
     */
    LabelCodes(@NotNull final String id) {
        this.id = id;
    }

    /**
     * Returns the wire id.
     *
     * @return configured id
     */
    @NotNull
    @Override
    public String id() {
        return this.id;
    }

    /**
     * Returns the shared owning space.
     *
     * @return label-fixture space
     */
    @NotNull
    @Override
    public CodeSpace space() {
        return SPACE;
    }

    /**
     * Returns an informational severity.
     *
     * @return {@link Severity#INFO}
     */
    @NotNull
    @Override
    public Severity defaultSeverity() {
        return Severity.INFO;
    }

    /**
     * Returns a valid lower-case summary.
     *
     * @return {@code expected value}
     */
    @NotNull
    @Override
    public String summary() {
        return "expected value";
    }

    /**
     * Returns the shared line-breaking template.
     *
     * @return test template
     */
    @NotNull
    @Override
    public MessageTemplate template() {
        return TEMPLATE;
    }

    /**
     * Returns the wire id.
     *
     * @return configured id
     */
    @NotNull
    @Override
    public String toString() {
        return this.id;
    }
}
