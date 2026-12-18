final String text = "# port\nport = 80\n";
final SyntaxTree tree = Objects.requireNonNull(LineConfigLanguage.parse("app.cfg", text).value());
final KindSet commentKinds = KindSet.copyOf(tree.root().kind().registry().kinds().stream()
        .filter(SyntaxKind::isComment)
        .toList());
final CommentMap comments = CommentMap.build(tree.root(), commentKinds, CommentRule.defaults());
return comments.verifyEmitted(Docs.text("port = 80")).stream()
        .map(problem -> problem.code().id() + " " + problem.message())
        .collect(Collectors.joining("\n"));
