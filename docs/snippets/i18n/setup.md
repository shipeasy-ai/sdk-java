Emit the i18n strings and loader `<script>` tags (with the **public client
key**) so the page is translated on first paint and the browser SDK loads the
`{{PROFILE}}` profile.
Assumes `configure()` ran at startup — see Installation.

```java
import ai.shipeasy.Shipeasy;

// Package-level static — it resolves the engine configure() built. The PUBLIC
// client key, profile and CDN origin come from
// configure(options(serverKey).clientKey(...).profile("{{PROFILE}}").projectId(...)).
String head = Shipeasy.i18nHeadTags();            // inline strings + loader, same profile
// → render `head` inside the document <head>
// Per-request language: Shipeasy.i18nHeadTags("ru:prod").
// Loader tag only: Shipeasy.i18nScriptTag() — overloads take (clientKey, profile)
// and (clientKey, profile, baseUrl); the client key is PUBLIC, never the server key.

// Devtools overlay (Shift+Alt+S or ?se=1) — opens only for a signed-in
// Shipeasy session, so gating it on staff/env is optional.
String devtools = Shipeasy.devtoolsScriptTag();
```
