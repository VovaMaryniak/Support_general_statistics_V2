package ua.supportstats.web;

/** Захист від перенаправлення на чужі сайти (open redirect): дозволяємо лише внутрішні адреси системи. */
public final class SafeRedirect {
    private SafeRedirect() {
    }

    /** true — адреса внутрішня: починається з «/», без «//», «/\», зворотних слешів і керуючих символів. */
    public static boolean isLocal(String url) {
        if (url == null || url.isEmpty() || url.length() > 2000 || url.charAt(0) != '/') return false;
        if (url.length() > 1 && (url.charAt(1) == '/' || url.charAt(1) == '\\')) return false;
        for (int i = 0; i < url.length(); i++) {
            char c = url.charAt(i);
            if (c < 0x20 || c == 0x7f || c == '\\') return false;
        }
        return true;
    }

    /** Внутрішня адреса, що починається з prefix (наприклад «/requests»), інакше — fallback. */
    public static String within(String url, String prefix, String fallback) {
        return isLocal(url) && (url.equals(prefix) || url.startsWith(prefix + "?") || url.startsWith(prefix + "/") || url.startsWith(prefix + "#"))
                ? url : fallback;
    }
}
