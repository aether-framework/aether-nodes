final String text = "port = 80\n# tail\n";
final SyntaxTree tree = Objects.requireNonNull(LineConfigLanguage.parse("app.cfg", text).value());
final KindSet commentKinds = KindSet.copyOf(tree.root().kind().registry().kinds().stream()
        .filter(SyntaxKind::isComment)
        .toList());
final CommentRule keepTailInside = context ->
        context.following() == null && context.lineBreakBefore()
                ? CommentDecision.dangling(context.enclosing()) : null;
final CommentMap comments = CommentMap.build(tree.root(), commentKinds, keepTailInside);
return comments.all().stream()
        .map(comment -> comment.placement() + " " + comment.owner().kind().name())
        .collect(Collectors.joining("\n"));
