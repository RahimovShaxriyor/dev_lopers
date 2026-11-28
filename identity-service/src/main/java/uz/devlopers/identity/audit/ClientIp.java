package uz.devlopers.identity.audit;

import jakarta.servlet.http.HttpServletRequest;
import java.util.regex.Pattern;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

/**
 * Address of the client for logs and the audit log. The gateway removes any X-Client-Ip sent by the client and
 * writes the address it resolved itself (the same one its rate limits use); without the gateway (direct call on
 * the service port, bound to 127.0.0.1) the TCP address is used. Informational only: never used for decisions.
 */
public final class ClientIp {

    public static final String HEADER = "X-Client-Ip";
    private static final Pattern ADDRESS = Pattern.compile("[0-9A-Fa-f:.]{1,45}");

    private ClientIp() {
    }

    /** The address of the current HTTP request, or null outside a request (startup, background jobs). */
    public static String current() {
        RequestAttributes attributes = RequestContextHolder.getRequestAttributes();
        if (attributes instanceof ServletRequestAttributes servlet) {
            return of(servlet.getRequest());
        }
        return null;
    }

    public static String of(HttpServletRequest request) {
        String header = request.getHeader(HEADER);
        if (header != null && ADDRESS.matcher(header).matches()) {
            return header;
        }
        String remote = request.getRemoteAddr();
        return remote != null && remote.length() <= 45 ? remote : null;
    }
}
