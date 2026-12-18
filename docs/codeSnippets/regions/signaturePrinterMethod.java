final SignatureCompiler compiler = SignatureCompiler.builder()
        .imports(Imports.builder().onDemand("java.util").build())
        .build();
final CompiledMethod sort = compiler.method(
        "<T extends Comparable<? super T>> void sort(List<T> list)")
        .valueOrThrow();
final String text = SignaturePrinter.method(
        sort.model(), SignaturePrintOptions.defaults().withImports(compiler.imports()));
// text -> <T extends Comparable<? super T>> void sort(List<T> list)
