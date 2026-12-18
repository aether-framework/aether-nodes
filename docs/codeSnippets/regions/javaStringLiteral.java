        final String literal = JavaLiterals.string("Tab\there \"quoted\" \\ é
");
        final String ascii = JavaLiterals.string("é", true);
        return literal + " " + ascii;
