final GreenBuilder builder = GreenBuilder.create();
builder.startNode(BINARY);
builder.token(NUMBER, "1");
builder.token(
        PLUS,
        "+",
        List.of(new GreenTrivia(WHITESPACE, " ")),
        List.of(new GreenTrivia(WHITESPACE, " ")));
builder.token(NUMBER, "2");
builder.finishNode();
final GreenNode root = builder.finish();
final List<Object> result = List.of(root.text(), root.childCount());
// ["1 + 2", 3]
return result;
