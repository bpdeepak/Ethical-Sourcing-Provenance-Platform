package com.ethicalsource.notification.inbox;

import com.ethicalsource.platform.security.CurrentUser;
import com.ethicalsource.platform.security.Role;
import java.util.HashSet;
import java.util.Set;

/** Who a notification is addressed to; the reader's token decides whether they belong. */
public record Audience(Type type, String key) {

    public enum Type { OFFICER, SUPPLIER, USER }

    /** Everything this caller may read. */
    public static Set<Audience> of(CurrentUser user) {
        var audiences = new HashSet<Audience>();
        audiences.add(user(user.userId()));
        if (user.has(Role.OFFICER)) {
            audiences.add(officers());
        }
        if (user.has(Role.SUPPLIER) && user.supplierId() != null) {
            audiences.add(supplier(user.supplierId()));
        }
        return audiences;
    }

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
