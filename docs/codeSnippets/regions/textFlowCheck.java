final String comment = "safe " + Character.toString(0x202E) + "hidden";
final int controlOffset = TextChecks.findTextFlowControl(comment, 5, comment.length());
final String spelling = comment.substring(controlOffset, controlOffset + 1);
return List.of(controlOffset, spelling.codePointAt(0));
