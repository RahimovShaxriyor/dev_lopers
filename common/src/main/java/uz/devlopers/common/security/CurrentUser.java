package uz.devlopers.common.security;

import java.util.List;
import java.util.Set;
import org.springframework.security.oauth2.jwt.Jwt;

/**
 * The authenticated caller, taken from the verified access token. Controllers receive it as a
 * method parameter ({@code CurrentUser user}). The id is the JWT "sub" claim: never take the user id
 * from a header or the request body.
 */
public record CurrentUser(String id, Set<String> roles) {

    public static CurrentUser from(Jwt jwt) {
        List<String> roles = jwt.getClaimAsStringList(Roles.CLAIM);
        return new CurrentUser(jwt.getSubject(), roles == null ? Set.of() : Set.copyOf(roles));
    }

    public boolean hasRole(String role) {
        return roles.contains(role);
    }

    public boolean isAdmin() {
        return hasRole(Roles.ADMIN);
    }
}
