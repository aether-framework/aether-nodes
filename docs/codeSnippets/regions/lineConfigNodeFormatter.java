final LineKind kind = LineKind.KINDS.require(node.kind());
return switch (kind) {
    case FILE -> {
        final List<SyntaxNode> children = node.children();
        if (children.stream().anyMatch(child -> child.kind().isError())) {
            yield context.verbatim(node);
        }
        final ArrayList<Doc> parts = new ArrayList<>();
        for (int index = 0; index < children.size(); index++) {
            final SyntaxNode child = children.get(index);
            if (index > 0) {
                parts.add(context.separatorBefore(child));
            }
            parts.add(context.doc(child));
        }
        if (!context.comments().dangling(node).isEmpty()) {
            if (!parts.isEmpty()) {
                parts.add(Docs.hardLine());
            }
            parts.add(context.danglingComments(node));
        }
        if (parts.isEmpty()) {
            yield Docs.empty();
        }
        parts.add(Docs.hardLine());
        yield Docs.concat(parts);
    }
    case SECTION -> {
        final List<SyntaxNode> children = node.children();
        if (children.isEmpty()) {
            yield context.verbatim(node);
        }
        final ArrayList<Doc> parts = new ArrayList<>();
        parts.add(context.doc(children.getFirst()));
        for (int index = 1; index < children.size(); index++) {
            final SyntaxNode child = children.get(index);
            parts.add(context.separatorBefore(child));
            parts.add(context.doc(child));
        }
        yield Docs.concat(parts);
    }
    case HEADER -> {
        final Doc dangling = context.comments().dangling(node).isEmpty()
                ? Docs.empty() : Docs.concat(Docs.text(" "), context.danglingComments(node), Docs.hardLine());
        yield Docs.concat(
                context.token(node, LineKind.KINDS.kind(LineKind.L_BRACKET)),
                context.token(node, LineKind.KINDS.kind(LineKind.KEY)),
                dangling,
                context.token(node, LineKind.KINDS.kind(LineKind.R_BRACKET)));
    }
    case ENTRY -> {
        if (node.token(LineKind.KINDS.kind(LineKind.EQ)) == null) {
            yield context.verbatim(node);
        }
        final SyntaxNode valueNode = node.child(LineKind.KINDS.kind(LineKind.VALUE));
        if (valueNode != null && !context.comments().leading(valueNode).isEmpty()) {
            yield context.verbatim(node);
        }
        final Doc value = valueNode == null || valueNode.text().isEmpty()
                ? Docs.empty() : Docs.concat(Docs.text(" "), context.doc(valueNode));
        yield Docs.concat(
                context.token(node, LineKind.KINDS.kind(LineKind.KEY)),
                Docs.text(" "),
                context.token(node, LineKind.KINDS.kind(LineKind.EQ)),
                value);
    }
    case VALUE -> context.verbatim(node);
    case INTERPOLATION, BINARY, PREFIX, LITERAL, PAREN -> Docs.empty();
    default -> context.verbatim(node);
};
