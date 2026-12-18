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

package de.splatgames.aether.nodes.process.toolchain.diagnostic;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

/**
 * Verifies GNU-family text parsing across compiler, linker and crash output shapes.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class GnuTextParserTest {

    /**
     * Captured GCC 12 diagnostics with include, presumed-name, option and note forms.
     */
    private static final String GCC_OUTPUT = """
            In file included from a.c:1:
            h.h: In function 'broken':
            h.h:1:27: error: 'q' undeclared (first use in this function)
                1 | int broken(void) { return q; }
                  |                           ^
            h.h:1:27: note: each undeclared identifier is reported only once for each function it appears in
            k1: In function 'f':
            k1:12:11: warning: initialization of 'int' from 'char *' makes integer from pointer without a cast \
            [-Wint-conversion]
            k1:13:10: error: 'y' undeclared (first use in this function)
            k 2:x: In function 'g':
            k 2:x:40:22: error: 'z' undeclared (first use in this function)
            """;

    @Test
    @DisplayName("parses GCC locations, includes, notes and options in tool order")
    void parsesGccOutput() {
        final ParsedToolOutput output = DiagnosticParsers.gnuText(ToolLocation.ColumnKind.DISPLAY)
                .parse(GCC_OUTPUT, null);

        assertThat(output.unparsedLines()).isZero();
        assertThat(output.diagnostics())
                .extracting(
                        ToolDiagnostic::severity,
                        diagnostic -> diagnostic.location() == null ? null : diagnostic.location().toString(),
                        ToolDiagnostic::message,
                        ToolDiagnostic::option)
                .containsExactly(
                        tuple(ToolSeverity.ERROR, "h.h:1:27", "'q' undeclared (first use in this function)", null),
                        tuple(ToolSeverity.WARNING, "k1:12:11",
                                "initialization of 'int' from 'char *' makes integer from pointer without a cast",
                                "-Wint-conversion"),
                        tuple(ToolSeverity.ERROR, "k1:13:10", "'y' undeclared (first use in this function)", null),
                        tuple(ToolSeverity.ERROR, "k 2:x:40:22", "'z' undeclared (first use in this function)", null));
        assertThat(output.diagnostics().get(0).children())
                .extracting(
                        ToolDiagnostic::message,
                        diagnostic -> diagnostic.location() == null ? null : diagnostic.location().toString())
                .containsExactly(
                        tuple("included from here", "a.c:1"),
                        tuple("each undeclared identifier is reported only once for each function it appears in",
                                "h.h:1:27"));
        assertThat(output.diagnostics().get(1).location().columnKind())
                .isEqualTo(ToolLocation.ColumnKind.DISPLAY);
    }

    @Test
    @DisplayName("ignores modern and legacy excerpts even when source text resembles an error")
    void ignoresSourceExcerpts() {
        final String output = """
                c.c:3:21: error: expected expression
                   3 | puts("x: error: y");
                     |      ^~~~~~~~~~~~~
                c.c:4:1: error: another error
                puts("legacy: error: text");
                     ^~~~~
                     replacement text
                2 errors generated.
                """;

        final ParsedToolOutput parsed = DiagnosticParsers.gnuText().parse(output, null);

        assertThat(parsed.unparsedLines()).isZero();
        assertThat(parsed.diagnostics())
                .extracting(ToolDiagnostic::message)
                .containsExactly("expected expression", "another error");
    }

    @Test
    @DisplayName("unwraps LLVM headers and parses Microsoft locations and drive-letter paths")
    void parsesNestedAndMicrosoftHeaders() {
        final String output = """
                llc-17: error: llc-17: bad.ll:2:3: error: expected instruction opcode
                  bogus i32 0
                  ^
                opt-17: C:\\dir\\a.c:3:5: error: broken
                c.c(4,21): warning: warning text [-Wsample]
                c.c(5): note: attached note
                """;

        final ParsedToolOutput parsed = DiagnosticParsers.gnuText(ToolLocation.ColumnKind.BYTE).parse(output, null);

        assertThat(parsed.unparsedLines()).isZero();
        assertThat(parsed.diagnostics())
                .extracting(
                        ToolDiagnostic::severity,
                        diagnostic -> diagnostic.location() == null ? null : diagnostic.location().toString(),
                        ToolDiagnostic::message)
                .containsExactly(
                        tuple(ToolSeverity.ERROR, "bad.ll:2:3", "expected instruction opcode"),
                        tuple(ToolSeverity.ERROR, "C:\\dir\\a.c:3:5", "broken"),
                        tuple(ToolSeverity.WARNING, "c.c:4:21", "warning text"));
        assertThat(parsed.diagnostics().get(2).option()).isEqualTo("-Wsample");
        assertThat(parsed.diagnostics().get(2).children())
                .extracting(ToolDiagnostic::message)
                .containsExactly("attached note");
    }

    @Test
    @DisplayName("parses linker diagnostics without attributing misleading locations")
    void parsesLinkerOutput() {
        final String output = """
                /usr/bin/ld: /tmp/a.o: in function `main':
                /abs/lg.c:7: undefined reference to `missing_symbol'
                collect2: error: ld returned 1 exit status
                ld.lld: error: undefined symbol: other_symbol
                >>> referenced by k1:7 (/abs/dir/k1:7)
                >>>               /tmp/l.o:(main)
                clang-21: error: linker command failed with exit code 1 (use -v to see invocation)
                """;

        final ParsedToolOutput parsed = DiagnosticParsers.gnuText().parse(output, null);

        assertThat(parsed.unparsedLines()).isZero();
        assertThat(parsed.diagnostics())
                .extracting(ToolDiagnostic::message)
                .containsExactly(
                        "undefined reference to `missing_symbol'",
                        "ld returned 1 exit status",
                        "undefined symbol: other_symbol",
                        "linker command failed with exit code 1 (use -v to see invocation)");
        assertThat(parsed.diagnostics()).allMatch(diagnostic -> diagnostic.location() == null);
        assertThat(parsed.diagnostics().get(2).children())
                .extracting(ToolDiagnostic::message)
                .containsExactly("referenced by k1:7 (/abs/dir/k1:7)", "/tmp/l.o:(main)");
    }

    @Test
    @DisplayName("recognises fatal output, trailers, Binaryen and archive-tool differences")
    void parsesFatalAndDriverOutput() {
        final String output = """
                gcc: fatal error: no input files
                compilation terminated.
                [parse exception: expected list (at 1:0)]
                Fatal: error parsing wasm
                ar: nope.o: No such file or directory
                llvm-ar-17: error: nope.o: No such file or directory
                """;

        final ParsedToolOutput parsed = DiagnosticParsers.gnuText().parse(output, null);

        assertThat(parsed.unparsedLines()).isEqualTo(2);
        assertThat(parsed.diagnostics())
                .extracting(ToolDiagnostic::severity, ToolDiagnostic::message)
                .containsExactly(
                        tuple(ToolSeverity.FATAL, "no input files"),
                        tuple(ToolSeverity.FATAL, "error parsing wasm"),
                        tuple(ToolSeverity.ERROR, "nope.o: No such file or directory"));
    }

    @Test
    @DisplayName("recognises a crash banner and ignores free-form stack output")
    void parsesCrashOutput() {
        final String output = """
                PLEASE submit a bug report to https://example.invalid/ and include the crash backtrace.
                Stack dump:
                0. Program arguments: clang
                #0 0x00000000
                ********************
                clang-17: error: clang frontend command failed with exit code 132 (use -v to see invocation)
                clang-17: note: diagnostic msg: /tmp/reproducer.c
                clang-17: note: diagnostic msg: /tmp/reproducer.sh
                ********************
                """;

        final ParsedToolOutput parsed = DiagnosticParsers.gnuText().parse(output, null);

        assertThat(parsed.unparsedLines()).isZero();
        assertThat(parsed.diagnostics())
                .extracting(ToolDiagnostic::severity, ToolDiagnostic::message)
                .containsExactly(
                        tuple(
                                ToolSeverity.ICE,
                                "PLEASE submit a bug report to https://example.invalid/ "
                                        + "and include the crash backtrace."),
                        tuple(ToolSeverity.ERROR,
                                "clang frontend command failed with exit code 132 (use -v to see invocation)"));
        assertThat(parsed.diagnostics().get(1).children())
                .extracting(ToolDiagnostic::message)
                .containsExactly("diagnostic msg: /tmp/reproducer.c", "diagnostic msg: /tmp/reproducer.sh");
    }

    @Test
    @DisplayName("treats LF, CRLF and lone CR as the same line boundaries")
    void acceptsSupportedLineEndings() {
        final String lf = "x.c:1:2: error: bad\nx.c:2:3: note: detail\n";
        final ParsedToolOutput expected = DiagnosticParsers.gnuText().parse(lf, null);

        assertThat(DiagnosticParsers.gnuText().parse(lf.replace("\n", "\r\n"), null)).isEqualTo(expected);
        assertThat(DiagnosticParsers.gnuText().parse(lf.replace('\n', '\r'), null)).isEqualTo(expected);
    }

    @Test
    @DisplayName("keeps linker information out of error diagnostics")
    void ignoresLinkerInformation() {
        final String output = """
                /usr/bin/ld: warning: generated object has no stack note
                /usr/bin/ld: NOTE: This behaviour is deprecated and will be removed in a future version of the linker
                /usr/bin/ld: skipping incompatible /usr/lib/libm.so when searching for -lm
                /usr/bin/ld: cannot find -lmissing
                """;

        final ParsedToolOutput parsed = DiagnosticParsers.gnuText().parse(output, null);

        assertThat(parsed.diagnostics()).extracting(ToolDiagnostic::severity, ToolDiagnostic::message)
                .containsExactly(
                        tuple(ToolSeverity.WARNING, "generated object has no stack note"),
                        tuple(ToolSeverity.ERROR, "cannot find -lmissing"));
        assertThat(parsed.unparsedLines()).isZero();
    }

    @Test
    @DisplayName("attaches include chains to their following note rather than a later error")
    void attachesIncludesToFollowingNote() {
        final String output = """
                inc.c:2:5: error: conflicting types for 'f'; have 'int(int)'
                In file included from inc.c:1:
                h.h:1:6: note: previous declaration of 'f' with type 'long int(void)'
                inc.c: In function 'g':
                inc.c:3:22: error: 'undeclared_thing' undeclared (first use in this function)
                inc.c:3:22: note: each undeclared identifier is reported only once for each function it appears in
                """;

        final ParsedToolOutput parsed = DiagnosticParsers.gnuText().parse(output, null);

        assertThat(parsed.diagnostics()).hasSize(2);
        assertThat(parsed.diagnostics().get(0).children()).singleElement().satisfies(note -> {
            assertThat(note.message()).isEqualTo("previous declaration of 'f' with type 'long int(void)'");
            assertThat(note.children()).singleElement().satisfies(include -> {
                assertThat(include.message()).isEqualTo("included from here");
                assertThat(include.location()).hasToString("inc.c:1");
            });
        });
        assertThat(parsed.diagnostics().get(1).children())
                .extracting(ToolDiagnostic::message)
                .containsExactly("each undeclared identifier is reported only once for each function it appears in");
    }

    @Test
    @DisplayName("attaches every line of a split include chain to its diagnostic")
    void attachesSplitIncludeChain() {
        final String output = """
                In file included from a.h:1,
                                 from b.c:2:
                a.h:3:4: error: broken declaration
                """;

        final ParsedToolOutput parsed = DiagnosticParsers.gnuText().parse(output, null);

        assertThat(parsed.unparsedLines()).isZero();
        assertThat(parsed.diagnostics()).singleElement().satisfies(diagnostic ->
                assertThat(diagnostic.children())
                        .extracting(child -> child.location().toString())
                        .containsExactly("a.h:1", "b.c:2"));
    }

    @Test
    @DisplayName("recognises warning-as-error and insertion gutters as compiler output")
    void recognisesAdditionalCompilerOutput() {
        final String output = """
                p.c:1:1: error: implicit declaration of function 'printf'
                  +++ |+#include <stdio.h>
                cc1: all warnings being treated as errors
                """;

        final ParsedToolOutput parsed = DiagnosticParsers.gnuText().parse(output, null);

        assertThat(parsed.unparsedLines()).isZero();
        assertThat(parsed.diagnostics()).extracting(ToolDiagnostic::message)
                .containsExactly("implicit declaration of function 'printf'");
    }

    @Test
    @DisplayName("keeps malformed parenthesised and GNU coordinates as unlocated diagnostics")
    void keepsMalformedCoordinatesUnlocated() {
        final String output = "a.c(3,x): error: malformed column\n"
                + "main.cs(12,5,12,9): error: MSBuild range\n"
                + "c.c(3,0): warning: zero column\n"
                + "a.c:12:0: warning: old GCC zero column\n"
                + "a.c:3:9999999999: error: oversized column\n"
                + "<command-line>:0:6: warning: no location\n";

        final ParsedToolOutput parsed = DiagnosticParsers.gnuText().parse(output, null);

        assertThat(parsed.unparsedLines()).isZero();
        assertThat(parsed.diagnostics())
                .extracting(diagnostic -> diagnostic.location() == null ? null : diagnostic.location().toString())
                .containsExactly(null, null, null, "a.c:12", "a.c:3", null);
    }

    @Test
    @DisplayName("recognises locationless frontend and LLVM failures")
    void recognisesLocationlessFailures() {
        final String output = "error: unknown target triple 'bogus-triple'\n"
                + "warning: unknown warning option '-Wbogus' [-Wunknown-warning-option]\n"
                + "fatal error: too many errors emitted\n"
                + "LLVM ERROR: program used external function 'bad'\n";

        final ParsedToolOutput parsed = DiagnosticParsers.gnuText().parse(output, null);

        assertThat(parsed.unparsedLines()).isZero();
        assertThat(parsed.diagnostics())
                .extracting(ToolDiagnostic::severity, ToolDiagnostic::message, ToolDiagnostic::option)
                .containsExactly(
                        tuple(ToolSeverity.ERROR, "unknown target triple 'bogus-triple'", null),
                        tuple(ToolSeverity.WARNING, "unknown warning option '-Wbogus'", "-Wunknown-warning-option"),
                        tuple(ToolSeverity.FATAL, "too many errors emitted", null),
                        tuple(ToolSeverity.ERROR, "program used external function 'bad'", null));
    }

    @Test
    @Timeout(value = 60, unit = TimeUnit.SECONDS)
    @DisplayName("handles every truncated structured start without repeated rescanning")
    void handlesTruncatedStructuredStarts() {
        final String output = "[\n".repeat(200_000);
        final ParsedToolOutput expected = new ParsedToolOutput(List.of(), 200_000);

        assertThat(DiagnosticParsers.gccJson().parse(output, null)).isEqualTo(expected);
        assertThat(DiagnosticParsers.sarif().parse(output, null)).isEqualTo(expected);
    }

    @Test
    @Timeout(value = 60, unit = TimeUnit.SECONDS)
    @DisplayName("counts balanced rejected structured containers without repeated decoding")
    void countsRejectedBalancedStructuredContainers() {
        final int count = 20_000;
        final String json = "[ x\n".repeat(count) + "]\n".repeat(count);
        final String sarif = "{ x\n".repeat(count) + "}\n".repeat(count);
        final ParsedToolOutput expected = new ParsedToolOutput(List.of(), count * 2);

        assertThat(DiagnosticParsers.gccJson().parse(json, null)).isEqualTo(expected);
        assertThat(DiagnosticParsers.sarif().parse(sarif, null)).isEqualTo(expected);
    }

    @Test
    @DisplayName("counts uninterpreted prose and shares the empty result")
    void countsUnparsedLines() {
        final String prose = "ordinary prose\n".repeat(1_000);

        assertThat(DiagnosticParsers.gnuText().parse(prose, null))
                .isEqualTo(new ParsedToolOutput(List.of(), 1_000));
        assertThat(DiagnosticParsers.gnuText().parse("", null)).isSameAs(ParsedToolOutput.empty());
    }
}
