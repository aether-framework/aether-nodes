case HEADER -> {
    if (node.token(ConfKind.KINDS.kind(ConfKind.KEY)) == null
            || node.token(ConfKind.KINDS.kind(ConfKind.R_BRACKET)) == null
            || !context.comments().dangling(node).isEmpty()) {
        yield context.verbatim(node);
    }
    yield Docs.concat(
            context.token(node, ConfKind.KINDS.kind(ConfKind.L_BRACKET)),
            context.token(node, ConfKind.KINDS.kind(ConfKind.KEY)),
            context.token(node, ConfKind.KINDS.kind(ConfKind.R_BRACKET)));
}
case ENTRY -> {
    if (node.token(ConfKind.KINDS.kind(ConfKind.EQ)) == null
            || !context.comments().dangling(node).isEmpty()) {
        yield context.verbatim(node);
    }
    final Doc value = node.token(ConfKind.KINDS.kind(ConfKind.VALUE_TEXT)) == null
            ? Docs.empty()
            : Docs.concat(
                    Docs.text(" "),
                    context.token(node, ConfKind.KINDS.kind(ConfKind.VALUE_TEXT)));
    yield Docs.concat(
            context.token(node, ConfKind.KINDS.kind(ConfKind.KEY)),
            Docs.text(" "),
            context.token(node, ConfKind.KINDS.kind(ConfKind.EQ)),
            value);
}
