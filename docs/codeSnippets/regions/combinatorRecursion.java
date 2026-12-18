final SyntaxRef<String> type = Combinators.ref("type");
final Syntax<String> arguments = LT.then(type.separatedBy(COMMA),
        (ignored, values) -> "<" + String.join(",", values) + ">").followedBy(GT);
type.set(IDENT.then(arguments.optional(),
        (name, suffix) -> name + (suffix == null ? "" : suffix)));
return Grammar.of(VOCABULARY, type);
