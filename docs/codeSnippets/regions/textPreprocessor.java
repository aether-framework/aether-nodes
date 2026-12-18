final SourceMap sources = SourceMap.create();
final SourceUnit root = sources.addRoot(
        SourceText.of("main.cfg", "@define NAME world\n@include \"greeting.cfg\"\n${GREETING}, ${NAME}!\n"),
        ResourceId.parse("mem:/main.cfg"));
final Diagnostics diagnostics = Diagnostics.create();
final PreprocessRequest request = PreprocessRequest.of(root, diagnostics)
        .withResolver(ResourceResolvers.inMemory(Map.of(
                "/greeting.cfg", "@define GREETING Hello\n")));
final TextPreprocessor processor = TextPreprocessor.builder()
        .directives(TextDirectiveSyntax.lineStart("@"))
        .directive("define", TextDirectives.define())
        .directive("include", TextDirectives.include())
        .substitution(SubstitutionSyntax.delimited("${", "}"))
        .build();
final TextPreprocessResult result = processor.run(request);
return result.text().asString();
