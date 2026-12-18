final String text = "# port\nport = 80\n# http\n";
final SyntaxTree tree = Objects.requireNonNull(LineConfigLanguage.parse("app.cfg", text).value());
final KindSet commentKinds = KindSet.copyOf(tree.root().kind().registry().kinds().stream()
        .filter(SyntaxKind::isComment)
        .toList());
final CommentMap comments = CommentMap.build(tree.root(), commentKinds, CommentRule.defaults());
return comments.all().stream()
        .map(comment -> comment.placement() + " " + comment.owner().kind().name() + " " + comment.text())
        .collect(Collectors.joining("\n"));
