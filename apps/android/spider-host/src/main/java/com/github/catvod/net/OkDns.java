package com.github.catvod.net;

import androidx.annotation.NonNull;

import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import okhttp3.Dns;

/**
 * Custom DNS resolver with optional host override mapping for CatVod spiders.
 */
public class OkDns implements Dns {

    private final ConcurrentHashMap<String, String> hosts = new ConcurrentHashMap<>();

    public void addAll(List<String> hostRules) {
        if (hostRules == null) {
            return;
        }
        for (String rule : hostRules) {
            if (rule == null) {
                continue;
            }
            String[] parts = rule.split("=", 2);
            if (parts.length == 2) {
                hosts.put(parts[0].trim(), parts[1].trim());
            }
        }
    }

    public void clear() {
        hosts.clear();
    }

    private String resolveTarget(String hostname) {
        String exact = hosts.get(hostname);
        if (exact != null) {
            return exact;
        }
        for (Map.Entry<String, String> entry : hosts.entrySet()) {
            if (hostname.contains(entry.getKey())) {
                return entry.getValue();
            }
        }
        return hostname;
    }

    @NonNull
    @Override
    public List<InetAddress> lookup(@NonNull String hostname) throws UnknownHostException {
        return Dns.SYSTEM.lookup(resolveTarget(hostname));
    }
}
