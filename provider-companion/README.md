# Public-text provider (optional, separate installation)
The manually opened companion is a separate Android UID. The main app has no network permission. The only accepted incoming extra is a one-time ID from the verified, same-signed MA Agent caller. A separately approved successful reply may return to that caller as plain text and optional usage counts. No prompt handoff, shared storage, history, agent dispatch, tools or automatic sends. It displays the exact typed text and destination before each request. The returned text is inert. Only actual reported token counts are displayed; no price or model entitlement is inferred. Rotating/leaving the Activity clears text and token; a submitted request cannot be retracted. HTTPS DNS is not an IP-level guarantee: only enter a gateway operated by someone you trust. Its operator and the model service see the prompt. Do not enter personal or sensitive information. Android system keyboard and OS trust remain required.

## Gateway
The included Python 3 standard-library reference server binds only to 127.0.0.1:8765. Put it behind your own authenticated, rate-limited HTTPS ingress with valid TLS, body/connection/time limits, quotas and access/body/header logging disabled. This is a single-operator setup, not a public multi-tenant service. Android accepts only a public-style HTTPS origin, default port, and fixed path /v1/public-text with no redirects. Supply the short-lived gateway token to its intended user through a private channel, never via deep links or source control. No OpenAI key is entered on the device.

Supply OPENAI_API_KEY (server-side restricted application key), MA_MODEL (a Responses-compatible text model available to this account), MA_GATEWAY_TOKEN (cryptographically random URL-safe token, e.g. secrets.token_urlsafe(32)), MA_GATEWAY_EXPIRES (Unix epoch seconds no more than one hour ahead) through a protected environment and run python3 gateway/server.py. Each process permits at most 20 validated upstream requests (one concurrent), including failed requests. Restart with a new token to rotate or stop the service to revoke. Set provider billing limits separately. The service issues only POST https://api.openai.com/v1/responses, max_output_tokens 350, store false, no tools. Store false does not mean zero provider retention. The Android companion requires no preset credentials. There is no public gateway preconfigured and no live provider call in automated tests.

From gateway/: PYTHONDONTWRITEBYTECODE=1 python3 -m unittest -v test_server.py uses only loopback and a fake upstream. Run Android local tests with :provider-companion:testDebugUnitTest. No APK needed. API references: https://developers.openai.com/api/reference/python/resources/responses/methods/create and https://help.openai.com/en/articles/5112595-best-practices-for-api-key-safety

The companion and loopback gateway reject recognizable credential patterns
and labeled one-time codes. This conservative filter is not exhaustive and
is not a replacement for keeping private data out of prompts. Leaving the
companion invalidates the local review and clears the form; a request already
sent may still execute or incur charges. The loopback server bounds worker
admission and socket lifetime; the reverse proxy must still provide TLS,
request limits, and rate limiting before deployment.

See the [Android 8 and signed companion bridge checkpoint](../docs/oreo-arm64-provider-bridge.md).
