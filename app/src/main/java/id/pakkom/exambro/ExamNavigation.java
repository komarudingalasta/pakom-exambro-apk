package id.pakkom.exambro;

import java.net.URI;

final class ExamNavigation {
    static final String HOME = "https://komarudingalasta.github.io/pakkom-exambro/";

    static boolean validHttps(String value) {
        if (value == null) return false;
        try {
            URI uri = URI.create(value);
            return "https".equalsIgnoreCase(uri.getScheme()) && uri.getHost() != null
                    && uri.getRawUserInfo() == null && uri.getPort() != 0 && uri.getPort() <= 65535
                    && !uri.getRawAuthority().endsWith(":");
        } catch (IllegalArgumentException invalid) {
            return false;
        }
    }

    private static int port(URI uri) {
        return uri.getPort() == -1 ? 443 : uri.getPort();
    }

    static boolean allowed(String start, String target, boolean external) {
        if (!validHttps(target) || !validHttps(start)) return false;
        URI source = URI.create(start);
        URI next = URI.create(target);
        if (!external) {
            return target.startsWith(HOME) && next.normalize().getPath().startsWith("/pakkom-exambro/")
                    && !next.getPath().contains("..") && !next.getPath().contains("\\");
        }
        if (port(next) != port(source)) return false;
        if (source.getHost().equalsIgnoreCase(next.getHost())) return true;
        // Google Forms short links expand onto docs.google.com.
        return port(source) == 443 && "forms.gle".equalsIgnoreCase(source.getHost())
                && "docs.google.com".equalsIgnoreCase(next.getHost())
                && next.normalize().getPath().startsWith("/forms/") && !next.getPath().contains("..");
    }
}
