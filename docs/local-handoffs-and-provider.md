# Local handoffs and optional provider

For the later manual result return and Android 8 / ARM64 work, see the [compatibility and bridge checkpoint](oreo-arm64-provider-bridge.md).

This checkpoint extends existing phases. It is not the MCP, OAuth, connector,
or coordinated multi-agent implementation.

- The browser workspace can extract readable text from explicitly selected local
  UTF-8 HTML as well as plain text. It does not fetch live sites, resolve URLs,
  run scripts, load resources or dispatch instructions from page content. Its
  bounded extraction does not reproduce CSS layout or CSS-computed visibility.
- The Dashboard can open Android's Sharesheet after a fresh review of the exact
  text entered into the share panel. Nothing is copied automatically from notes,
  conversations, observations, OCR or the browser. The user chooses the recipient
  app and completes any action there. This is not silent cross-app automation.
- MA Agent stays offline and runs under its own Android UID. The separately
  installed Provider app has a different application ID and is the only APK
  that would request Internet access. MA Agent can open the same-signed
  companion without passing any data. No agent can call the companion.
- The optional Provider app sends manually entered, non-sensitive public text
  with user confirmation to one manually chosen HTTPS gateway. It does not
  take, store or embed an OpenAI key. The gateway keeps the upstream key on
  the server and is deployed separately. See the
  [gateway operator guide](../provider-companion/README.md) and
  [OpenAI key security guidance](https://help.openai.com/en/articles/5112595-best-practices-for-api-key-safety).
  No gateway or TLS configuration was deployed during this checkpoint.
- The only current upstream is [OpenAI Responses](https://platform.openai.com/docs/api-reference/responses/create).
  No provider tools are requested. Replies are displayed as untrusted text,
  never passed to the local action engine. Only token counts returned by the
  backend are shown; the app does not estimate prices. No Gmail, Drive,
  Calendar, GitHub, Telegram, webhooks, OAuth or MCP clients were enabled.

## Tests and remaining gates

```sh
./gradlew :app:compileDebugKotlin :app:testDebugUnitTest :app:lintDebug \
  :provider-companion:compileDebugJavaWithJavac :provider-companion:testDebugUnitTest :provider-companion:lintDebug
python3 scripts/check_source_boundary.py
python3 -m unittest discover -s provider-companion/gateway -p 'test_*.py'
```

Android runtime validation is still pending the no-APK gate. Tests use
no live OpenAI account, credential or production server. Before claiming
end-to-end operation, test with a dedicated account and an operator-run TLS
gateway, enforce quotas/rate limits at the proxy, check Android chooser
behavior, and verify signing, cancellation and negative TLS/auth scenarios.
Continuous screen preview, live DOM observation and automatic cross-app
control are not present. There is no background agent dispatch.
