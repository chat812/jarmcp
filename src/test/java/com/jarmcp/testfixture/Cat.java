package com.jarmcp.testfixture;

public class Cat extends Mammal {
    private static int catCount = 0;

    public Cat(String name) {
        super(name);
        catCount++;
    }

    @Override
    public String speak() {
        return "Meow";
    }

    public static int getCatCount() {
        return catCount;
    }
}
