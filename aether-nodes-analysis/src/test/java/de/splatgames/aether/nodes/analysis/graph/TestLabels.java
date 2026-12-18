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

package de.splatgames.aether.nodes.analysis.graph;

/**
 * Supplies label enums shared by the path-policy tests.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class TestLabels {

    /**
     * Prevents construction of the fixture container.
     */
    private TestLabels() {
    }

    /**
     * Models lexical-parent and import edges.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    enum Label {
        /**
         * Lexical parent edge.
         */
        PARENT,
        /**
         * Named-import edge.
         */
        NAMED_IMPORT,
        /**
         * Star-import edge.
         */
        STAR_IMPORT
    }

    /**
     * Supplies two labels for compact combinator tests.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    enum Ab {
        /**
         * First label.
         */
        A,
        /**
         * Second label.
         */
        B
    }

    /**
     * Supplies 64 labels for boundary testing.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    enum L64 {
        /**
         * Label 00.
         */
        L00,
        /**
         * Label 01.
         */
        L01,
        /**
         * Label 02.
         */
        L02,
        /**
         * Label 03.
         */
        L03,
        /**
         * Label 04.
         */
        L04,
        /**
         * Label 05.
         */
        L05,
        /**
         * Label 06.
         */
        L06,
        /**
         * Label 07.
         */
        L07,
        /**
         * Label 08.
         */
        L08,
        /**
         * Label 09.
         */
        L09,
        /**
         * Label 10.
         */
        L10,
        /**
         * Label 11.
         */
        L11,
        /**
         * Label 12.
         */
        L12,
        /**
         * Label 13.
         */
        L13,
        /**
         * Label 14.
         */
        L14,
        /**
         * Label 15.
         */
        L15,
        /**
         * Label 16.
         */
        L16,
        /**
         * Label 17.
         */
        L17,
        /**
         * Label 18.
         */
        L18,
        /**
         * Label 19.
         */
        L19,
        /**
         * Label 20.
         */
        L20,
        /**
         * Label 21.
         */
        L21,
        /**
         * Label 22.
         */
        L22,
        /**
         * Label 23.
         */
        L23,
        /**
         * Label 24.
         */
        L24,
        /**
         * Label 25.
         */
        L25,
        /**
         * Label 26.
         */
        L26,
        /**
         * Label 27.
         */
        L27,
        /**
         * Label 28.
         */
        L28,
        /**
         * Label 29.
         */
        L29,
        /**
         * Label 30.
         */
        L30,
        /**
         * Label 31.
         */
        L31,
        /**
         * Label 32.
         */
        L32,
        /**
         * Label 33.
         */
        L33,
        /**
         * Label 34.
         */
        L34,
        /**
         * Label 35.
         */
        L35,
        /**
         * Label 36.
         */
        L36,
        /**
         * Label 37.
         */
        L37,
        /**
         * Label 38.
         */
        L38,
        /**
         * Label 39.
         */
        L39,
        /**
         * Label 40.
         */
        L40,
        /**
         * Label 41.
         */
        L41,
        /**
         * Label 42.
         */
        L42,
        /**
         * Label 43.
         */
        L43,
        /**
         * Label 44.
         */
        L44,
        /**
         * Label 45.
         */
        L45,
        /**
         * Label 46.
         */
        L46,
        /**
         * Label 47.
         */
        L47,
        /**
         * Label 48.
         */
        L48,
        /**
         * Label 49.
         */
        L49,
        /**
         * Label 50.
         */
        L50,
        /**
         * Label 51.
         */
        L51,
        /**
         * Label 52.
         */
        L52,
        /**
         * Label 53.
         */
        L53,
        /**
         * Label 54.
         */
        L54,
        /**
         * Label 55.
         */
        L55,
        /**
         * Label 56.
         */
        L56,
        /**
         * Label 57.
         */
        L57,
        /**
         * Label 58.
         */
        L58,
        /**
         * Label 59.
         */
        L59,
        /**
         * Label 60.
         */
        L60,
        /**
         * Label 61.
         */
        L61,
        /**
         * Label 62.
         */
        L62,
        /**
         * Label 63.
         */
        L63
    }

    /**
     * Supplies 65 labels for boundary testing.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    enum L65 {
        /**
         * Label 00.
         */
        L00,
        /**
         * Label 01.
         */
        L01,
        /**
         * Label 02.
         */
        L02,
        /**
         * Label 03.
         */
        L03,
        /**
         * Label 04.
         */
        L04,
        /**
         * Label 05.
         */
        L05,
        /**
         * Label 06.
         */
        L06,
        /**
         * Label 07.
         */
        L07,
        /**
         * Label 08.
         */
        L08,
        /**
         * Label 09.
         */
        L09,
        /**
         * Label 10.
         */
        L10,
        /**
         * Label 11.
         */
        L11,
        /**
         * Label 12.
         */
        L12,
        /**
         * Label 13.
         */
        L13,
        /**
         * Label 14.
         */
        L14,
        /**
         * Label 15.
         */
        L15,
        /**
         * Label 16.
         */
        L16,
        /**
         * Label 17.
         */
        L17,
        /**
         * Label 18.
         */
        L18,
        /**
         * Label 19.
         */
        L19,
        /**
         * Label 20.
         */
        L20,
        /**
         * Label 21.
         */
        L21,
        /**
         * Label 22.
         */
        L22,
        /**
         * Label 23.
         */
        L23,
        /**
         * Label 24.
         */
        L24,
        /**
         * Label 25.
         */
        L25,
        /**
         * Label 26.
         */
        L26,
        /**
         * Label 27.
         */
        L27,
        /**
         * Label 28.
         */
        L28,
        /**
         * Label 29.
         */
        L29,
        /**
         * Label 30.
         */
        L30,
        /**
         * Label 31.
         */
        L31,
        /**
         * Label 32.
         */
        L32,
        /**
         * Label 33.
         */
        L33,
        /**
         * Label 34.
         */
        L34,
        /**
         * Label 35.
         */
        L35,
        /**
         * Label 36.
         */
        L36,
        /**
         * Label 37.
         */
        L37,
        /**
         * Label 38.
         */
        L38,
        /**
         * Label 39.
         */
        L39,
        /**
         * Label 40.
         */
        L40,
        /**
         * Label 41.
         */
        L41,
        /**
         * Label 42.
         */
        L42,
        /**
         * Label 43.
         */
        L43,
        /**
         * Label 44.
         */
        L44,
        /**
         * Label 45.
         */
        L45,
        /**
         * Label 46.
         */
        L46,
        /**
         * Label 47.
         */
        L47,
        /**
         * Label 48.
         */
        L48,
        /**
         * Label 49.
         */
        L49,
        /**
         * Label 50.
         */
        L50,
        /**
         * Label 51.
         */
        L51,
        /**
         * Label 52.
         */
        L52,
        /**
         * Label 53.
         */
        L53,
        /**
         * Label 54.
         */
        L54,
        /**
         * Label 55.
         */
        L55,
        /**
         * Label 56.
         */
        L56,
        /**
         * Label 57.
         */
        L57,
        /**
         * Label 58.
         */
        L58,
        /**
         * Label 59.
         */
        L59,
        /**
         * Label 60.
         */
        L60,
        /**
         * Label 61.
         */
        L61,
        /**
         * Label 62.
         */
        L62,
        /**
         * Label 63.
         */
        L63,
        /**
         * Label 64.
         */
        L64
    }


    /**
     * Supplies no labels for the empty-enum case.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    enum None {
    }

    /**
     * Supplies a constant with a constant-specific class body.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    enum Bodied {
        /**
         * Constant whose runtime class is not the declaring enum class.
         */
        X {
        },
        /**
         * Ordinary constant.
         */
        Y
    }

    /**
     * Supplies four labels to the fuzz decoder.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    enum Label4 {
        /**
         * First fuzz label.
         */
        A,
        /**
         * Second fuzz label.
         */
        B,
        /**
         * Third fuzz label.
         */
        C,
        /**
         * Fourth fuzz label.
         */
        D
    }
}
