package com.ethicalsource.platform.auditing;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Publishes an {@link ActionRecorded} in the method's transaction when the method succeeds.
 *
 * <p>Any exception, checked or not, rolls back. Self-calls are not recorded. Do not use {@code REQUIRES_NEW} on the
 * method; its own isolation, timeout and read-only settings have no effect.
 */
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
public @interface Audited {

    /** Dotted lower-case name, such as {@code supplier.ban}. */
    String action();

    String subjectType();

    /** SpEL over the method's parameters and {@code #result}, such as {@code #id}. */
    String subjectId();
}
