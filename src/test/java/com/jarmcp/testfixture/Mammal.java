package com.jarmcp.testfixture;

public abstract class Mammal implements Animal {
    protected String name;

    public Mammal(String name) {
        this.name = name;
    }

    public String getName() {
        return name;
    }

    @Override
    public int legs() {
        return 4;
    }
}
