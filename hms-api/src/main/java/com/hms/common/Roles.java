package com.hms.common;

/** Reusable @PreAuthorize expressions, so each endpoint states who may use it. */
public final class Roles {

    private Roles() {
    }

    public static final String ADMIN = "hasRole('ADMIN')";
    public static final String CLINICAL = "hasAnyRole('ADMIN','DOCTOR','NURSE')";
    public static final String DOCTOR = "hasAnyRole('ADMIN','DOCTOR')";
    public static final String FRONT_DESK = "hasAnyRole('ADMIN','DOCTOR','NURSE','RECEPTIONIST')";
    public static final String PATIENT_READ = "hasAnyRole('ADMIN','DOCTOR','NURSE','RECEPTIONIST','LAB_TECH','PHARMACIST','BILLING')";
    public static final String LAB = "hasAnyRole('ADMIN','DOCTOR','NURSE','LAB_TECH')";
    public static final String LAB_WRITE = "hasAnyRole('ADMIN','LAB_TECH')";
    public static final String PHARMACY = "hasAnyRole('ADMIN','PHARMACIST','NURSE','DOCTOR')";
    public static final String PHARMACY_WRITE = "hasAnyRole('ADMIN','PHARMACIST')";
    public static final String BILLING = "hasAnyRole('ADMIN','BILLING','RECEPTIONIST')";
    public static final String WARD = "hasAnyRole('ADMIN','DOCTOR','NURSE','RECEPTIONIST')";
    public static final String ANY_STAFF = "isAuthenticated()";
}
