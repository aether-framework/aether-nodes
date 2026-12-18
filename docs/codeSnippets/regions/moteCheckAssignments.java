private static void checkAssignments(@NotNull final SyntaxTree tree,
                                     @NotNull final Diagnostics diagnostics) {
    for (final SyntaxNode node : tree.root().descendants()) {
        final MoteSyntax.Assign assignment = MoteSyntax.Assign.TYPE.cast(node);
        if (assignment == null) {
            continue;
        }
        final MoteSyntax.Expr target = assignment.target();
        if (target != null && !(target instanceof MoteSyntax.Name)) {
            diagnostics.error(MoteCodes.INVALID_ASSIGNMENT_TARGET, target.syntax().span());
        }
    }
}
