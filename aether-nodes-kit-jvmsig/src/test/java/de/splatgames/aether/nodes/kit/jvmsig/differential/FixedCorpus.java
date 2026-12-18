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

package de.splatgames.aether.nodes.kit.jvmsig.differential;

import org.jetbrains.annotations.NotNull;

import java.util.List;

/**
 * Supplies fixed javac declarations covering erasure, bounds, arrays, throws, and implicit outer qualification.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class FixedCorpus {

    /**
     * Prevents instantiation of the fixed fixture container.
     */
    private FixedCorpus() {
        throw new AssertionError("no instances");
    }

    /**
     * Returns the complete compilable fixture source.
     *
     * @return one Java source unit in package {@code fixed}
     */
    @NotNull
    static String source() {
        return """
                package fixed;

                import java.io.IOException;
                import java.util.AbstractList;
                import java.util.Collection;
                import java.util.List;
                import java.util.Map;
                import java.util.RandomAccess;

                abstract class Cases<K> {
                    abstract void c1(String s, int[] a);
                    abstract <T extends Comparable<? super T>> void c2(
                            List<T> list, Map.Entry<K, T> e, String... rest) throws IOException;
                    abstract <X extends Number & Runnable> X c3(X[] xs, int[][] m);
                    abstract <T> T c4(T t);
                    abstract <T extends Object & Comparable<T>> T c5(Collection<? extends T> c);
                    abstract <T extends Comparable<T> & java.io.Serializable> T c6(T t);
                    abstract <X extends Exception> void c7() throws X;
                    abstract <T> void c8(T t) throws IOException;
                    abstract List<?>[] c9(Map<? extends K, ? super List<String>> m);
                    Map.Entry<String, Integer>[][] c11;
                    abstract void c21(int[]... a);
                    abstract Map<String, List<Integer>> c26();
                    abstract <String> String c37(String s);
                    abstract <T extends U, U extends Number> T tvchain(U u);
                    abstract <T, X extends Exception> void h(T t) throws IOException, X;
                    abstract void rcv(Cases<K> this, int x);
                    abstract int cstyle(int a[])[];
                    abstract <T extends K> T classBound();
                    abstract <T extends List<T>> T selfList();
                    abstract <T extends Cloneable> void ifaceOnly(T t);
                }

                abstract class Outer<A> {
                    class In {}
                    class In2<B> {}
                    static class Nest {}
                    static class GNest<C> {}
                    abstract In make();
                    abstract In2<String> make2();
                    abstract In2 rawIn2();
                    abstract Nest nest();
                    abstract GNest<String> gnest();
                    abstract Outer.In qualifiedRaw();
                    abstract Outer<A>.In qualified();
                    In fieldIn;

                    abstract class Mid<B> {
                        class Leaf {}
                        abstract Mid rawSelf();
                        abstract Leaf leaf();
                    }

                    abstract class Deep {
                        class Deeper {}
                        Deep(In x) {}
                        abstract Deeper d();
                        abstract In in();
                    }
                }

                abstract class Plain {
                    class PIn {}
                    abstract PIn make();
                }

                abstract class Shadow<T> {
                    static class T {}
                    static class T2 {}
                    abstract T f();
                    abstract <T2> T2 g();
                    abstract class In<U> { abstract T h(); }
                }

                abstract class HBase<X> {}

                abstract class HOuter<A> {
                    abstract class In extends HBase<A> implements Comparable<In> {
                        @Override public int compareTo(In other) { return 0; }
                        abstract In self();
                    }
                    abstract class G<B> extends HBase<B> implements Comparable<G<B>> {
                        @Override public int compareTo(G<B> other) { return 0; }
                        abstract G<B> self();
                        abstract G raw();
                    }
                    static class S extends HBase<S> {}
                    interface I extends Comparable<I> {}
                    abstract class Deep {
                        abstract Deep self();
                        class Deeper extends HBase<Deep> {}
                    }
                    static class St { St self() { return null; } }
                }

                class HNest<T> { class M {} }

                class HUsesNest extends HNest<String> {
                    class N extends HNest<String>.M {}
                    class Q extends HNest<?>.M {}
                }

                abstract class HTop<T extends Comparable<? super T>>
                        extends AbstractList<T> implements RandomAccess, Comparable<HTop<T>> {
                    @Override public T get(int index) { return null; }
                    @Override public int size() { return 0; }
                    @Override public int compareTo(HTop<T> other) { return 0; }
                }

                interface HIfaceTop<K, V extends K> extends Map<K, V>, java.io.Serializable {}

                abstract class HRaw extends HBase implements Runnable {}

                interface HMark<T> {}

                abstract class HArrSup implements HMark<int[]>, Comparable<List<? extends Number>[]> {}

                class HZ<HZ> extends java.util.ArrayList<HZ> {}

                abstract class HZ2<T> implements Comparable<HZ2<T>> {}
                """;
    }

    /**
     * Returns source fragments paired with their declaring class and enclosing formal levels.
     *
     * @return fixed cases in source declaration order
     */
    @NotNull
    static List<Case> cases() {
        final List<String> casesLevel = List.of("<K>");
        final List<String> outerLevel = List.of("<A>");
        return List.of(
                method("fixed.Cases", "c1", "void c1(String s, int[] a)", casesLevel),
                method("fixed.Cases", "c2", "<T extends Comparable<? super T>> void c2(List<T> list, "
                        + "Map.Entry<K, T> e, String... rest) throws IOException", casesLevel),
                method("fixed.Cases", "c3", "<X extends Number & Runnable> X c3(X[] xs, int[][] m)", casesLevel),
                method("fixed.Cases", "c4", "<T> T c4(T t)", casesLevel),
                method("fixed.Cases", "c5", "<T extends Object & Comparable<T>> T c5(Collection<? extends T> c)",
                        casesLevel),
                method("fixed.Cases", "c6", "<T extends Comparable<T> & java.io.Serializable> T c6(T t)",
                        casesLevel),
                method("fixed.Cases", "c7", "<X extends Exception> void c7() throws X", casesLevel),
                method("fixed.Cases", "c8", "<T> void c8(T t) throws IOException", casesLevel),
                method("fixed.Cases", "c9", "List<?>[] c9(Map<? extends K, ? super List<String>> m)", casesLevel),
                field("fixed.Cases", "c11", "Map.Entry<String, Integer>[][] c11", casesLevel),
                method("fixed.Cases", "c21", "void c21(int[]... a)", casesLevel),
                method("fixed.Cases", "c26", "Map<String, List<Integer>> c26()", casesLevel),
                method("fixed.Cases", "c37", "<String> String c37(String s)", casesLevel),
                method("fixed.Cases", "tvchain", "<T extends U, U extends Number> T tvchain(U u)", casesLevel),
                method("fixed.Cases", "h", "<T, X extends Exception> void h(T t) throws IOException, X", casesLevel),
                method("fixed.Cases", "rcv", "void rcv(Cases<K> this, int x)", casesLevel),
                method("fixed.Cases", "cstyle", "int cstyle(int a[])[]", casesLevel),
                method("fixed.Cases", "classBound", "<T extends K> T classBound()", casesLevel),
                method("fixed.Cases", "selfList", "<T extends List<T>> T selfList()", casesLevel),
                method("fixed.Cases", "ifaceOnly", "<T extends Cloneable> void ifaceOnly(T t)", casesLevel),
                method("fixed.Outer", "make", "In make()", outerLevel),
                method("fixed.Outer", "make2", "In2<String> make2()", outerLevel),
                method("fixed.Outer", "rawIn2", "In2 rawIn2()", outerLevel),
                method("fixed.Outer", "nest", "Nest nest()", outerLevel),
                method("fixed.Outer", "gnest", "GNest<String> gnest()", outerLevel),
                method("fixed.Outer", "qualifiedRaw", "Outer.In qualifiedRaw()", outerLevel),
                method("fixed.Outer", "qualified", "Outer<A>.In qualified()", outerLevel),
                field("fixed.Outer", "fieldIn", "In fieldIn", outerLevel),
                method("fixed.Outer$Mid", "rawSelf", "Mid rawSelf()", List.of("<B>", "<A>")),
                method("fixed.Outer$Mid", "leaf", "Leaf leaf()", List.of("<B>", "<A>")),
                constructor("fixed.Outer$Deep", "Deep(In x)", List.of("", "<A>")),
                method("fixed.Outer$Deep", "d", "Deeper d()", List.of("", "<A>")),
                method("fixed.Outer$Deep", "in", "In in()", List.of("", "<A>")),
                method("fixed.Plain", "make", "PIn make()", List.of("")),
                method("fixed.Shadow", "f", "T f()", List.of("<T>")),
                method("fixed.Shadow", "g", "<T2> T2 g()", List.of("<T>")),
                method("fixed.Shadow$In", "h", "T h()", List.of("<U>", "<T>")),
                header("fixed.HBase", "abstract class HBase<X>", List.of()),
                header("fixed.HOuter", "abstract class HOuter<A>", List.of()),
                header("fixed.HOuter$In",
                        "abstract class In extends HBase<A> implements Comparable<In>", List.of("", "<A>")),
                method("fixed.HOuter$In", "self", "In self()", List.of("", "<A>")),
                header("fixed.HOuter$G",
                        "abstract class G<B> extends HBase<B> implements Comparable<G<B>>",
                        List.of("<B>", "<A>")),
                method("fixed.HOuter$G", "self", "G<B> self()", List.of("<B>", "<A>")),
                method("fixed.HOuter$G", "raw", "G raw()", List.of("<B>", "<A>")),
                header("fixed.HOuter$S", "static class S extends HBase<S>", List.of("", "<A>")),
                header("fixed.HOuter$I", "interface I extends Comparable<I>", List.of("", "<A>")),
                header("fixed.HOuter$Deep", "abstract class Deep", List.of("", "<A>")),
                method("fixed.HOuter$Deep", "self", "Deep self()", List.of("", "<A>")),
                header("fixed.HOuter$Deep$Deeper", "class Deeper extends HBase<Deep>",
                        List.of("", "", "<A>")),
                header("fixed.HOuter$St", "static class St", List.of("", "<A>")),
                method("fixed.HOuter$St", "self", "St self()", List.of("", "<A>")),
                header("fixed.HNest", "class HNest<T>", List.of()),
                header("fixed.HNest$M", "class M", List.of("", "<T>")),
                header("fixed.HUsesNest", "class HUsesNest extends HNest<String>", List.of()),
                header("fixed.HUsesNest$N", "class N extends HNest<String>.M", List.of("", "")),
                header("fixed.HUsesNest$Q", "class Q extends HNest<?>.M", List.of("", "")),
                header("fixed.HTop", "abstract class HTop<T extends Comparable<? super T>> "
                        + "extends AbstractList<T> implements RandomAccess, Comparable<HTop<T>>", List.of()),
                header("fixed.HIfaceTop",
                        "interface HIfaceTop<K, V extends K> extends Map<K, V>, java.io.Serializable", List.of()),
                header("fixed.HRaw", "abstract class HRaw extends HBase implements Runnable", List.of()),
                header("fixed.HMark", "interface HMark<T>", List.of()),
                header("fixed.HArrSup",
                        "abstract class HArrSup implements HMark<int[]>, Comparable<List<? extends Number>[]>",
                        List.of()),
                header("fixed.HZ", "class HZ<HZ> extends java.util.ArrayList<HZ>", List.of()),
                header("fixed.HZ2", "abstract class HZ2<T> implements Comparable<HZ2<T>>", List.of()));
    }

    /**
     * Creates one method case.
     *
     * @param binaryName owner binary name
     * @param memberName method name
     * @param signature compiler input
     * @param levels declaring-to-enclosing formal levels
     * @return method case
     */
    @NotNull
    private static Case method(@NotNull final String binaryName,
            @NotNull final String memberName,
            @NotNull final String signature,
            @NotNull final List<String> levels) {
        return new Case(Entry.METHOD, binaryName, memberName, signature, levels);
    }

    /**
     * Creates one field case.
     *
     * @param binaryName owner binary name
     * @param memberName field name
     * @param signature compiler input
     * @param levels declaring-to-enclosing formal levels
     * @return field case
     */
    @NotNull
    private static Case field(@NotNull final String binaryName,
            @NotNull final String memberName,
            @NotNull final String signature,
            @NotNull final List<String> levels) {
        return new Case(Entry.FIELD, binaryName, memberName, signature, levels);
    }

    /**
     * Creates one constructor case.
     *
     * @param binaryName owner binary name
     * @param signature compiler input
     * @param levels declaring-to-enclosing formal levels
     * @return constructor case
     */
    @NotNull
    private static Case constructor(@NotNull final String binaryName,
            @NotNull final String signature,
            @NotNull final List<String> levels) {
        return new Case(Entry.CONSTRUCTOR, binaryName, "<init>", signature, levels);
    }

    /**
     * Creates one class-header case.
     *
     * @param binaryName declared binary name
     * @param signature compiler input
     * @param levels declaring-to-enclosing formal levels
     * @return class-header case
     */
    @NotNull
    private static Case header(@NotNull final String binaryName,
            @NotNull final String signature,
            @NotNull final List<String> levels) {
        final int separator = binaryName.lastIndexOf('$');
        final int packageSeparator = binaryName.lastIndexOf('.');
        final int nameStart = Math.max(separator, packageSeparator) + 1;
        return new Case(Entry.CLASS_HEADER, binaryName, binaryName.substring(nameStart), signature, levels);
    }

    /**
     * Identifies the compiler entry for a fixed case.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    enum Entry {

        /**
         * Method declaration.
         */
        METHOD,

        /**
         * Constructor declaration.
         */
        CONSTRUCTOR,

        /**
         * Field declaration.
         */
        FIELD,

        /**
         * Class or interface header.
         */
        CLASS_HEADER
    }

    /**
     * Describes one fixed differential declaration.
     *
     * @param entry compiler entry
     * @param binaryName declaring binary name
     * @param memberName JVM member name
     * @param signature compiler input
     * @param levels declaring-to-enclosing formal levels
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Case(@NotNull Entry entry,
            @NotNull String binaryName,
            @NotNull String memberName,
            @NotNull String signature,
            @NotNull List<String> levels) {

        /**
         * Copies the enclosing-level list.
         */
        @SuppressWarnings("RequireJavadocComplete")
        Case {
            levels = List.copyOf(levels);
        }
    }
}
