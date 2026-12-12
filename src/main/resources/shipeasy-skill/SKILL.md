---
name: shipeasy-java
description: Use Shipeasy (feature flags, configs, kill switches, A/B experiments, i18n) from Java. Covers configure() + Client(user), getFlag/getConfig/universe().assign(), track, testing, OpenFeature.
---

# Shipeasy Java SDK

Server-side Java SDK for Shipeasy. Evaluate feature flags, dynamic configs, kill
switches, and A/B experiments locally against a cached rules blob. Java 11+.

> The documented surface is exactly **`Shipeasy.configure()`** (setup) and the
> bound **`new Client(user)`** (use), plus the package-level statics below. For
> deeper docs, fetch any page/snippet from the manifest at
> <https://shipeasy-ai.github.io/sdk-java/manifest.json> (raw URLs below).

## Install

Maven (`ai.shipeasy:shipeasy`):

```xml
<dependency>
  <groupId>ai.shipeasy</groupId>
  <artifactId>shipeasy</artifactId>
  <version>0.25.0</version>
</dependency>
```

## Configure once, bind per user

```java
import ai.shipeasy.Shipeasy;
import ai.shipeasy.Client;
import ai.shipeasy.Assignment;
import java.util.Map;

// Once, at startup. Builds the global engine + kicks off the initial fetch.
// Map your own user object with a one-time attributes transform (optional).
Shipeasy.configure(Shipeasy.options(System.getenv("SHIPEASY_SERVER_KEY"))
    .attributes((Object u) -> {
        MyUser my = (MyUser) u;
        return Map.of("user_id", my.id(), "plan", my.plan());
    }));
// Long-running server: .poll(true) keeps flags fresh with a background poll —
// you never call init() yourself.

// Per user / per request — user bound at construction, no user arg per call.
Client c = new Client(myUser);                              // construct once per callsite
boolean enabled = c.getFlag("new_checkout");               // bool gate
boolean withDef = c.getFlag("new_checkout", true);         // default only when unresolvable
Object cfg      = c.getConfig("billing_copy", Map.of());   // dynamic config (+ fallback)
boolean killed  = c.getKillswitch("panic_button");         // kill switch
// Named switch: getKillswitch(name, switchKey) — an unconfigured key falls back
// to the kill switch's top-level value.
```

`Shipeasy.configure` is first-config-wins; `new Client(user)` throws if called
before it.

**Egress is quiet outside production (0.15.0+).** The SDK makes no outbound
request (fetch/track/exposure/`see()`/telemetry) unless it looks like production —
`shipeasy.env` system property or `SHIPEASY_ENV`/`APP_ENV`/`ENV` = `production`/
`prod`, else the `.env(...)` option (defaults to `"prod"`). A dev/staging deploy is
offline by default; opt back in with `.isNetworkEnabled(true)` (or set the env var).
`.isTrackingEnabled(false)` disables just usage telemetry.

Reference:
<https://shipeasy-ai.github.io/sdk-java/pages/configuration.md> ·
<https://shipeasy-ai.github.io/sdk-java/pages/flags.md>

## Experiments + track (Client-only, end to end)

Experiments are read by **universe** (a mutual-exclusion pool — the unit lands in
<=1 experiment). `assign()` is side-effect free; the single deduped exposure
fires **on read** — the first `exp.get(...)`. Use `exp.peek(...)` to read without
logging an exposure.

```java
Client c = new Client(myUser);                             // construct once per callsite
Assignment exp = c.universe("hero_cta").assign();          // <=1 experiment in the universe
if (exp.enrolled()) { /* exp.group() is the variant; read params with exp.get(...) */ }
String label = (String) exp.get("primary_label", "Sign up"); // variant ?? universe default ?? fallback; first get() logs the exposure
String peeked = (String) exp.peek("primary_label", "Sign up"); // same read, no exposure

c.track("purchase", Map.of("amount", 49));                 // conversion for the bound user
```

Reference: <https://shipeasy-ai.github.io/sdk-java/pages/experiments.md> · track
snippet <https://shipeasy-ai.github.io/sdk-java/snippets/metrics/track.md>

## Error reporting — see()

```java
import static ai.shipeasy.See.see;
try {
    chargeCard(order);
} catch (Exception e) {
    see(e).causesThe("checkout")
          .to("use the backup processor", Map.of("order_id", order.id()));
}
```

`.to(outcome, extras)` is the terminal (fire-and-forget POST) — fold extras in
inline. Never `.causesThe(x).extras(...).to(y)`: it splits the consequence
sentence in half. `.to` returns `void`, so extras cannot trail it. Buffer
per-request context from
any layer with `See.addExtras(Map.of("order_id", id))` — every later `see()` on
the same thread carries it (thread-local; `AnonIdFilter` clears it per request,
else call `See.clearExtras()`). Use
`controlFlowException(e).because("...")` to mark expected control flow (reports
nothing); `violation("name")...to("...")` for non-throwable problems. Reference:
<https://shipeasy-ai.github.io/sdk-java/pages/error-reporting.md> · snippet
<https://shipeasy-ai.github.io/sdk-java/snippets/ops/see.md>

`AnonIdFilter` also reads the browser SDK's `X-SE-Correlation` header, so every
`see()` in that request carries `correlation_id` and Shipeasy links the
browser's error to this server exception — no code needed.

## DevTools overrides on the server

Signed-in DevTools overrides (flags, kill switches, configs, experiment groups,
incl. `?se_gate_x=true`) travel in a signed `se_ov` cookie. `AnonIdFilter`
verifies it once per request; other stacks wrap handling in
`Shipeasy.withRequestOverrides(request.getHeader("Cookie"), () -> ...)` (Runnable
or Supplier). `Client` reads inside then honor it (`getFlagDetail` reason
`OVERRIDE`). Precedence: `Shipeasy.overrideFlag` > cookie > evaluation.
Fail-closed: needs the project's override key served by Shipeasy, a valid
unexpired signature; an unsigned `?se_gate_` param alone stays client-only. Local dev only: opt in
with `.devOverrides(true)` to also read the unsigned `se_ov_dev` cookie; honored
only in a non-production process (else ignored with one warning), below the
signed cookie in precedence.
Frontend and API on sibling subdomains: the browser SDK scopes the cookies to the
registrable domain, and for token-auth APIs sends `X-Shipeasy-Overrides`
(cookie-header syntax; allow it in CORS). `AnonIdFilter` reads it; the manual
scope takes it as `withRequestOverrides(cookie, overridesHeader, body)`. The
`Cookie` header wins per name; same verification and guards.
Reference: <https://shipeasy-ai.github.io/sdk-java/pages/advanced.md>

## Testing (no network, no key)

```java
import ai.shipeasy.Shipeasy;
import ai.shipeasy.Client;
import java.util.Map;

// Seed values up front; reads go through the ordinary new Client(user). Replaces
// prior config, so each test can reconfigure freely.
Shipeasy.configureForTesting(Shipeasy.testOptions()
    .flags(Map.of("new_checkout", true))
    .configs(Map.of("billing_copy", Map.of("title", "Hello"))));
boolean on = new Client(Map.of("user_id", "u_1")).getFlag("new_checkout"); // true
// To assert an assignment, seed a real universe+experiment via configureForOffline,
// then read new Client(user).universe("hero_cta").assign().

Shipeasy.overrideFlag("new_checkout", false);              // flip on the spot
Shipeasy.clearOverrides();                                 // drop every override (incl. the seed)

// Offline: evaluate the REAL rules from a snapshot or JSON file, no network.
Shipeasy.configureForOffline(Shipeasy.offlineOptions().path("shipeasy-snapshot.json"));
```

Reference: <https://shipeasy-ai.github.io/sdk-java/pages/testing.md>

## OpenFeature

```java
import dev.openfeature.sdk.OpenFeatureAPI;
import ai.shipeasy.openfeature.ShipeasyProvider;

// Assumes Shipeasy.configure(...) ran — the no-arg provider resolves it.
OpenFeatureAPI.getInstance().setProviderAndWait(new ShipeasyProvider());
```

Booleans → gates; strings/numbers/objects → dynamic configs. `targetingKey` →
`user_id`. Reference:
<https://shipeasy-ai.github.io/sdk-java/pages/openfeature.md>

## Advanced

- **Anonymous bucketing:** register `AnonIdFilter` (servlet `Filter`) — mints the
  `__se_anon_id` cookie.
- **Private attributes / sticky bucketing:** `Shipeasy.options(key)
  .privateAttributes(List.of("email")).stickyStore(new InMemoryStickyStore())`.
- **SSR:** package-level `Shipeasy.bootstrapScriptTag(user, anonId)`,
  `Shipeasy.i18nHeadTags()` / `Shipeasy.i18nScriptTag()` and `Shipeasy.devtoolsScriptTag()` (overlay:
  Shift+Alt+S or `?se=1`) — every argument is optional and falls back to the
  configure options (`.clientKey`, `.profile`, `.projectId`, `.cdnBaseUrl`).
- **Change listeners:** `Shipeasy.onChange(() -> ...)` (requires `.poll(true)`;
  returns a cancel `Runnable`).

Reference: <https://shipeasy-ai.github.io/sdk-java/pages/advanced.md> ·
<https://shipeasy-ai.github.io/sdk-java/pages/i18n.md>

## i18n

Server-side rendering of translated copy, configured by the same `configure()`
(`.clientKey(...)` = the PUBLIC client key, `.profile("{{PROFILE}}")`; optional
`.i18nCacheTtl(Duration)`, default 60s):

```java
String title = Shipeasy.t("hero.title");                                 // missing key → the key
String subj  = Shipeasy.t("email.subject", "Welcome, {{name}}", Map.of("name", n)); // missing → rendered fallback
String n     = Shipeasy.t("inbox.count", Map.of("count", 5), "ru:prod"); // count → key.<plural form>, key.other, key
String head  = Shipeasy.i18nHeadTags("ru:prod");  // inline strings + loader tag, SAME profile
I18nFormat f = Shipeasy.i18nFormat("ru:prod");    // f.date/time/number/currency/list/relative, never throw
String loc   = Shipeasy.i18nLocale("ru:prod");    // "ru"
```

`{{var}}` placeholders and ICU `{count, plural, ...}` blocks are expanded (in the
fallback too; `t(key, null, null)` is ambiguous — cast the null); test mode
(`configureForTesting`) returns keys verbatim; an offline (non-production default)
process fetches no strings, so `t()` returns keys there. The browser client SDK
takes over from the loader tag.
