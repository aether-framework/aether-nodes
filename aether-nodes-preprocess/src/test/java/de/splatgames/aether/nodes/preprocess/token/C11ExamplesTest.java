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

package de.splatgames.aether.nodes.preprocess.token;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies the normative macro-replacement examples from ISO C11 section 6.10.3.5.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class C11ExamplesTest {

    @Test
    @DisplayName("C11 example 3 follows rescanning, placemarker, and stringize rules")
    void expandsExample3() {
        final MacroTable table = MiniCpp.table(
                "x 2",
                "f(a) f(x * (a))",
                "g f",
                "z z[0]",
                "h g(~",
                "m(a) a(w)",
                "w 0,1",
                "t(a) a",
                "p() int",
                "q(x) x",
                "r(x,y) x ## y",
                "str(x) # x");

        final MiniCpp.Run first = MiniCpp.run(
                "f(y+1) + f(f(z)) % t(t(g)(0) + t)(1);", table);
        final MiniCpp.Run second = MiniCpp.run(
                "g(x+(3,4)-w) | h 5) & m(f)^m(m);", table);
        final MiniCpp.Run third = MiniCpp.run(
                "p() i[] = { q(1), r(2,3), r(4,), r(,5), r(,) };", table);
        final MiniCpp.Run fourth = MiniCpp.run(
                "char c[2][6] = { str(hello), str() };", table);

        assertAll(
                () -> assertThat(MiniCpp.spellings(first.output())).isEqualTo(
                        "f ( 2 * ( y + 1 ) ) + f ( 2 * ( f ( 2 * ( z [ 0 ] ) ) ) ) "
                                + "% f ( 2 * ( 0 ) ) + t ( 1 ) ;"),
                () -> assertThat(MiniCpp.spellings(second.output())).isEqualTo(
                        "f ( 2 * ( 2 + ( 3 , 4 ) - 0 , 1 ) ) | f ( 2 * ( ~ 5 ) ) "
                                + "& f ( 2 * ( 0 , 1 ) ) ^ m ( 0 , 1 ) ;"),
                () -> assertThat(MiniCpp.spellings(third.output())).isEqualTo(
                        "int i [ ] = { 1 , 23 , 4 , 5 , } ;"),
                () -> assertThat(MiniCpp.spellings(fourth.output())).isEqualTo(
                        "char c [ 2 ] [ 6 ] = { \"hello\" , \"\" } ;"),
                () -> assertThat(MiniCpp.codes(first.diagnostics())).isEmpty(),
                () -> assertThat(MiniCpp.codes(second.diagnostics())).isEmpty(),
                () -> assertThat(MiniCpp.codes(third.diagnostics())).isEmpty(),
                () -> assertThat(MiniCpp.codes(fourth.diagnostics())).isEmpty());
    }

    @Test
    @DisplayName("C11 example 4 composes paste, prescan, and stringization")
    void expandsExample4() {
        final MacroTable table = MiniCpp.table(
                "str(s) # s",
                "xstr(s) str(s)",
                "debug(s,t) printf(\"x\" #s \"= %d, x\" #t \"= %s\", x ## s, x ## t)",
                "INCFILE(n) vers ## n",
                "glue(a,b) a ## b",
                "xglue(a,b) glue(a,b)",
                "HIGHLOW \"hello\"",
                "LOW LOW \" , world\"");

        final MiniCpp.Run debug = MiniCpp.run("debug(1,2);", table);
        final MiniCpp.Run comparison = MiniCpp.run(
                "fputs(str(strncmp(\"abc\\0d\", \"abc\", '\\4') == 0) \": @\\n\", s);", table);
        final MiniCpp.Run include = MiniCpp.run("xstr(INCFILE(2).h)", table);
        final MiniCpp.Run direct = MiniCpp.run("str(hello)", table);
        final MiniCpp.Run highLow = MiniCpp.run("glue(HIGH,LOW);", table);
        final MiniCpp.Run low = MiniCpp.run("xglue(HIGH,LOW)", table);

        assertAll(
                () -> assertThat(MiniCpp.spellings(debug.output())).isEqualTo(
                        "printf ( \"x\" \"1\" \"= %d, x\" \"2\" \"= %s\" , x1 , x2 ) ;"),
                () -> assertThat(MiniCpp.spellings(comparison.output())).isEqualTo(
                        "fputs ( \"strncmp(\\\"abc\\\\0d\\\", \\\"abc\\\", "
                                + "'\\\\4') == 0\" \": @\\n\" , s ) ;"),
                () -> assertThat(MiniCpp.spellings(include.output())).isEqualTo("\"vers2.h\""),
                () -> assertThat(MiniCpp.spellings(direct.output())).isEqualTo("\"hello\""),
                () -> assertThat(MiniCpp.spellings(highLow.output())).isEqualTo("\"hello\" ;"),
                () -> assertThat(MiniCpp.spellings(low.output())).isEqualTo("\"hello\" \" , world\""),
                () -> assertThat(MiniCpp.codes(debug.diagnostics())).isEmpty(),
                () -> assertThat(MiniCpp.codes(comparison.diagnostics())).isEmpty(),
                () -> assertThat(MiniCpp.codes(include.diagnostics())).isEmpty());
    }

    @Test
    @DisplayName("C11 example 5 applies all eight three-way placemarker combinations")
    void expandsExample5() {
        final MacroTable table = MiniCpp.table("t(x,y,z) x ## y ## z");
        final MiniCpp.Run run = MiniCpp.run(
                "int j[] = { t(1,2,3), t(4,5,), t(6,,7), t(,8,9), "
                        + "t(10,,), t(,11,), t(,,12), t(,,) };",
                table);

        assertAll(
                () -> assertThat(MiniCpp.spellings(run.output())).isEqualTo(
                        "int j [ ] = { 123 , 45 , 67 , 89 , 10 , 11 , 12 , } ;"),
                () -> assertThat(MiniCpp.codes(run.diagnostics())).isEmpty());
    }

    @Test
    @DisplayName("C11 example 7 expands variadic parameters and stringizes their raw tokens")
    void expandsExample7() {
        final MacroTable table = MiniCpp.table(
                "debug(...) fprintf(stderr, __VA_ARGS__)",
                "showlist(...) puts(#__VA_ARGS__)",
                "report(test,...) ((test)?puts(#test):printf(__VA_ARGS__))");

        final MiniCpp.Run flag = MiniCpp.run("debug(\"Flag\");", table);
        final MiniCpp.Run value = MiniCpp.run("debug(\"X = %d\\n\", x);", table);
        final MiniCpp.Run list = MiniCpp.run("showlist(The first, second, and third items.);", table);
        final MiniCpp.Run report = MiniCpp.run(
                "report(x>y, \"x is %d but y is %d\", x, y);", table);

        assertAll(
                () -> assertThat(MiniCpp.spellings(flag.output())).isEqualTo(
                        "fprintf ( stderr , \"Flag\" ) ;"),
                () -> assertThat(MiniCpp.spellings(value.output())).isEqualTo(
                        "fprintf ( stderr , \"X = %d\\n\" , x ) ;"),
                () -> assertThat(MiniCpp.spellings(list.output())).isEqualTo(
                        "puts ( \"The first, second, and third items.\" ) ;"),
                () -> assertThat(MiniCpp.spellings(report.output())).isEqualTo(
                        "( ( x > y ) ? puts ( \"x>y\" ) : printf ( \"x is %d but y is %d\" , x , y ) ) ;"),
                () -> assertThat(MiniCpp.codes(flag.diagnostics())).isEmpty(),
                () -> assertThat(MiniCpp.codes(value.diagnostics())).isEmpty(),
                () -> assertThat(MiniCpp.codes(list.diagnostics())).isEmpty(),
                () -> assertThat(MiniCpp.codes(report.diagnostics())).isEmpty());
    }
}
