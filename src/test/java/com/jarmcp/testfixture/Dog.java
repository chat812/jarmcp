package com.jarmcp.testfixture;

@Label("pet")
public class Dog extends Mammal {
    @Label("state")
    private boolean trained;

    public Dog(String name, boolean trained) {
        super(name);
        this.trained = trained;
    }

    @Override
    public String speak() {
        return "Woof";
    }

    public boolean isTrained() {
        return trained;
    }

    public void doTrick() {
        if (isTrained()) {
            System.out.println(getName() + " does a trick!");
        }
    }
}
