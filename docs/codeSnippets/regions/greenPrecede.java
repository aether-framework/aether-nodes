final GreenBuilder builder = GreenBuilder.create();
final GreenBuilder.Checkpoint left = builder.checkpoint();
builder.token(NUMBER, "1");
builder.token(PLUS, "+");
builder.startNodeAt(left, BINARY);
builder.token(NUMBER, "2");
builder.finishNode();
final GreenNode root = builder.finish();
final List<Object> result = List.of(root.text(), root.childCount());
// ["1+2", 3]
return result;
