return hygiene == Hygiene.NONE ? SyntaxContext.ROOT : hygiene.normalize(context, namespace);
