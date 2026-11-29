package uz.devlopers.event.dto;

/** Validation limits of the poster fields, shared by the create and update requests (same rules as the V3 CHECKs). */
public final class EventFields {

    /**
     * A path on this site ({@code /images/events/x.webp}, not {@code //host}) or an https URL without spaces or quotes.
     * Anything else ({@code javascript:}, {@code data:}, {@code http:}) is refused. The empty string is allowed only in
     * an update, where it removes the image.
     */
    public static final String IMAGE_URL_PATTERN = "^(/[A-Za-z0-9._~%-][A-Za-z0-9._~%/-]*|https://[^\\s\"'<>\\\\]+)$";
    public static final String IMAGE_URL_OR_EMPTY_PATTERN = "^$|" + IMAGE_URL_PATTERN;
    public static final int IMAGE_URL_MAX = 500;
    public static final int LINEUP_MAX_ITEMS = 20;
    public static final int ARTIST_MAX = 100;
    public static final int TAGS_MAX_ITEMS = 10;
    public static final int TAG_MAX = 30;
    public static final int CITY_MAX = 100;
    public static final int AGE_LIMIT_MAX = 21;
    public static final String DEFAULT_CITY = "Tashkent";

    private EventFields() {
    }
}
