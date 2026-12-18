final Syntax<String> number = Combinators.custom(
        KindSet.of(kind(TK.NUMBER)), parser -> {
            final String value = parser.currentText();
            parser.bump();
            return value;
        });
return Grammar.of(VOCABULARY, number).parse(tokens("42")).valueOrThrow();
