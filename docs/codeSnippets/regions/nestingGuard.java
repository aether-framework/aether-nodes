final ParseResult<String> result = Parsing.parse(
        tokens, options, Diagnostics.create(), parser -> parser, parser -> {
            try (NestingScope outer = parser.nest()) {
                parser.bump();
                try (NestingScope nested = parser.nest()) {
                    if (!nested.overflowed()) {
                        parser.bump();
                    }
                }
            }
            while (!parser.atEof()) {
                parser.bump();
            }
            return "done";
        });
return result.status();
