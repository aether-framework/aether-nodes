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

package de.splatgames.aether.nodes.diagnostic;

import com.code_intelligence.jazzer.api.FuzzedDataProvider;
import com.code_intelligence.jazzer.junit.FuzzTest;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;

import java.util.ArrayList;
import java.util.List;

/**
 * Fuzzes bounded distance against a literal full-matrix optimal-string-alignment oracle.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class EditDistanceFuzzTest {

    /**
     * Maximum production string length.
     */
    private static final int MAX = 256;

    @FuzzTest
    @DisplayName("bounded distance agrees with a full matrix and remains symmetric for arbitrary UTF-16")
    void distanceAgreesWithNaiveMatrix(@NotNull final FuzzedDataProvider data) {
        final String left = data.consumeString(280);
        final String right = data.consumeString(280);
        final int limit = data.consumeInt(0, MAX);
        final int expected = left.length() > MAX || right.length() > MAX
                ? limit + 1 : Math.min(naiveDistance(left, right), limit + 1);
        final int actual = EditDistance.distance(left, right, limit);
        if (actual != expected) {
            throw new AssertionError("bounded distance disagrees with full matrix: " + actual + " != " + expected);
        }
        if (actual != EditDistance.distance(right, left, limit)) {
            throw new AssertionError("distance is not symmetric");
        }
        if (left.length() <= MAX && EditDistance.distance(left, left, 0) != 0) {
            throw new AssertionError("bounded identity distance is not zero");
        }

        final int count = data.consumeInt(0, 8);
        final List<String> candidates = new ArrayList<>(count);
        for (int index = 0; index < count; index++) {
            candidates.add(data.consumeString(280));
        }
        final String best = EditDistance.bestMatch(left, candidates);
        if (best != null && !candidates.contains(best)) {
            throw new AssertionError("best match was not a candidate");
        }
    }

    /**
     * Computes unrestricted optimal-string-alignment distance with a full matrix.
     *
     * @param left the first bounded string
     * @param right the second bounded string
     * @return the exact UTF-16 distance
     */
    private static int naiveDistance(@NotNull final String left, @NotNull final String right) {
        final int[][] matrix = new int[left.length() + 1][right.length() + 1];
        for (int row = 0; row <= left.length(); row++) {
            matrix[row][0] = row;
        }
        for (int column = 0; column <= right.length(); column++) {
            matrix[0][column] = column;
        }
        for (int row = 1; row <= left.length(); row++) {
            for (int column = 1; column <= right.length(); column++) {
                final int substitution = matrix[row - 1][column - 1]
                        + (left.charAt(row - 1) == right.charAt(column - 1) ? 0 : 1);
                int value = Math.min(Math.min(matrix[row - 1][column] + 1,
                        matrix[row][column - 1] + 1), substitution);
                if (row > 1 && column > 1
                        && left.charAt(row - 1) == right.charAt(column - 2)
                        && left.charAt(row - 2) == right.charAt(column - 1)) {
                    value = Math.min(value, matrix[row - 2][column - 2] + 1);
                }
                matrix[row][column] = value;
            }
        }
        return matrix[left.length()][right.length()];
    }
}
