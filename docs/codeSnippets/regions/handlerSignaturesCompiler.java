@NotNull
private static final SignatureCompiler COMPILER = SignatureCompiler.builder()
        .imports(Imports.builder().onDemand("java.util").onDemand("java.nio").build())
        .oracle(ClassOracle.caching(ClassOracle.classLoader(
                Objects.requireNonNull(HandlerSignatures.class.getClassLoader(), "class loader")), 4_096))
        .unknownClasses(UnknownClassPolicy.ERROR)
        .build();
