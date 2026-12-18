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

package de.splatgames.aether.nodes.kit.jvmsig.syntax;

import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.parse.ParseOptions;
import de.splatgames.aether.nodes.parse.ParseResult;
import de.splatgames.aether.nodes.parse.Parsing;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Objects;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies that value-mode signature rules also produce a complete deterministic event stream.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class SignatureSyntaxDumpTest {

    @Test
    @DisplayName("a generic variable-arity method has the expected lossless syntax event dump")
    void dumpsMethodEvents() {
        final SourceText text = SourceText.of("<signature>",
                "<T extends Comparable<? super T>> void sort(List<T> list, String... rest) "
                        + "throws java.io.IOException");
        final ParseResult<MethodSyntax> result = Parsing.parse(
                SignatureLexer.tokenize(text),
                ParseOptions.tree().withMaxNesting(128),
                Diagnostics.create(),
                SignatureParser::new,
                SignatureParser::method);

        assertThat(result.diagnostics()).isEmpty();
        assertThat(Objects.requireNonNull(result.events()).dump()).isEqualTo("""
                METHOD_SIG@0..100
                  MODIFIERS@0..0
                  TYPE_PARAMS@0..33
                    LT@0..1 "<"
                    TYPE_PARAM@1..32
                      IDENT@1..2 "T"
                      EXTENDS@3..10 "extends"
                      TYPE@11..32
                        CLASS_TYPE@11..32
                          SEGMENT@11..32
                            IDENT@11..21 "Comparable"
                            TYPE_ARGS@21..32
                              LT@21..22 "<"
                              TYPE_ARG@22..31
                                WILDCARD@22..31
                                  QUESTION@22..23 "?"
                                  SUPER@24..29 "super"
                                  TYPE@30..31
                                    CLASS_TYPE@30..31
                                      SEGMENT@30..31
                                        IDENT@30..31 "T"
                                    DIMS@31..31
                              GT@31..32 ">"
                        DIMS@32..32
                    GT@32..33 ">"
                  TYPE@34..38
                    VOID@34..38 "void"
                    DIMS@38..38
                  IDENT@39..43 "sort"
                  PARAMS@43..73
                    L_PAREN@43..44 "("
                    PARAM@44..56
                      TYPE@44..51
                        CLASS_TYPE@44..51
                          SEGMENT@44..51
                            IDENT@44..48 "List"
                            TYPE_ARGS@48..51
                              LT@48..49 "<"
                              TYPE_ARG@49..50
                                TYPE@49..50
                                  CLASS_TYPE@49..50
                                    SEGMENT@49..50
                                      IDENT@49..50 "T"
                                  DIMS@50..50
                              GT@50..51 ">"
                        DIMS@51..51
                      IDENT@52..56 "list"
                      DIMS@56..56
                    COMMA@56..57 ","
                    PARAM@58..72
                      TYPE@58..64
                        CLASS_TYPE@58..64
                          SEGMENT@58..64
                            IDENT@58..64 "String"
                        DIMS@64..64
                      ELLIPSIS@64..67 "..."
                      DIMS@67..67
                      IDENT@68..72 "rest"
                      DIMS@72..72
                    R_PAREN@72..73 ")"
                  DIMS@73..73
                  THROWS_CLAUSE@74..100
                    THROWS@74..80 "throws"
                    TYPE@81..100
                      CLASS_TYPE@81..100
                        SEGMENT@81..85
                          IDENT@81..85 "java"
                        DOT@85..86 "."
                        SEGMENT@86..88
                          IDENT@86..88 "io"
                        DOT@88..89 "."
                        SEGMENT@89..100
                          IDENT@89..100 "IOException"
                      DIMS@100..100
                  EOF@100..100 ""
                """);
    }
}
