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

package de.splatgames.aether.nodes.testkit.internal;

import com.code_intelligence.jazzer.api.FuzzedDataProvider;
import com.code_intelligence.jazzer.junit.FuzzTest;
import com.sun.source.tree.ClassTree;
import com.sun.source.tree.CompilationUnitTree;
import com.sun.source.tree.LiteralTree;
import com.sun.source.tree.VariableTree;
import com.sun.source.util.JavacTask;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import javax.tools.Diagnostic;
import javax.tools.DiagnosticCollector;
import javax.tools.JavaCompiler;
import javax.tools.JavaFileObject;
import javax.tools.SimpleJavaFileObject;
import javax.tools.ToolProvider;
import java.net.URI;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies whole-file expectation location, Java literal decoding and malformed-input totality.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class JavaLiteralLocatorTest {

    @Test
    @DisplayName("locate returns literal UTF-16 bounds, indentation and decoded value")
    void locatesLiteralBounds() {
        final String source = "    expect(\"x\");\n";

        final JavaLiteralLocator.Location location = JavaLiteralLocator.of(source).locate(1);

        assertAll(
                () -> assertThat(location.start()).isEqualTo(11),
                () -> assertThat(location.end()).isEqualTo(14),
                () -> assertThat(location.indentation()).isEqualTo("    "),
                () -> assertThat(location.value()).isEqualTo("x"),
                () -> assertThat(source.substring(location.start(), location.end())).isEqualTo("\"x\""));
    }

    @Test
    @DisplayName("the opening parenthesis line selects a call whose identifier is on the preceding line")
    void parenthesisLineSelectsCall() {
        final JavaLiteralLocator locator = JavaLiteralLocator.of("expect\n    (\"x\")\n");

        assertAll(
                () -> assertThat(locator.locate(2).value()).isEqualTo("x"),
                () -> assertThatIllegalStateException()
                        .isThrownBy(() -> locator.locate(1))
                        .withMessage("no call to expect( found on line 1"));
    }

    @Test
    @DisplayName("whole-file lexing finds a call after a text block closes on the same line")
    void findsCallAfterTextBlock() {
        final String source = """
                final String first = ""\"
                        old
                        ""\"; expect("b");
                """;

        assertThat(JavaLiteralLocator.of(source).locate(3).value()).isEqualTo("b");
    }

    @Test
    @DisplayName("comments may surround a sole literal argument")
    void skipsCommentsAroundLiteral() {
        assertThat(JavaLiteralLocator.of("expect(/* before */ \"x\" /* after */)\n").locate(1).value())
                .isEqualTo("x");
    }

    @Test
    @DisplayName("a non-literal argument and a compound literal expression are distinguished")
    void rejectsUnsafeArgumentShapes() {
        assertAll(
                () -> assertThatIllegalStateException()
                        .isThrownBy(() -> JavaLiteralLocator.of("expect(VALUE)\n").locate(1))
                        .withMessage("the expected value is not a string literal or text block"),
                () -> assertThatIllegalStateException()
                        .isThrownBy(() -> JavaLiteralLocator.of("expect(\"a\" + \"b\")\n").locate(1))
                        .withMessage("the expected value is not a single literal"));
    }

    @Test
    @DisplayName("two expectation parentheses on one line are ambiguous even when qualified")
    void rejectsTwoCandidates() {
        assertThatIllegalStateException()
                .isThrownBy(() -> JavaLiteralLocator.of("expect(\"a\"); other.expect(\"b\");\n").locate(1))
                .withMessage("two expectations on one line cannot be updated");
    }

    @Test
    @DisplayName("expectation spellings inside comments and strings are ignored")
    void ignoresNonCodeSpellings() {
        final String source = "// expect(\"comment\")\nString s = \"expect(\";\nexpect(\"real\");\n";

        assertAll(
                () -> assertThatIllegalStateException()
                        .isThrownBy(() -> JavaLiteralLocator.of(source).locate(1))
                        .withMessage("no call to expect( found on line 1"),
                () -> assertThatIllegalStateException()
                        .isThrownBy(() -> JavaLiteralLocator.of(source).locate(2))
                        .withMessage("no call to expect( found on line 2"),
                () -> assertThat(JavaLiteralLocator.of(source).locate(3).value()).isEqualTo("real"));
    }

    @Test
    @DisplayName("an unterminated block comment hides later tokens without another exception")
    void unterminatedCommentStopsLexing() {
        assertThatIllegalStateException()
                .isThrownBy(() -> JavaLiteralLocator.of("/* open\nexpect(\"x\")\n").locate(2))
                .withMessage("no call to expect( found on line 2");
    }

    @Test
    @DisplayName("locate validates one-based existing source lines")
    void validatesLine() {
        final JavaLiteralLocator locator = JavaLiteralLocator.of("expect(\"x\")\n");

        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> locator.locate(0))
                        .withMessage("line must be positive: 0"),
                () -> assertThatIllegalStateException()
                        .isThrownBy(() -> locator.locate(3))
                        .withMessage("line 3 does not exist"));
    }

    @Test
    @DisplayName("an ordinary literal cannot escape across a physical source line")
    void ordinaryLiteralStopsAtLineTerminator() {
        final String source = "expect(\"a\\" + '\n' + "b\");\nexpect(\"later\");\n";
        final JavaLiteralLocator locator = JavaLiteralLocator.of(source);

        assertAll(
                () -> assertThatIllegalStateException()
                        .isThrownBy(() -> locator.locate(1))
                        .withMessage("the expected value is not a string literal or text block"),
                () -> assertThatIllegalStateException()
                        .isThrownBy(() -> locator.locate(3))
                        .withMessage("no call to expect( found on line 3"));
    }

    @Test
    @DisplayName("decode follows Unicode eligibility and ordinary escape translation")
    void decodesUnicodeAndOrdinaryEscapes() {
        final String slash = "\\";

        assertAll(
                () -> assertThat(JavaLiteralLocator.decode("\"" + slash + "uuu0041\"")).isEqualTo("A"),
                () -> assertThat(JavaLiteralLocator.decode("\"\\\\A\"")).isEqualTo("\\A"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> JavaLiteralLocator.decode("\"" + slash + "A\"")),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> JavaLiteralLocator.decode("\"" + slash + "u00\"")),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> JavaLiteralLocator.decode(
                                "\"" + slash + "uD800" + slash + slash + slash + "uD800\"")),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> JavaLiteralLocator.decode("\"a" + slash + "\nb\""))
                        .withMessage("ordinary string literal contains a line terminator"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> JavaLiteralLocator.decode("\"a" + slash + "\r\nb\""))
                        .withMessage("ordinary string literal contains a line terminator"));
    }

    @Test
    @DisplayName("decode applies text-block CRLF normalization, indentation and escapes")
    void decodesTextBlock() {
        final String literal = "\"\"\"\r\n    a\\s\r\n    \"\"\"";

        assertThat(JavaLiteralLocator.decode(literal)).isEqualTo("a \n");
    }

    @Test
    @DisplayName("decode rejects a text block without the required opening line terminator")
    void rejectsInvalidTextBlockOpening() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> JavaLiteralLocator.decode("\"\"\"x\"\"\""))
                .withMessage("text block opening delimiter has no line terminator");
    }

    @Test
    @DisplayName("literal decoding agrees with the system Java compiler when it is available")
    void agreesWithJavac() throws Exception {
        final JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        Assumptions.assumeTrue(compiler != null, "the system Java compiler is required");
        final String slash = "\\";
        final List<String> literals = new ArrayList<>();
        literals.add("\"simple\"");
        literals.add("\"q\\001\"");
        literals.add("\"line\\nnext\"");
        for (final String text : TextBlockEncoderTest.encoderCorpus()) {
            literals.add(TextBlockEncoder.encode(text, "    ", "\r\n"));
        }
        literals.add("\"" + slash + "uuu0041\"");
        literals.add("\"" + slash + slash + "u0041\"");
        literals.add("\"" + slash + slash + "A\"");
        literals.add("\"" + slash + "uD800" + slash + "n\"");

        for (final String literal : literals) {
            assertThat(JavaLiteralLocator.decode(literal)).isEqualTo(javacValue(compiler, literal));
        }
    }

    @Test
    @DisplayName("locator factories reject null source and literal input")
    void rejectsNulls() {
        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> JavaLiteralLocator.of(null))
                        .withMessage("source"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> JavaLiteralLocator.decode(null))
                        .withMessage("literal"));
    }

    @FuzzTest
    @DisplayName("random source either yields a valid literal location or a documented state failure")
    void locateIsTotal(@NotNull final FuzzedDataProvider data) {
        final int line = data.consumeInt(1, 64);
        final String source = data.consumeRemainingAsString();
        final JavaLiteralLocator locator = JavaLiteralLocator.of(source);

        try {
            final JavaLiteralLocator.Location location = locator.locate(line);
            assertAll(
                    () -> assertThat(location.start()).isGreaterThanOrEqualTo(0),
                    () -> assertThat(location.end())
                            .isGreaterThan(location.start())
                            .isLessThanOrEqualTo(source.length()),
                    () -> assertThat(JavaLiteralLocator.decode(source.substring(location.start(), location.end())))
                            .isEqualTo(location.value()));
        } catch (final IllegalStateException expected) {
            assertThat(expected).isNotNull();
        }
    }

    @FuzzTest
    @DisplayName("random literal text returns a value or throws only IllegalArgumentException")
    void decodeIsTotal(@NotNull final FuzzedDataProvider data) {
        final String literal = data.consumeRemainingAsString();

        try {
            assertThat(JavaLiteralLocator.decode(literal)).isNotNull();
        } catch (final IllegalArgumentException expected) {
            assertThat(expected).isNotNull();
        }
    }

    /**
     * Parses one literal initializer with javac and returns its decoded constant value.
     *
     * @param compiler system Java compiler
     * @param literal complete literal source spelling
     * @return parsed literal value
     * @throws Exception if javac cannot parse the in-memory source
     */
    @NotNull
    private static String javacValue(@NotNull final JavaCompiler compiler, @NotNull final String literal)
            throws Exception {
        final DiagnosticCollector<JavaFileObject> diagnostics = new DiagnosticCollector<>();
        final JavaFileObject source = new SourceFile("class C { String value = " + literal + "; }");
        final JavacTask task = (JavacTask) compiler.getTask(
                null,
                null,
                diagnostics,
                List.of("-proc:none"),
                null,
                List.of(source));
        final CompilationUnitTree unit = task.parse().iterator().next();
        assertThat(diagnostics.getDiagnostics())
                .filteredOn(diagnostic -> diagnostic.getKind() == Diagnostic.Kind.ERROR)
                .isEmpty();
        final ClassTree type = (ClassTree) unit.getTypeDecls().getFirst();
        final VariableTree field = (VariableTree) type.getMembers().getFirst();
        final LiteralTree initializer = (LiteralTree) field.getInitializer();
        return (String) initializer.getValue();
    }

    /**
     * Supplies one in-memory source file to javac without writing class files.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class SourceFile extends SimpleJavaFileObject {

        /**
         * Complete source contents.
         */
        private final String source;

        /**
         * Creates one synthetic source file.
         *
         * @param source complete Java source
         */
        private SourceFile(@NotNull final String source) {
            super(URI.create("string:///C.java"), Kind.SOURCE);
            this.source = source;
        }

        /**
         * Returns the immutable in-memory source contents.
         *
         * @param ignoreEncodingErrors ignored because the source is already decoded
         * @return complete source contents
         */
        @Override
        @NotNull
        public CharSequence getCharContent(final boolean ignoreEncodingErrors) {
            return this.source;
        }
    }
}
