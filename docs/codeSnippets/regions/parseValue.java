final ParseResult<Integer> result = Parsing.parse(
        tokens, parser -> parser, parser -> {
            while (!parser.atEof()) {
                parser.bump();
            }
            return parser.position();
        });
return result.valueOrThrow();
