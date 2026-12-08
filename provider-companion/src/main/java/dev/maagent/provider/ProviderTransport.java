package dev.maagent.provider;

import java.io.IOException;
import java.net.InetAddress;
import java.net.Proxy;
import java.net.URI;
import java.net.UnknownHostException;
import java.util.List;
import java.util.concurrent.TimeUnit;
import okhttp3.Call;
import okhttp3.Dns;
import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;

/** No redirects or proxy indirection. Validate the addresses used by the actual socket resolver. */
public final class ProviderTransport {
    private ProviderTransport() {}

    static boolean allowed(InetAddress address, boolean pairedLocal) {
        byte[] b = address.getAddress();
        if (address.isAnyLocalAddress() || address.isLinkLocalAddress() || address.isMulticastAddress()) return false;
        boolean local = address.isLoopbackAddress() || address.isSiteLocalAddress() ||
                (b.length == 16 && (b[0] & 0xfe) == 0xfc);
        if (pairedLocal || local) return pairedLocal && local;
        int first = b[0] & 255, second = b[1] & 255;
        if (b.length == 4) {
            return first > 0 && first < 224 && !(first == 100 && second >= 64 && second < 128) &&
                !(first == 192 && (second == 0 || second == 88)) &&
                !(first == 198 && (second == 18 || second == 19 || second == 51)) &&
                !(first == 203 && second == 0);
        }
        // Global unicast only. Exclude transition and special-use prefixes.
        return (first & 0xe0) == 0x20 && !(first == 0x20 && (second == 1 || second == 2) &&
                (second == 2 || (b[2] & 255) < 2 || (b[2] & 255) == 13 && (b[3] & 255) == 184));
    }

    public static OkHttpClient publicClient() { return client(false); }

    private static OkHttpClient client(boolean local) {
        return new OkHttpClient.Builder()
            .dns(name -> {
                List<InetAddress> answers = Dns.SYSTEM.lookup(name);
                for (InetAddress address : answers) if (!allowed(address, local)) throw new UnknownHostException();
                return answers;
            })
            .proxy(Proxy.NO_PROXY).followRedirects(false).followSslRedirects(false)
            .retryOnConnectionFailure(false).callTimeout(24, TimeUnit.SECONDS)
            .connectTimeout(5, TimeUnit.SECONDS).readTimeout(15, TimeUnit.SECONDS)
            .build();
    }

    static Call prepare(ProviderApi api, URI endpoint, String token, byte[] body) throws IOException {
        boolean local = api == ProviderApi.LOCAL;
        String host = endpoint.getHost();
        // OkHttp skips DNS callbacks for numeric literals. Check these before creating its request.
        if (host.indexOf(':') >= 0 || host.matches("[0-9.]+")) {
            if (!allowed(InetAddress.getByName(host), local)) throw new UnknownHostException();
        }
        OkHttpClient client = client(local);
        Request.Builder request = new Request.Builder().url(endpoint.toASCIIString())
                .header("Accept-Encoding", "identity")
                .post(new RequestBody() {
                    @Override public MediaType contentType() { return MediaType.get("application/json; charset=utf-8"); }
                    @Override public long contentLength() { return body.length; }
                    @Override public boolean isOneShot() { return true; }
                    @Override public void writeTo(okio.BufferedSink sink) throws IOException { sink.write(body); }
                });
        if (api == ProviderApi.CLAUDE) request.header("x-api-key", token).header("anthropic-version", "2023-06-01");
        else if (api == ProviderApi.GEMINI) request.header("x-goog-api-key", token);
        else request.header("Authorization", "Bearer " + token);
        return client.newCall(request.build());
    }
}
