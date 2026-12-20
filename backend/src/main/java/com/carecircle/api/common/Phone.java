package com.carecircle.api.common;

/** Phone numbers are stored in E.164. Regex kept in one place for DTO validation. */
public final class Phone {
    private Phone() {}
    public static final String E164 = "^\\+[1-9][0-9]{7,14}$";
}
