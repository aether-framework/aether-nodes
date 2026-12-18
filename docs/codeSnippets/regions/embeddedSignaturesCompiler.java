Objects.requireNonNull(projectOutput, "projectOutput");
final ClassOracle oracle = ClassOracle.caching(
        ClassOracle.fromClassBytes(projectOutput).orElse(ClassOracle.platform()), 10_000);
final Imports imports = Imports.builder()
        .currentPackage("com.acme.net")
        .onDemand("java.util")
        .single("com.acme.net.codec.Frame")
        .build();
final SignatureCompiler compiler = SignatureCompiler.builder()
        .imports(imports)
        .oracle(oracle)
        .unknownClasses(UnknownClassPolicy.ERROR)
        .feature(SignatureFeature.ANNOTATIONS, FeaturePolicy.REJECT)
        .build();
return new EmbeddedSignatures(compiler);
