@NotNull
public static final Grammar<MethodSig> METHOD = Grammar.of(SigKind.VOCABULARY,
        TYPE.then(IDENT,
                        (@NotNull final TypeRef returnType, @NotNull final String name) ->
                                new MethodSig(returnType, name, List.of()))
                .then(TYPE.then(IDENT, Param::new)
                                .separatedBy(token(SigKind.COMMA))
                                .between(token(SigKind.L_PAREN), token(SigKind.R_PAREN)),
                        (@NotNull final MethodSig head, @NotNull final List<Param> parameters) ->
                                new MethodSig(head.returnType(), head.name(), parameters)));
