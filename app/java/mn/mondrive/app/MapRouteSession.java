package mn.mondrive.app;

import java.net.URI;
import java.net.URLDecoder;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/** In-memory route state. Coordinates are not written to preferences or a server. */
final class MapRouteSession {
    static final class Parts {
        final String origin, destination;
        Parts(String origin, String destination) {
            this.origin = origin;
            this.destination = destination;
        }
    }

    private String home, origin, destination, pending;
    private boolean returning, pendingReturn, retryUsed;
    private long lastRequestAt = -60000L;

    static boolean valid(String value) {
        return value != null && !value.trim().isEmpty() && value.length() <= 500
                && value.indexOf('\n') < 0 && value.indexOf('\r') < 0;
    }

    static boolean automaticOrigin(String value) {
        if (!valid(value)) return true;
        String s = value.trim().toLowerCase(Locale.ROOT);
        return s.equals("current location") || s.equals("my location") || s.equals("your location")
                || s.equals("таны байршил") || s.equals("миний байршил") || s.equals("одоогийн байршил")
                || s.equals("местоположение") || s.equals("моё местоположение") || s.equals("мое местоположение");
    }

    private static String decode(String value) {
        try { return URLDecoder.decode(value, "UTF-8"); }
        catch (Exception e) { return ""; }
    }

    private static String place(String raw) {
        if (raw == null) return null;
        String value = decode(raw).trim();
        // Google appends viewport and routing state after the endpoints.
        if (value.startsWith("@") || value.startsWith("data=") || value.startsWith("!")) return null;
        return valid(value) ? value : null;
    }

    /** Read official API query endpoints or Google's /maps/dir//destination/ path. */
    static Parts parse(String value) {
        try {
            URI uri = new URI(value);
            String host = uri.getHost();
            if (!"https".equalsIgnoreCase(uri.getScheme()) || host == null || uri.getUserInfo() != null
                    || (uri.getPort() != -1 && uri.getPort() != 443)
                    || !("www.google.com".equalsIgnoreCase(host) || "google.com".equalsIgnoreCase(host)
                    || "maps.google.com".equalsIgnoreCase(host))) return new Parts(null, null);
            Map<String,String> q = new HashMap<String,String>();
            String query = uri.getRawQuery();
            if (query != null) for (String pair : query.split("&")) {
                int i = pair.indexOf('=');
                if (i >= 0) q.put(decode(pair.substring(0,i)), place(pair.substring(i+1)));
            }
            String origin = q.get("origin"), destination = q.get("destination");
            if (!valid(origin)) origin = q.get("saddr");
            if (!valid(destination)) destination = q.get("daddr");
            String path = uri.getRawPath();
            if (path != null && path.startsWith("/maps/dir/")) {
                // split(-1) is important: a blank origin is represented by a double slash.
                String[] parts = path.substring("/maps/dir/".length()).split("/", -1);
                if (!valid(origin) && parts.length > 0) origin = place(parts[0]);
                if (!valid(destination) && parts.length > 1) destination = place(parts[1]);
            }
            return new Parts(origin,destination);
        } catch (Exception e) { return new Parts(null,null); }
    }

    boolean waiting() { return pending != null; }
    boolean hasJourney() { return home != null; }
    boolean canReturn() { return home != null && !returning && !waiting(); }
    boolean isReturning() { return returning || (waiting() && pendingReturn); }
    String pendingDestination() { return pending; }
    String returnDestination() { return home; }

    // A Google SPA URL may describe a temporary blank origin while the just-requested route loads.
    // Don't recursively replace that URL; one request is enough until the new page settles.
    boolean mayFillAutomatically(String candidate, long now) {
        return !waiting() && now - lastRequestAt >= 10000L && !sameDestination(candidate);
    }

    private static String normalized(String value) {
        return valid(value) ? value.trim().toLowerCase(Locale.ROOT).replaceAll("\\s+", " ") : "";
    }

    private boolean sameDestination(String candidate) {
        String a = normalized(destination), b = normalized(candidate);
        return !a.isEmpty() && !b.isEmpty()
                && (a.equals(b) || a.startsWith(b + ",") || b.startsWith(a + ","));
    }

    /** One recovery attempt if the browser unexpectedly discards the explicit origin. */
    Parts retryBlankOrigin(Parts visible, long now) {
        if (retryUsed || waiting() || !hasJourney() || automaticOrigin(origin)
                || !sameDestination(visible.destination) || !automaticOrigin(visible.origin)
                || now - lastRequestAt < 3500L) return null;
        retryUsed = true;
        lastRequestAt = now;
        return new Parts(origin, destination);
    }

    void request(String target, boolean reverse, long now) {
        if (!valid(target)) throw new IllegalArgumentException("Invalid route destination");
        if (!reverse) {
            home = origin = destination = null;
            returning = false;
        }
        retryUsed = false;
        pending = target.trim();
        pendingReturn = reverse;
        lastRequestAt = now;
    }

    /** Wait for a fresh device fix. No request without explicit origin is produced. */
    Parts startPending(String gps, long now) {
        if (!waiting() || automaticOrigin(gps)) return null;
        origin = gps;
        destination = pending;
        returning = pendingReturn;
        if (home == null) home = gps;
        pending = null;
        pendingReturn = false;
        lastRequestAt = now;
        return new Parts(origin, destination);
    }

    void observeExplicit(Parts route) {
        if (waiting() || automaticOrigin(route.origin) || !valid(route.destination)) return;
        if (home == null) home = route.origin;
        origin = route.origin;
        destination = route.destination;
    }

    void clear() {
        home = origin = destination = pending = null;
        returning = pendingReturn = retryUsed = false;
        lastRequestAt = -60000L;
    }
}
