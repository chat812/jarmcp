package com.jarmcp.testfixture;

public class Parrot implements Animal {
    private String phrase;

    public Parrot(String phrase) {
        this.phrase = phrase;
    }

    @Override
    public String speak() {
        return phrase;
    }

    @Override
    public int legs() {
        return 2;
    }
}
