final SourceMap map = SourceMap.create();
final SourceUnit unit = map.addRoot(SourceText.of("Example.java", "@Sig(\"List<String> value\")"));
final SignatureInput input = SignatureInput.of(map, unit, 6, 24);
final SignatureCompiler compiler = SignatureCompiler.builder()
        .imports(Imports.builder().onDemand("java.util").build())
        .build();
final SignatureResult<CompiledType> result = compiler.field(input, SignatureContext.none());
// result.valueOrThrow().descriptor() -> Ljava/util/List;
