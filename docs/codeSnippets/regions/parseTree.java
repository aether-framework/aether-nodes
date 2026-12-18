final ParseResult<Void> result = Parsing.parseTree(
        tokens, kind(RecoveryKind.ROOT), parser -> parser, parser -> {
            while (!parser.atEof()) {
                parser.bump();
            }
        });
return Objects.requireNonNull(result.events()).dump();
