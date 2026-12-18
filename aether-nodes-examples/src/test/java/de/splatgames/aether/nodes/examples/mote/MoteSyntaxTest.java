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

package de.splatgames.aether.nodes.examples.mote;

import de.splatgames.aether.nodes.LanguageResult;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxTree;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.jetbrains.annotations.NotNull;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Verifies typed Mote syntax views on complete and recovered trees.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@DisplayName("Mote syntax views")
final class MoteSyntaxTest {

    /**
     * Complete sample containing every expression and item view.
     */
    @NotNull
    private static final String SAMPLE = """
            fn choose(flag: Bool, n: Int): String {
                let fixed = n;
                var mutable = fixed;
                mutable = mutable + 1;
                print((mutable), -1);
                if flag { "yes" } else { "no" }
            }
            while false { 1; }
            choose(true, 1)
            """;

    @Test
    @DisplayName("file views expose direct items and top-level functions in source order")
    void exposesFileItems() {
        final MoteSyntax.File file = sample();

        assertEquals(3, file.items().size());
        assertEquals(1, file.functions().size());
        assertInstanceOf(MoteSyntax.Function.class, file.items().get(0));
        assertInstanceOf(MoteSyntax.While.class, file.items().get(1));
        assertInstanceOf(MoteSyntax.Call.class, file.items().get(2));
    }

    @Test
    @DisplayName("function views expose names, parameters and bodies")
    void exposesFunctions() {
        final MoteSyntax.Function function = sample().functions().getFirst();

        assertEquals("choose", Objects.requireNonNull(function.name()).text());
        assertEquals(2, function.params().size());
        assertNotNull(function.body());
        final MoteSyntax.Function exact = file("fn identity(): Int { 42 }").functions().getFirst();
        assertEquals("{ 42 }", Objects.requireNonNull(exact.body()).syntax().text());
    }

    @Test
    @DisplayName("parameter views expose declared names")
    void exposesParameters() {
        final List<MoteSyntax.Param> parameters = sample().functions().getFirst().params();

        assertEquals("flag", Objects.requireNonNull(parameters.get(0).name()).text());
        assertEquals("n", Objects.requireNonNull(parameters.get(1).name()).text());
    }

    @Test
    @DisplayName("binding views expose mutability, names and initializers")
    void exposesBindings() {
        final List<MoteSyntax.Item> items = bodyItems();
        final MoteSyntax.Let immutable = assertInstanceOf(MoteSyntax.Let.class, items.get(0));
        final MoteSyntax.Let mutable = assertInstanceOf(MoteSyntax.Let.class, items.get(1));

        assertFalse(immutable.mutable());
        assertEquals("fixed", Objects.requireNonNull(immutable.name()).text());
        assertInstanceOf(MoteSyntax.Name.class, immutable.value());
        assertTrue(mutable.mutable());
        assertEquals("mutable", Objects.requireNonNull(mutable.name()).text());
    }

    @Test
    @DisplayName("expression-statement views expose their expression")
    void exposesExpressionStatements() {
        final MoteSyntax.ExprStmt statement = assertInstanceOf(MoteSyntax.ExprStmt.class, bodyItems().get(2));

        assertInstanceOf(MoteSyntax.Assign.class, statement.expression());
    }

    @Test
    @DisplayName("literal and name views expose token spelling")
    void exposesLeafExpressions() {
        final MoteSyntax.If conditional = assertInstanceOf(MoteSyntax.If.class, bodyItems().get(4));
        final MoteSyntax.Name condition = assertInstanceOf(MoteSyntax.Name.class, conditional.condition());
        final MoteSyntax.Block thenBranch = assertInstanceOf(MoteSyntax.Block.class, conditional.thenBranch());
        final MoteSyntax.Literal literal = assertInstanceOf(MoteSyntax.Literal.class, thenBranch.items().getFirst());

        assertEquals("flag", condition.name());
        assertEquals("\"yes\"", Objects.requireNonNull(literal.token()).text());
    }

    @Test
    @DisplayName("parenthesized and prefix views expose operators and operands")
    void exposesUnaryExpressions() {
        final MoteSyntax.Call call = callInFunction();
        final MoteSyntax.Paren parenthesized = assertInstanceOf(MoteSyntax.Paren.class, call.arguments().get(0));
        final MoteSyntax.Prefix prefix = assertInstanceOf(MoteSyntax.Prefix.class, call.arguments().get(1));

        assertInstanceOf(MoteSyntax.Name.class, parenthesized.inner());
        assertEquals("-", Objects.requireNonNull(prefix.operator()).text());
        assertInstanceOf(MoteSyntax.Literal.class, prefix.operand());
    }

    @Test
    @DisplayName("binary views expose left operand, operator and right operand")
    void exposesBinaryExpressions() {
        final MoteSyntax.ExprStmt statement = assertInstanceOf(MoteSyntax.ExprStmt.class, bodyItems().get(2));
        final MoteSyntax.Assign assignment = assertInstanceOf(MoteSyntax.Assign.class, statement.expression());
        final MoteSyntax.Binary binary = assertInstanceOf(MoteSyntax.Binary.class, assignment.value());

        assertInstanceOf(MoteSyntax.Name.class, binary.left());
        assertEquals("+", Objects.requireNonNull(binary.operator()).text());
        assertInstanceOf(MoteSyntax.Literal.class, binary.right());
    }

    @Test
    @DisplayName("assignment views expose target and value expressions")
    void exposesAssignments() {
        final MoteSyntax.ExprStmt statement = assertInstanceOf(MoteSyntax.ExprStmt.class, bodyItems().get(2));
        final MoteSyntax.Assign assignment = assertInstanceOf(MoteSyntax.Assign.class, statement.expression());

        assertInstanceOf(MoteSyntax.Name.class, assignment.target());
        assertInstanceOf(MoteSyntax.Binary.class, assignment.value());
    }

    @Test
    @DisplayName("call views expose the callee and arguments without the callee in the argument list")
    void exposesCalls() {
        final MoteSyntax.Call call = callInFunction();

        assertEquals("print", assertInstanceOf(MoteSyntax.Name.class, call.callee()).name());
        assertEquals(2, call.arguments().size());
    }

    @Test
    @DisplayName("block views expose direct source-ordered items")
    void exposesBlocks() {
        final MoteSyntax.Block body = Objects.requireNonNull(sample().functions().getFirst().body());

        assertEquals(5, body.items().size());
        assertInstanceOf(MoteSyntax.If.class, body.items().getLast());
    }

    @Test
    @DisplayName("conditional views expose condition and both branches")
    void exposesConditionals() {
        final MoteSyntax.If conditional = assertInstanceOf(MoteSyntax.If.class, bodyItems().get(4));

        assertInstanceOf(MoteSyntax.Name.class, conditional.condition());
        assertInstanceOf(MoteSyntax.Block.class, conditional.thenBranch());
        assertInstanceOf(MoteSyntax.Block.class, conditional.elseBranch());
    }

    @Test
    @DisplayName("while views expose condition and body")
    void exposesLoops() {
        final MoteSyntax.While loop = assertInstanceOf(MoteSyntax.While.class, sample().items().get(1));

        assertInstanceOf(MoteSyntax.Literal.class, loop.condition());
        assertNotNull(loop.body());
    }

    @Test
    @DisplayName("while views retain a block condition separately from the loop body")
    void distinguishesBlockConditionFromBody() {
        final MoteSyntax.File file = file("while { true } { 42 }");
        final MoteSyntax.While loop = assertInstanceOf(MoteSyntax.While.class, file.items().getFirst());

        assertEquals("{ true }", Objects.requireNonNull(loop.condition()).syntax().text());
        assertEquals("{ 42 }", Objects.requireNonNull(loop.body()).syntax().text());
    }

    @Test
    @DisplayName("view accessors remain total on the recovered broken-program tree")
    void staysTotalOnRecoveredTree() throws IOException {
        final Path path = Path.of("src/test/resources/examples/mote/err/broken.mote");
        final String input = Files.readString(path, StandardCharsets.UTF_8);
        final SyntaxTree tree = Objects.requireNonNull(Mote.parse("broken.mote", input).value());

        assertDoesNotThrow(() -> {
            final MoteSyntax.File file = MoteSyntax.File.TYPE.require(tree.root());
            file.items();
            file.functions();
            for (final SyntaxNode node : tree.root().descendants()) {
                readRecoveredNode(node);
            }
        });
    }

    @Test
    @DisplayName("item unions skip parser recovery nodes")
    void skipsRecoveryNodes() {
        final MoteSyntax.File file = MoteSyntax.File.TYPE.require(
                Objects.requireNonNull(Mote.parse("recovery.mote", "$; 1").value()).root());

        assertEquals(1, file.items().size());
        assertInstanceOf(MoteSyntax.Literal.class, file.items().getFirst());
        assertNull(MoteSyntax.Item.TYPE.cast(findError(file)));
    }

    /**
     * Finds the parser recovery node retained by the malformed sample.
     */
    @NotNull
    private static SyntaxNode findError(@NotNull final MoteSyntax.File file) {
        for (final SyntaxNode node : file.syntax().descendants()) {
            if (node.kind().equals(MoteKind.KINDS.kind(MoteKind.ERROR))) {
                return node;
            }
        }
        throw new AssertionError("no recovery node found");
    }

    /**
     * Parses the complete sample and requires a clean file view.
     */
    @NotNull
    private static MoteSyntax.File sample() {
        final LanguageResult<SyntaxTree> result = Mote.parse("views.mote", SAMPLE);
        assertFalse(result.hasErrors(), result::render);
        return MoteSyntax.File.TYPE.require(Objects.requireNonNull(result.value()).root());
    }

    /**
     * Parses one clean text and returns its complete file view.
     */
    @NotNull
    private static MoteSyntax.File file(@NotNull final String text) {
        final LanguageResult<SyntaxTree> result = Mote.parse("views.mote", text);
        assertFalse(result.hasErrors(), result::render);
        return MoteSyntax.File.TYPE.require(Objects.requireNonNull(result.value()).root());
    }

    /**
     * Returns direct items of the sample function body.
     */
    @NotNull
    private static List<MoteSyntax.Item> bodyItems() {
        return Objects.requireNonNull(sample().functions().getFirst().body()).items();
    }

    /**
     * Returns the built-in print call from the sample function.
     */
    @NotNull
    private static MoteSyntax.Call callInFunction() {
        final MoteSyntax.ExprStmt statement = assertInstanceOf(MoteSyntax.ExprStmt.class, bodyItems().get(3));
        return assertInstanceOf(MoteSyntax.Call.class, statement.expression());
    }

    /**
     * Invokes every accessor whose descriptor accepts a recovered node.
     */
    private static void readRecoveredNode(@NotNull final SyntaxNode node) {
        final MoteSyntax.Function function = MoteSyntax.Function.TYPE.cast(node);
        if (function != null) {
            function.name();
            function.params();
            function.body();
        }
        final MoteSyntax.Param parameter = MoteSyntax.Param.TYPE.cast(node);
        if (parameter != null) {
            parameter.name();
        }
        final MoteSyntax.Let binding = MoteSyntax.Let.TYPE.cast(node);
        if (binding != null) {
            binding.mutable();
            binding.name();
            binding.value();
        }
        final MoteSyntax.ExprStmt statement = MoteSyntax.ExprStmt.TYPE.cast(node);
        if (statement != null) {
            statement.expression();
        }
        readRecoveredExpression(node);
    }

    /**
     * Invokes expression-specific accessors whose descriptors accept a recovered node.
     */
    private static void readRecoveredExpression(@NotNull final SyntaxNode node) {
        final MoteSyntax.Literal literal = MoteSyntax.Literal.TYPE.cast(node);
        if (literal != null) {
            literal.token();
        }
        final MoteSyntax.Name name = MoteSyntax.Name.TYPE.cast(node);
        if (name != null) {
            name.name();
        }
        final MoteSyntax.Paren parenthesized = MoteSyntax.Paren.TYPE.cast(node);
        if (parenthesized != null) {
            parenthesized.inner();
        }
        final MoteSyntax.Prefix prefix = MoteSyntax.Prefix.TYPE.cast(node);
        if (prefix != null) {
            prefix.operator();
            prefix.operand();
        }
        readRecoveredComposite(node);
    }

    /**
     * Invokes composite-expression accessors whose descriptors accept a recovered node.
     */
    private static void readRecoveredComposite(@NotNull final SyntaxNode node) {
        final MoteSyntax.Binary binary = MoteSyntax.Binary.TYPE.cast(node);
        if (binary != null) {
            binary.left();
            binary.operator();
            binary.right();
        }
        final MoteSyntax.Assign assignment = MoteSyntax.Assign.TYPE.cast(node);
        if (assignment != null) {
            assignment.target();
            assignment.value();
        }
        final MoteSyntax.Call call = MoteSyntax.Call.TYPE.cast(node);
        if (call != null) {
            call.callee();
            call.arguments();
        }
        readRecoveredControl(node);
    }

    /**
     * Invokes block and control-flow accessors whose descriptors accept a recovered node.
     */
    private static void readRecoveredControl(@NotNull final SyntaxNode node) {
        final MoteSyntax.Block block = MoteSyntax.Block.TYPE.cast(node);
        if (block != null) {
            block.items();
        }
        final MoteSyntax.If conditional = MoteSyntax.If.TYPE.cast(node);
        if (conditional != null) {
            conditional.condition();
            conditional.thenBranch();
            conditional.elseBranch();
        }
        final MoteSyntax.While loop = MoteSyntax.While.TYPE.cast(node);
        if (loop != null) {
            loop.condition();
            loop.body();
        }
    }
}
