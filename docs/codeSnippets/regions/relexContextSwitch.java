final ParseResult<Void> result = Parsing.parseTree(
        tokens, kind(RecoveryKind.ROOT), options, Diagnostics.create(),
        parser -> parser, parser -> {
            parser.expect(kind(RecoveryKind.IDENT));
            parser.relexFrom(BASE_MODES, CONTEXTUAL_LEXER);
            while (!parser.atEof()) {
                parser.bump();
            }
        });
return Objects.requireNonNull(result.events()).dump();
