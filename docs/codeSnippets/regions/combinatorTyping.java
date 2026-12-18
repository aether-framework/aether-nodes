final Syntax<String> qualified = IDENT.then(
        DOT.then(IDENT).many(),
        (head, tail) -> head + String.join("", tail));
return qualified;
