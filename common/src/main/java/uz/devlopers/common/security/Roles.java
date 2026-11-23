package uz.devlopers.common.security;

/**
 * Role names used in the JWT "roles" claim and in {@code hasRole(...)} rules.
 * USER, ORGANIZER and ADMIN belong to people; SERVICE belongs to our own microservices
 * (service-to-service calls to /internal/**).
 */
public final class Roles {

    public static final String USER = "USER";
    public static final String ORGANIZER = "ORGANIZER";
    public static final String ADMIN = "ADMIN";
    public static final String SERVICE = "SERVICE";

    /** Name of the JWT claim that holds the list of roles. */
    public static final String CLAIM = "roles";

    private Roles() {
    }
}
