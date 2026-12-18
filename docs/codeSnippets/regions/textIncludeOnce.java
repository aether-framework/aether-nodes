final SourceMap sources = SourceMap.create();
final SourceUnit root = sources.addRoot(
        SourceText.of("main.cfg", "@include \"common.cfg\"\n@include \"common.cfg\"\n"),
        ResourceId.parse("mem:/main.cfg"));
final Diagnostics diagnostics = Diagnostics.create();
final TextPreprocessor processor = TextPreprocessor.builder()
        .directives(TextDirectiveSyntax.lineStart("@"))
        .directive("include", TextDirectives.include())
        .directive("once", TextDirectives.once())
        .build();
final TextPreprocessResult result = processor.run(PreprocessRequest.of(root, diagnostics)
        .withResolver(ResourceResolvers.inMemory(Map.of("/common.cfg", "@once\ncommon\n"))));
return result.text().asString() + result.report().includes().stream()
        .map(edge -> edge.kind().toString()).toList();
