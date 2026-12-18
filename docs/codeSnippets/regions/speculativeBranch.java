final ParseResult<Boolean> result = Parsing.parse(
        tokens, parser -> parser, parser -> {
            try (Checkpoint branch = parser.checkpoint()) {
                if (parser.at(kind(RecoveryKind.NUMBER))) {
                    parser.bump();
                    return true;
                }
                parser.rewind(branch);
            }
            return parser.expect(kind(RecoveryKind.IDENT));
        });
return result.valueOrThrow();
