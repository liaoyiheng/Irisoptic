package android.net;

import java.net.URI;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Desktop host shim for {@code android.net.Uri}.
 */
public final class Uri {
    private static final String UNRESERVED =
            "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789_-!.~'()*";

    private final String raw;
    private final URI delegate;

    private Uri(String raw) {
        this.raw = Objects.requireNonNull(raw, "uriString must not be null");
        URI parsed;
        try {
            parsed = URI.create(raw);
        } catch (IllegalArgumentException ex) {
            parsed = null;
        }
        this.delegate = parsed;
    }

    public static Uri parse(String uriString) {
        return new Uri(uriString);
    }

    public static String encode(String s) {
        return encode(s, null);
    }

    public static String encode(String s, String allow) {
        if (s == null) {
            return null;
        }
        StringBuilder sb = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (isAllowed(c, allow)) {
                sb.append(c);
            } else {
                byte[] bytes = String.valueOf(c).getBytes(StandardCharsets.UTF_8);
                for (byte b : bytes) {
                    sb.append(String.format("%%%02X", b & 0xFF));
                }
            }
        }
        return sb.toString();
    }

    public static String decode(String s) {
        if (s == null) {
            return null;
        }
        return URLDecoder.decode(s, StandardCharsets.UTF_8);
    }

    private static boolean isAllowed(char c, String allow) {
        return UNRESERVED.indexOf(c) != -1 || (allow != null && allow.indexOf(c) != -1);
    }

    public String getScheme() {
        return delegate != null ? delegate.getScheme() : null;
    }

    public String getAuthority() {
        return delegate != null ? delegate.getAuthority() : null;
    }

    public String getHost() {
        return delegate != null ? delegate.getHost() : null;
    }

    public int getPort() {
        return delegate != null ? delegate.getPort() : -1;
    }

    public String getPath() {
        return delegate != null ? delegate.getPath() : null;
    }

    public List<String> getPathSegments() {
        String path = getPath();
        if (path == null || path.isEmpty()) {
            return Collections.emptyList();
        }
        String[] parts = path.split("/");
        List<String> segments = new ArrayList<>();
        for (String part : parts) {
            if (!part.isEmpty()) {
                segments.add(part);
            }
        }
        return Collections.unmodifiableList(segments);
    }

    public String getLastPathSegment() {
        List<String> segments = getPathSegments();
        return segments.isEmpty() ? null : segments.get(segments.size() - 1);
    }

    public String getQuery() {
        return delegate != null ? delegate.getRawQuery() : null;
    }

    public String getFragment() {
        return delegate != null ? delegate.getFragment() : null;
    }

    public String getQueryParameter(String key) {
        List<String> values = getQueryParameters(key);
        return values.isEmpty() ? null : values.get(0);
    }

    public List<String> getQueryParameters(String key) {
        if (key == null) {
            return Collections.emptyList();
        }
        String query = getQuery();
        if (query == null || query.isEmpty()) {
            return Collections.emptyList();
        }
        List<String> values = new ArrayList<>();
        for (String pair : query.split("&")) {
            int eq = pair.indexOf('=');
            String k = decode(eq >= 0 ? pair.substring(0, eq) : pair);
            if (key.equals(k)) {
                String v = eq >= 0 ? decode(pair.substring(eq + 1)) : "";
                values.add(v);
            }
        }
        return Collections.unmodifiableList(values);
    }

    public Set<String> getQueryParameterNames() {
        String query = getQuery();
        if (query == null || query.isEmpty()) {
            return Collections.emptySet();
        }
        Set<String> names = new LinkedHashSet<>();
        for (String pair : query.split("&")) {
            if (pair.isEmpty()) {
                continue;
            }
            int eq = pair.indexOf('=');
            names.add(decode(eq >= 0 ? pair.substring(0, eq) : pair));
        }
        return Collections.unmodifiableSet(names);
    }

    public Builder buildUpon() {
        Builder b = new Builder();
        b.scheme(getScheme());
        b.authority(getAuthority());
        b.path(getPath());
        b.encodedQuery(getQuery());
        b.fragment(getFragment());
        return b;
    }

    @Override
    public String toString() {
        return raw;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof Uri other)) {
            return false;
        }
        return raw.equals(other.raw);
    }

    @Override
    public int hashCode() {
        return raw.hashCode();
    }

    public static final class Builder {
        private String scheme;
        private String authority;
        private String path;
        private StringBuilder query;
        private String fragment;

        public Builder scheme(String scheme) {
            this.scheme = scheme;
            return this;
        }

        public Builder authority(String authority) {
            this.authority = authority;
            return this;
        }

        public Builder path(String path) {
            this.path = path;
            return this;
        }

        public Builder appendPath(String newSegment) {
            return appendEncodedPath(encode(newSegment));
        }

        public Builder appendEncodedPath(String newSegment) {
            if (newSegment == null || newSegment.isEmpty()) {
                return this;
            }
            if (path == null || path.isEmpty()) {
                path = "/" + newSegment;
            } else if (path.endsWith("/")) {
                path = path + newSegment;
            } else {
                path = path + "/" + newSegment;
            }
            return this;
        }

        public Builder encodedQuery(String encodedQuery) {
            this.query = (encodedQuery == null || encodedQuery.isEmpty())
                    ? null
                    : new StringBuilder(encodedQuery);
            return this;
        }

        public Builder clearQuery() {
            this.query = null;
            return this;
        }

        public Builder appendQueryParameter(String key, String value) {
            String encodedKey = URLEncoder.encode(key == null ? "" : key, StandardCharsets.UTF_8);
            String encodedVal = URLEncoder.encode(value == null ? "" : value, StandardCharsets.UTF_8);
            if (query == null) {
                query = new StringBuilder();
            } else {
                query.append('&');
            }
            query.append(encodedKey).append('=').append(encodedVal);
            return this;
        }

        public Builder fragment(String fragment) {
            this.fragment = fragment;
            return this;
        }

        public Uri build() {
            StringBuilder sb = new StringBuilder();
            if (scheme != null && !scheme.isEmpty()) {
                sb.append(scheme).append(':');
            }
            if (authority != null && !authority.isEmpty()) {
                sb.append("//").append(authority);
            }
            if (path != null && !path.isEmpty()) {
                if (authority != null && !authority.isEmpty() && !path.startsWith("/")) {
                    sb.append('/');
                }
                sb.append(path);
            }
            if (query != null && query.length() > 0) {
                sb.append('?').append(query);
            }
            if (fragment != null && !fragment.isEmpty()) {
                sb.append('#').append(fragment);
            }
            return Uri.parse(sb.toString());
        }
    }
}
