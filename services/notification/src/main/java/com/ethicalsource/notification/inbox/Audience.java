package com.ethicalsource.notification.inbox;

/** Who a notification is addressed to; the reader's token decides whether they belong. */
public record Audience(Type type, String key) {

    public enum Type { OFFICER, SUPPLIER, USER }

    public static Audience officers() {
        // empty, not null, so the unique key still catches redelivery
        return new Audience(Type.OFFICER, "");
    }

    public static Audience supplier(String supplierId) {
        return new Audience(Type.SUPPLIER, supplierId);
    }

    public static Audience user(String userId) {
        return new Audience(Type.USER, userId);
    }
}
