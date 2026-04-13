package com.jarmcp.testfixture;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

public class Shelter {
    private List<Animal> animals = new ArrayList<>();
    private static final int MAX_CAPACITY = 100;
    private static final double ADOPTION_FEE = 49.99;

    public void addAnimal(Animal animal) {
        if (animals.size() >= MAX_CAPACITY) {
            throw new IllegalStateException("Shelter is full");
        }
        animals.add(animal);
    }

    @Label("action")
    public void rollCall() {
        for (Animal a : animals) {
            System.out.println(a.speak());
        }
    }

    @Label("action")
    public Dog adoptDog(String name) {
        Dog dog = new Dog(name, false);
        addAnimal(dog);
        return dog;
    }

    public Cat adoptCat(String name) {
        Cat cat = new Cat(name);
        addAnimal(cat);
        return cat;
    }

    public int getCount() {
        return animals.size();
    }

    /** Uses a lambda — will produce invokedynamic */
    public List<String> getAllSounds() {
        return animals.stream()
                .map(a -> a.speak())
                .collect(Collectors.toList());
    }

    /** Uses a method reference — will produce invokedynamic */
    public List<String> getAllSoundsRef() {
        return animals.stream()
                .map(Animal::speak)
                .collect(Collectors.toList());
    }

    /** Type cast from Animal to Dog */
    public Dog getFirstDog() {
        for (Animal a : animals) {
            if (a instanceof Dog) {
                return (Dog) a;
            }
        }
        return null;
    }

    /** Exception handling */
    public boolean tryAddAnimal(Animal animal) {
        try {
            addAnimal(animal);
            return true;
        } catch (IllegalStateException e) {
            System.err.println("Cannot add: " + e.getMessage());
            return false;
        }
    }
}
