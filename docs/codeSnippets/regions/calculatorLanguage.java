@NotNull
static final Language CALC = Language.builder(
                "calc",
                Kind.KINDS,
                RuleLexer.builder(Kind.KINDS)
                        .whitespace(CharClass.PATTERN_WHITE_SPACE, Kind.WHITESPACE)
                        .number(NumberShape.decimalInteger(), Kind.NUMBER)
                        .punctuation()
                        .build())
        .build();
