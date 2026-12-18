final TextPreprocessResult expanded = PREPROCESSOR.run(PreprocessRequest.of(root, diagnostics)
        .withResolver(resolver)
        .withBudget(budget)
        .withCancellation(cancellation));
final SyntaxTree tree = ConfLanguage.LANGUAGE.parse(expanded.output(), diagnostics, cancellation);
final LayeredConfig.Builder config = LayeredConfig.builder().defineAll(SCHEMA.defaults());
