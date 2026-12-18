final NumberShape shape = NumberShape.decimalInteger()
        .withSeparator('_')
        .withRadixPrefixes()
        .withSuffixes("L", "u8");
return shape.toString();
