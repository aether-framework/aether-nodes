@NotNull
private static final SyntaxRef<TypeRef> TYPE = Combinators.ref("type");

@NotNull
private static final Syntax<String> IDENT = Combinators.text(SigKind.KINDS.kind(SigKind.IDENT));

static {
    final Syntax<String> qualified = IDENT.then(token(SigKind.DOT).then(IDENT).many(),
            (@NotNull final String head, @NotNull final List<String> tail) -> {
                final StringBuilder name = new StringBuilder(head);
                for (final String part : tail) {
                    name.append('.').append(part);
                }
                return name.toString();
            });
    final Syntax<List<TypeRef>> generic = TYPE.separatedBy(token(SigKind.COMMA))
            .between(token(SigKind.LT), token(SigKind.GT));
    final OptionalSyntax<List<Token>> dimensions = token(SigKind.L_BRACKET)
            .followedBy(token(SigKind.R_BRACKET))
            .many();
    TYPE.set(qualified.then(generic.orElse(List.of()),
                    (@NotNull final String name, @NotNull final List<TypeRef> arguments) ->
                            new TypeRef(name, arguments, 0))
            .then(dimensions,
                    (@NotNull final TypeRef type, @NotNull final List<Token> brackets) ->
                            new TypeRef(type.name(), type.arguments(), brackets.size())));
}
