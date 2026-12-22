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
package de.splatgames.aether.nodes.lsp.protocol.symbol;

import de.splatgames.aether.nodes.json.Json;
import de.splatgames.aether.nodes.json.JsonValue;
import de.splatgames.aether.nodes.lsp.protocol.LspPosition;
import de.splatgames.aether.nodes.lsp.protocol.LspRange;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies document-symbol builders and iterative deep and wide tree handling.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class LspDocumentSymbolTest {

    @Test
    @DisplayName("document symbols encode full and minimal forms in protocol order")
    void roundTripsWireForms() {
        final LspDocumentSymbol child = symbol("child", List.of());
        final LspDocumentSymbol value = LspDocumentSymbol.builder("root", 5, range(), range())
                .detail("detail")
                .tags(List.of(1))
                .children(List.of(child))
                .build();
        final String rangeJson = "{\"start\":{\"line\":0,\"character\":0},"
                + "\"end\":{\"line\":0,\"character\":0}}";
        final String childJson = "{\"name\":\"child\",\"kind\":5,\"range\":" + rangeJson
                + ",\"selectionRange\":" + rangeJson + '}';
        final String json = "{\"name\":\"root\",\"detail\":\"detail\",\"kind\":5,\"tags\":[1],"
                + "\"range\":" + rangeJson + ",\"selectionRange\":" + rangeJson
                + ",\"children\":[" + childJson + "]}";
        assertAll(
                () -> assertThat(Json.write(LspDocumentSymbol.CODEC.encode(value))).isEqualTo(json),
                () -> assertThat(LspDocumentSymbol.CODEC.decode(Json.parse(json))).isEqualTo(value),
                () -> assertThat(Json.write(LspDocumentSymbol.CODEC.encode(child))).isEqualTo(childJson),
                () -> assertThat(value.toString())
                        .isEqualTo("LspDocumentSymbol[name=\"root\", kind=5, children=1]"));
    }

    @Test
    @DisplayName("document symbol builder validates, copies, and is single-use")
    @SuppressWarnings("NullArgumentForNonNullParameter")
    void validatesBuilder() {
        final List<LspDocumentSymbol> children = new ArrayList<>();
        children.add(symbol("child", List.of()));
        final LspDocumentSymbol.Builder builder = LspDocumentSymbol.builder("root", 5, range(), range())
                .children(children);
        final LspDocumentSymbol value = builder.build();
        children.clear();

        assertAll(
                () -> assertThat(value.children()).hasSize(1),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> LspDocumentSymbol.builder(null, 5, range(), range()))
                        .withMessage("name"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> LspDocumentSymbol.builder("x", 5, null, range()))
                        .withMessage("range"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> LspDocumentSymbol.builder("x", 5, range(), null))
                        .withMessage("selectionRange"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> LspDocumentSymbol.builder("x", 5, range(), range()).tags(null))
                        .withMessage("tags"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> LspDocumentSymbol.builder("x", 5, range(), range()).children(null))
                        .withMessage("children"),
                () -> assertThatThrownBy(() -> value.children().add(symbol("x", List.of())))
                        .isInstanceOf(UnsupportedOperationException.class),
                () -> assertThatIllegalStateException().isThrownBy(builder::build)
                        .withMessage("builder already used"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> LspDocumentSymbol.builder("x", 0, range(), range()))
                        .withMessage("kind must be in [1, 26]: 0"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> LspDocumentSymbol.builder("x", 27, range(), range()))
                        .withMessage("kind must be in [1, 26]: 27"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> LspDocumentSymbol.builder("x", 1, range(), range())
                                .tags(List.of(2)))
                        .withMessage("tag must be in [1, 1]: 2"));
    }

    @Test
    @DisplayName("document symbol decode failures retain nested child paths")
    void preservesNestedFailurePath() {
        final String rangeJson = "{\"start\":{\"line\":0,\"character\":0},"
                + "\"end\":{\"line\":0,\"character\":0}}";
        final String invalid = "{\"name\":\"root\",\"kind\":5,\"range\":" + rangeJson
                + ",\"selectionRange\":" + rangeJson + ",\"children\":[{\"name\":\"middle\","
                + "\"kind\":5,\"range\":" + rangeJson + ",\"selectionRange\":" + rangeJson
                + ",\"children\":[{\"name\":\"bad\",\"kind\":0,\"range\":" + rangeJson
                + ",\"selectionRange\":" + rangeJson + "}]}]}";
        assertAll(
                () -> assertThatThrownBy(() -> LspDocumentSymbol.CODEC.decode(Json.parse(invalid)))
                        .hasMessage("expected a SymbolKind in [1, 26], found 0 at /children/0/children/0/kind"),
                () -> assertThatThrownBy(() -> LspDocumentSymbol.CODEC.decode(Json.parse(
                                "{\"name\":\"x\",\"kind\":5,\"tags\":[2],\"range\":" + rangeJson
                                        + ",\"selectionRange\":" + rangeJson + '}')))
                        .hasMessage("expected a SymbolTag in [1, 1], found 2 at /tags/0"));
    }

    @Test
    @DisplayName("document symbol decode failures retain each distinct child index")
    void preservesDistinctNestedChildIndices() {
        final String rangeJson = "{\"start\":{\"line\":0,\"character\":0},"
                + "\"end\":{\"line\":0,\"character\":0}}";
        final String leaf = "{\"name\":\"leaf\",\"kind\":5,\"range\":" + rangeJson
                + ",\"selectionRange\":" + rangeJson + '}';
        final String missingName = "{\"kind\":5,\"range\":" + rangeJson
                + ",\"selectionRange\":" + rangeJson + '}';
        final String middle = "{\"name\":\"middle\",\"kind\":5,\"range\":" + rangeJson
                + ",\"selectionRange\":" + rangeJson + ",\"children\":["
                + leaf + ',' + leaf + ',' + missingName + "]}";
        final String invalid = "{\"name\":\"root\",\"kind\":5,\"range\":" + rangeJson
                + ",\"selectionRange\":" + rangeJson + ",\"children\":[" + leaf + ',' + middle + "]}";

        assertThatThrownBy(() -> LspDocumentSymbol.CODEC.decode(Json.parse(invalid)))
                .hasMessage("missing required member at /children/1/children/2/name");
    }

    @Test
    @Timeout(value = 60, unit = TimeUnit.SECONDS)
    @DisplayName("one-hundred-thousand-deep symbol trees stay iterative on a small stack")
    void handlesDeepTreesOnSmallStack() throws Throwable {
        runOnSmallStack("lsp-document-symbol-deep", () -> {
            LspDocumentSymbol left = symbol("leaf", List.of());
            LspDocumentSymbol right = symbol("leaf", List.of());
            for (int depth = 1; depth < 100_000; depth++) {
                left = symbol("node", List.of(left));
                right = symbol("node", List.of(right));
            }
            assertValueOperations(left, right, 1);
        });
    }

    @Test
    @Timeout(value = 60, unit = TimeUnit.SECONDS)
    @DisplayName("one-hundred-thousand-child symbol trees stay iterative on a small stack")
    void handlesWideTreesOnSmallStack() throws Throwable {
        runOnSmallStack("lsp-document-symbol-wide", () -> {
            final LspDocumentSymbol leftChild = symbol("leaf", List.of());
            final LspDocumentSymbol rightChild = symbol("leaf", List.of());
            final List<LspDocumentSymbol> leftChildren = new ArrayList<>(100_000);
            final List<LspDocumentSymbol> rightChildren = new ArrayList<>(100_000);
            for (int index = 0; index < 100_000; index++) {
                leftChildren.add(leftChild);
                rightChildren.add(rightChild);
            }
            assertValueOperations(
                    symbol("root", leftChildren), symbol("root", rightChildren), 100_000);
        });
    }

    /**
     * Runs complete value and codec operations on two equal trees.
     *
     * @param left left tree
     * @param right independently built equal tree
     * @param immediateChildren expected root child count
     */
    private static void assertValueOperations(
            @org.jetbrains.annotations.NotNull final LspDocumentSymbol left,
            @org.jetbrains.annotations.NotNull final LspDocumentSymbol right,
            final int immediateChildren) {
        if (!left.equals(right) || left.hashCode() != right.hashCode()
                || !left.toString().contains("children=" + immediateChildren)) {
            throw new AssertionError("document symbol value operations disagreed");
        }
        final JsonValue encoded = LspDocumentSymbol.CODEC.encode(left);
        final LspDocumentSymbol decoded = LspDocumentSymbol.CODEC.decode(encoded);
        if (!decoded.equals(left)) {
            throw new AssertionError("document symbol codec did not round-trip");
        }
    }

    /**
     * Runs work on a bounded small-stack daemon and propagates its failure.
     *
     * @param name thread name
     * @param work bounded work
     * @throws Throwable if work fails or does not complete in time
     */
    private static void runOnSmallStack(
            @org.jetbrains.annotations.NotNull final String name,
            @org.jetbrains.annotations.NotNull final Runnable work) throws Throwable {
        final AtomicReference<Throwable> failure = new AtomicReference<>();
        final Thread thread = new Thread(null, () -> {
            try {
                work.run();
            } catch (final Throwable throwable) {
                failure.set(throwable);
            }
        }, name, 256 * 1024);
        thread.setDaemon(true);
        thread.start();
        thread.join(60_000L);

        assertThat(thread.isAlive()).as(name + " completed").isFalse();
        if (failure.get() != null) {
            throw failure.get();
        }
    }

    /**
     * Creates one symbol with selected children.
     *
     * @param name symbol name
     * @param children child symbols
     * @return symbol
     */
    @org.jetbrains.annotations.NotNull
    private static LspDocumentSymbol symbol(
            @org.jetbrains.annotations.NotNull final String name,
            @org.jetbrains.annotations.NotNull final List<LspDocumentSymbol> children) {
        return LspDocumentSymbol.builder(name, 5, range(), range()).children(children).build();
    }

    /**
     * Returns a zero-width range.
     *
     * @return range
     */
    @org.jetbrains.annotations.NotNull
    private static LspRange range() {
        return new LspRange(new LspPosition(0, 0), new LspPosition(0, 0));
    }
}
