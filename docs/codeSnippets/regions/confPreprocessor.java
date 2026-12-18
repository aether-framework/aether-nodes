@NotNull
public static final TextPreprocessor PREPROCESSOR = TextPreprocessor.builder()
        .directives(TextDirectiveSyntax.lineStart("@"))
        .directive("define", TextDirectives.define())
        .directive("include", TextDirectives.include())
        .conditionals(
                ConditionalKeywords.of("if", "elif", "else", "endif"),
                ConditionEvaluators.definedAndBooleans())
        .substitution(SubstitutionSyntax.delimited("${", "}").withEscape("$${"))
        .build();
