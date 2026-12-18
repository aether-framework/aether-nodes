final JsonNumber identifier = (JsonNumber) Json.parse("9007199254740993");
return identifier.lexeme() + " / " + identifier.doubleValue();
