return Parsing.parse(SigKind.tokenize(Objects.requireNonNull(text, "text")), SigParser::new, SigParser::method);
