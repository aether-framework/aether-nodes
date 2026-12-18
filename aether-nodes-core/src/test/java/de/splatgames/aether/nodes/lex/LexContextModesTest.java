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

package de.splatgames.aether.nodes.lex;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies lexer-context mode mutation, limits and virtual-token validation.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class LexContextModesTest {

    @Test
    @DisplayName("push replace and pop preserve persistent stack semantics")
    void mutatesModes() {
        final LexContext context = context(4);
        final LexMode base = context.mode();
        final TestLexers.Interpolation first = new TestLexers.Interpolation(1);
        final TestLexers.Interpolation second = new TestLexers.Interpolation(2);

        context.push(first);
        context.replace(second);
        final LexMode removed = context.pop();

        assertAll(
                () -> assertThat(removed).isEqualTo(second),
                () -> assertThat(context.mode()).isSameAs(base),
                () -> assertThat(context.modes().isBase()).isTrue());
    }

    @Test
    @DisplayName("depth limit ignores extra pushes and reports one diagnostic per run")
    void enforcesDepthOnce() {
        final LexContext context = context(2);

        context.push(new TestLexers.Interpolation(1));
        context.push(new TestLexers.Interpolation(2));
        context.push(new TestLexers.Interpolation(3));
        final List<Diagnostic> diagnostics = context.completedDiagnostics();

        assertAll(
                () -> assertThat(context.modes().depth()).isEqualTo(2),
                () -> assertThat(diagnostics).hasSize(1),
                () -> assertThat(diagnostics.getFirst().code()).isSameAs(LexCodes.MODE_DEPTH_EXCEEDED),
                () -> assertThat(diagnostics.getFirst().message().toPlainString())
                        .isEqualTo("lexer modes nested too deeply (limit 2)"));

        context.begin(0, 100);
        context.push(new TestLexers.Interpolation(4));
        assertThat(context.completedDiagnostics()).isEmpty();
    }

    @Test
    @DisplayName("pop at base is a contract violation")
    void rejectsBasePop() {
        final LexContext context = context(2);

        assertThatThrownBy(context::pop)
                .isInstanceOf(LexerContractException.class)
                .hasMessageContaining("cannot pop the base mode");
    }

    @Test
    @DisplayName("mode operations reject null and non-record frames")
    void validatesModeFrames() {
        final LexContext context = context(3);

        assertAll(
                () -> assertThatNullPointerException().isThrownBy(() -> context.push(null)).withMessage("mode"),
                () -> assertThatNullPointerException().isThrownBy(() -> context.replace(null)).withMessage("mode"),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> context.push(new BadMode()))
                        .withMessageContaining("must be a record"),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> context.replace(new BadMode()))
                        .withMessageContaining("must be a record"));
    }

    @Test
    @DisplayName("virtual tokens retain emission order and reject invalid kinds")
    void queuesVirtuals() {
        final LexContext context = context(3);
        final de.splatgames.aether.nodes.kind.SyntaxKind indent = TestLexers.kind(LexKind.INDENT);

        context.emitVirtual(indent);
        context.emitVirtual(indent);

        assertAll(
                () -> assertThat(context.pendingVirtuals()).containsExactly(indent, indent),
                () -> assertThatThrownBy(() -> context.emitVirtual(TestLexers.kind(LexKind.IDENT)))
                        .isInstanceOf(LexerContractException.class).hasMessageContaining("is not virtual"),
                () -> assertThatThrownBy(() -> context.emitVirtual(TestLexers.kind(LexKind.EOF)))
                        .isInstanceOf(LexerContractException.class).hasMessageContaining("cannot emit EOF"),
                () -> assertThatThrownBy(() -> context.emitVirtual(
                                TestLexers.ForeignKind.KINDS.kind(TestLexers.ForeignKind.TOKEN)))
                        .isInstanceOf(LexerContractException.class).hasMessageContaining("vocabulary registry"),
                () -> assertThatNullPointerException().isThrownBy(() -> context.emitVirtual(null))
                        .withMessage("kind"));
    }

    @Test
    @DisplayName("virtual queue stops at its active allowance and marks overflow")
    void boundsVirtualQueue() {
        final LexContext context = context(3);
        context.begin(0, 1);

        context.emitVirtual(TestLexers.kind(LexKind.INDENT));
        context.emitVirtual(TestLexers.kind(LexKind.INDENT));

        assertAll(
                () -> assertThat(context.pendingVirtuals()).hasSize(1),
                () -> assertThat(context.virtualOverflow()).isTrue());
    }

    /**
     * Creates one active direct context with a selected mode-depth limit.
     *
     * @param maxDepth the maximum depth including the base
     * @return the active context
     */
    @NotNull
    private static LexContext context(final int maxDepth) {
        final LexContext context = new LexContext(TestLexers.unit("x"), LexKind.KINDS.vocabulary(), 0, 1,
                TestLexers.baseModes(), maxDepth, Cancellation.NONE);
        context.begin(0, 100);
        return context;
    }

    /**
     * Supplies a deliberately invalid non-record mode implementation.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class BadMode implements LexMode {
    }
}
