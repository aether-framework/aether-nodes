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
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies text-block escaping, whitespace preservation and decoder/compiler round trips.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class TextBlockEncoderTest {

    @Test
    @DisplayName("ordinary trailing spaces and tabs are preserved with explicit escapes")
    void escapesTrailingSpacesAndTabs() {
        assertThat(TextBlockEncoder.encode("x  \n\ty\n", "", "\n"))
                .isEqualTo("\"\"\"\n    x \\s\n    \\ty\n    \"\"\"");
    }

    @Test
    @DisplayName("every third quote in a quote run is escaped")
    void escapesQuoteRuns() {
        assertAll(
                () -> assertThat(TextBlockEncoder.encode("\"\"\"\n", "", "\n"))
                        .isEqualTo("\"\"\"\n    \"\"\\\"\n    \"\"\""),
                () -> assertThat(TextBlockEncoder.encode("\"\"\"\"\n", "", "\n"))
                        .isEqualTo("\"\"\"\n    \"\"\\\"\"\n    \"\"\""),
                () -> assertThat(TextBlockEncoder.encode("\"\"\"\"\"\"\n", "", "\n"))
                        .isEqualTo("\"\"\"\n    \"\"\\\"\"\"\\\"\n    \"\"\""));
    }

    @Test
    @DisplayName("control units use fixed-width octal escapes and carriage return uses its named escape")
    void escapesControls() {
        final String text = new String(new char[]{0x0001, '5', 0x001F, 0x0000, 0x007F, 0x0085, '\r', '\t', '\n'});

        assertThat(TextBlockEncoder.encode(text, "", "\n"))
                .isEqualTo("\"\"\"\n    \\0015\\037\\000\u007F\u0085\\r\\t\n    \"\"\"");
    }

    @Test
    @DisplayName("backslashes, unpaired surrogates and valid astral pairs retain their values")
    void escapesUnicodeAndBackslashes() throws Exception {
        final JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        Assumptions.assumeTrue(compiler != null, "the system Java compiler is required");
        final String high = String.valueOf((char) 0xD800);
        final String text = "\\u{2028}" + high + "\\" + high + "😀\n";
        final String encoded = TextBlockEncoder.encode(text, "", "\n");

        assertAll(
                () -> assertThat(encoded).isEqualTo(
                        "\"\"\"\n    \\\\u{2028}\\uD800\\134\\uD800😀\n    \"\"\""),
                () -> assertThat(JavaLiteralLocator.decode(encoded)).isEqualTo(text),
                () -> assertThat(javacValue(compiler, encoded)).isEqualTo(text));
    }

    @Test
    @DisplayName("trailing non-ASCII Java whitespace is protected by a newline escape and continuation")
    void protectsTrailingUnicodeWhitespace() {
        assertAll(
                () -> assertThat(TextBlockEncoder.encode("x　\ny\n", "", "\n"))
                        .isEqualTo("\"\"\"\n    x　\\n\\\n    y\n    \"\"\""),
                () -> assertThat(TextBlockEncoder.encode("　\n", "", "\n"))
                        .isEqualTo("\"\"\"\n    　\\n\\\n    \"\"\""),
                () -> assertThat(TextBlockEncoder.encode("x　 \n", "", "\n"))
                        .isEqualTo("\"\"\"\n    x　\\s\n    \"\"\""),
                () -> assertThat(JavaLiteralLocator.decode(
                        TextBlockEncoder.encode("x\u00A0\n", "", "\n")))
                        .isEqualTo("x\u00A0\n"));
    }

    @Test
    @DisplayName("blank lines carry no indentation and a final ordinary space uses a space escape")
    void encodesBlankLines() {
        assertAll(
                () -> assertThat(TextBlockEncoder.encode("\n\n", "", "\n"))
                        .isEqualTo("\"\"\"\n\n\n    \"\"\""),
                () -> assertThat(TextBlockEncoder.encode(" \n", "", "\n"))
                        .isEqualTo("\"\"\"\n    \\s\n    \"\"\""),
                () -> assertThat(TextBlockEncoder.encode("   \n", "", "\n"))
                        .isEqualTo("\"\"\"\n      \\s\n    \"\"\""));
    }

    @Test
    @DisplayName("CRLF source output escapes a carriage return that belongs to snapshot content")
    void usesCrLfPhysicalLines() {
        assertThat(TextBlockEncoder.encode("a\r\n", "\t", "\r\n"))
                .isEqualTo("\"\"\"\r\n\t    a\\r\r\n\t    \"\"\"");
    }

    @Test
    @DisplayName("empty snapshot text uses the empty ordinary string literal")
    void emptyTextUsesOrdinaryLiteral() {
        assertThat(TextBlockEncoder.encode("", "", "\n")).isEqualTo("\"\"");
    }

    @Test
    @DisplayName("encoder preconditions reject unterminated text, invalid indentation and unknown line separators")
    void validatesPreconditions() {
        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> TextBlockEncoder.encode("x", "", "\n"))
                        .withMessage("text must be empty or end with a line feed"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> TextBlockEncoder.encode("", " x", "\n"))
                        .withMessage("indentation must contain only spaces and tabs"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> TextBlockEncoder.encode("", "", "\r"))
                        .withMessage("lineSeparator must be LF or CRLF"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> TextBlockEncoder.encode(null, "", "\n"))
                        .withMessage("text"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> TextBlockEncoder.encode("", null, "\n"))
                        .withMessage("indentation"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> TextBlockEncoder.encode("", "", null))
                        .withMessage("lineSeparator"));
    }

    @FuzzTest
    @DisplayName("encoded random text round trips and contains no unsafe raw control or surrogate units")
    void roundTrip(@NotNull final FuzzedDataProvider data) {
        final String text = Normalization.snapshot(data.consumeRemainingAsString());
        final int indentationChoice = data.consumeInt(0, 2);
        final String indentation = switch (indentationChoice) {
            case 0 -> "";
            case 1 -> "    ";
            default -> "\t\t";
        };
        final String lineSeparator = data.consumeBoolean() ? "\n" : "\r\n";

        final String encoded = TextBlockEncoder.encode(text, indentation, lineSeparator);

        assertAll(
                () -> assertThat(JavaLiteralLocator.decode(encoded)).isEqualTo(text),
                () -> assertThat(hasUnsafeRawUnit(encoded)).isFalse());
    }

    @Test
    @DisplayName("encoded control and Unicode corpus agrees with the system Java compiler when it is available")
    void agreesWithJavac() throws Exception {
        final JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        Assumptions.assumeTrue(compiler != null, "the system Java compiler is required");
        final List<String> corpus = encoderCorpus();

        for (final String text : corpus) {
            final String literal = TextBlockEncoder.encode(text, "\t\t", "\r\n");
            assertAll(
                    () -> assertThat(JavaLiteralLocator.decode(literal)).isEqualTo(text),
                    () -> assertThat(javacValue(compiler, literal)).isEqualTo(text));
        }
    }

    /**
     * Detects raw controls other than source line separators and indentation tabs, plus unpaired surrogates.
     *
     * @param literal encoded source literal
     * @return {@code true} when an unsafe raw unit remains
     */
    private static boolean hasUnsafeRawUnit(@NotNull final String literal) {
        for (int index = 0; index < literal.length(); index++) {
            final char unit = literal.charAt(index);
            if (unit < 0x0020 && unit != '\n' && unit != '\r' && unit != '\t') {
                return true;
            }
            if (Character.isHighSurrogate(unit) && index + 1 < literal.length()
                    && Character.isLowSurrogate(literal.charAt(index + 1))) {
                index++;
            } else if (Character.isSurrogate(unit)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Builds a fixed differential corpus containing controls, whitespace, quote runs, backslashes and surrogates.
     *
     * @return normalized text values
     */
    @NotNull
    static List<String> encoderCorpus() {
        final List<String> corpus = new ArrayList<>();
        final StringBuilder ascii = new StringBuilder();
        for (int unit = 0; unit <= 0x007F; unit++) {
            ascii.append((char) unit).append('x').append('\n');
        }
        corpus.add(ascii.toString());
        final int[] whitespace = {
                0x0085, 0x00A0, 0x1680, 0x2000, 0x2001, 0x2002, 0x2003, 0x2004, 0x2005,
                0x2006, 0x2007, 0x2008, 0x2009, 0x200A, 0x2028, 0x2029, 0x205F, 0x3000, 0xFEFF
        };
        for (final int unit : whitespace) {
            final String character = String.valueOf((char) unit);
            corpus.add(character + "start\nmid" + character + "dle\nend" + character + "\n");
        }
        for (int quotes = 1; quotes <= 7; quotes++) {
            corpus.add("\"".repeat(quotes) + '\n');
        }
        for (int slashes = 1; slashes <= 4; slashes++) {
            corpus.add("\\".repeat(slashes) + "u0041\n");
        }
        corpus.add(String.valueOf((char) 0xD800) + '\n');
        corpus.add(String.valueOf((char) 0xDC00) + '\n');
        corpus.add(String.valueOf((char) 0xD800) + "\\u\n");
        corpus.add(String.valueOf((char) 0xD800) + "\\" + (char) 0xD800 + '\n');
        corpus.add(" \n   \n        \n");
        return corpus;
    }

    /**
     * Parses one encoded initializer with javac and returns its literal value.
     *
     * @param compiler system Java compiler
     * @param literal complete encoded literal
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
        return (String) ((LiteralTree) field.getInitializer()).getValue();
    }

    /**
     * Supplies one in-memory source file to javac.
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
