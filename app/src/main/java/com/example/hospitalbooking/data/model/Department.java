package com.example.hospitalbooking.data.model;

/** 진료과. assets/hospitals.json의 departments 항목. */
public final class Department {
    private final String id;
    private final String name;

    public Department(String id, String name) {
        this.id = id;
        this.name = name;
    }

    public String id() {
        return id;
    }

    public String name() {
        return name;
    }
}
