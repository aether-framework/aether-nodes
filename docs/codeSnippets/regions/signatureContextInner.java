final SignatureContext context = SignatureContext.builder()
        .declaringClass(ClassDesc.ofDescriptor("Lcom/example/E$Inner;"))
        .classTypeParameters("<V>", "<K>")
        .constructorShape(ConstructorShape.INNER)
        .outerClass(ClassDesc.ofDescriptor("Lcom/example/E;"))
        .build();
final String descriptor = SignatureCompiler.defaults()
        .constructor(SignatureInput.of("Inner(int value)"), context)
        .valueOrThrow().descriptor();
// descriptor -> (Lcom/example/E;I)V
