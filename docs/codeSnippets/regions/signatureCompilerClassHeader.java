final SignatureCompiler compiler = SignatureCompiler.builder()
        .imports(Imports.builder().currentPackage("com.example").build())
        .build();
final CompiledClass box = compiler.classHeader(
        SignatureInput.of("class Box<T extends Comparable<T>> implements Comparable<Box<T>>"),
        SignatureContext.none()).valueOrThrow();
// box.signatureAttribute()
// -> <T::Ljava/lang/Comparable<TT;>;>Ljava/lang/Object;Ljava/lang/Comparable<Lcom/example/Box<TT;>;>;
