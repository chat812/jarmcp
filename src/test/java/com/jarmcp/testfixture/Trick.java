package com.jarmcp.testfixture;

public enum Trick {
    SIT, SHAKE, ROLLOVER;

    public String display() {
        return name().toLowerCase();
    }
}
