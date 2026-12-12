# Changelog

## 0.25.0 — 2026-12-12

### Server-side i18n: `t()`, plurals, locale formatters, head tags (shipeasy ops #743 / #744 / #740 parity)

The Java SDK now renders translated copy on the server, matching sdk-ruby 4.9.1
and sdk-ts 9.7.0. All of it rides the existing `configure()` options (`.clientKey`,
`.profile`, `.cdnBaseUrl`) — no separate i18n init:

- `Shipeasy.t(key)`, `t(key, variables)`, `t(key, variables, profile)`, plus the
  fallback forms `t(key, fallback)`, `t(key, fallback, variables)`,
  `t(key, fallback, variables, profile)` (sdk-ts `i18n.t(key, fallback, vars)` /
  sdk-ruby `Shipeasy::I18n.t`): a missing key or an unfetchable profile returns
  the fallback rendered with the same variables and plural rules, else the key.
  `t(key, null, null)` is ambiguous between the two 3-argument forms — cast the
  null. Strings come from `GET {cdn}/sdk/i18n/strings?profile=…` with the PUBLIC
  client key, cached in-process for 60s (new `Options.i18nCacheTtl(Duration)`);
  a failed fetch logs at warn and keeps the last good copy; nothing is fetched while the SDK is offline. `{{var}}`
  placeholders are filled. A numeric `count` selects a plural form —
  `key.<category>`, then `key.other`, then `key` — using CLDR cardinal rules
  ported from sdk-ruby (same locales, unknown locales use English), and ICU
  `{count, plural, =0 {…} one {# …} other {# …}}` blocks are expanded. Test mode
  (`configureForTesting`) returns keys verbatim.
- `Shipeasy.i18nLocale(profile)` — the blob's locale, else the profile language,
  else `en`.
- `Shipeasy.i18nFormat(profile)` returns the new `I18nFormat`: `date`, `time`,
  `number`, `currency`, `list`, `relative`, bound to that locale (JDK locale data;
  built-in list and relative-time tables since Java 11 has neither). Never
  throws — a bad date renders `Invalid Date`.
- `Shipeasy.i18nInlineData(profile)` (escaped JSON `<script id="i18n-data">`) and
  `Shipeasy.i18nHeadTags(profile)` = inline data + loader tag, both carrying the
  same profile (#740).
- `i18nScriptTag(clientKey, profile, baseUrl, hideUntilReady)` adds
  `data-hide-until-ready`.

## 0.24.0 — 2026-11-21

### Overrides reach APIs on sibling subdomains (shipeasy ops #714)

`AnonIdFilter` also reads the `X-Shipeasy-Overrides` request header (cookie-header
syntax carrying `se_ov` / `se_ov_dev`), for token-auth APIs on a different
subdomain than the frontend that never receive the cookie. The `Cookie` header
wins per cookie name; the header fills in when absent; the same signature
verification and `devOverrides` / non-production guards apply. New overloads
`Shipeasy.withRequestOverrides(cookieHeader, overridesHeader, Runnable | Supplier)`;
the two-argument forms are unchanged.

## 0.23.0 — 2026-11-21

### Dev-only `se_ov_dev` URL override cookie (shipeasy ops #714)

Opt-in: `Options.devOverrides(true)` (and
`TestOptions.devOverrides`) also reads an unsigned `se_ov_dev` cookie
(base64url JSON of gates/configs/exps) so `?se_gate_x=true` reaches server reads
on a local stack without DevTools sign-in. Honored only when the option is on AND
the process is non-production; in production it is ignored with one warning and
the cookie is never read. Signed `se_ov` wins per name.

## 0.22.0 — 2026-11-21

### Signed DevTools overrides reach server-side reads (shipeasy ops #714)

The browser DevTools overlay mirrors its overrides (including `?se_gate_x=true`
URL state) into a signed `se_ov` cookie, but server reads never saw them.
`AnonIdFilter` now verifies that cookie once per request (HMAC-SHA256 against the
project override key Shipeasy serves on `/sdk/flags`) and scopes the result to the
request thread; `Client.getFlag`/`getFlagDetail` (reason `OVERRIDE`),
`getKillswitch` (whole-switch), `getConfig` and `universe(name).assign()` honor it.
Other stacks use the new `Shipeasy.withRequestOverrides(cookieHeader, Runnable |
Supplier)`. Precedence: programmatic `overrideFlag` > signed cookie > evaluation.
Fail-closed: no served key, bad/expired signature or wrong key id means no
overrides; unsigned `?se_gate_` params stay client-only.

## 0.21.0 — 2026-11-19

### see() reports carry the browser's request correlation token

`AnonIdFilter` now reads the `X-SE-Correlation` header the browser SDK sends on
every same-origin request, and every `see()` fired while serving that request
carries it as `correlation_id`. Shipeasy joins on it to record the server
exception as the cause of the browser error it produced. Before this no Java
report carried the token, so a client error was never linked to the server
exception behind it. Malformed tokens (anything outside `[A-Za-z0-9-]{8,64}`)
are dropped, never sent; the token is cleared at the end of the request with
the ambient extras (`See.clearExtras()` clears it too). Non-servlet stacks can
set it with `SeeExtras.setCorrelationId(...)`.

### Package metadata

- Package metadata: the POM `<url>` (core and admin) pointed at
  `https://shipeasy.dev`, a domain we do not own that does not resolve. It is
  `https://shipeasy.ai` now.

## 0.20.1 — 2026-07-27

### Docs: where `see()` extras go in the chain

`causesThe(subject)` and `.to(outcome)` are two halves of one sentence, so the
docs no longer teach `causesThe(x).extras(map).to(y)` — wedging the debug
payload between the subject and the outcome splits the consequence in half and
is hard to read. That shape is now a documented hard ban.

Java's `.to()` returns `void`, so extras cannot trail the terminal: pass them
inline as `.to(outcome, extras)`, or buffer them earlier with `See.addExtras`
when the context already exists above the catch. Docs, snippet and the bundled
skill updated to match; no behaviour change.

Also corrects `Engine.VERSION`, which still read `0.19.0` after the 0.20.0
release — it is sent as `sdk_version` on every `see()` event.

## 0.20.0 — 2026-07-26

### The SSR bootstrap tag loads `/sdk/runtime.js`

`bootstrapScriptTag` now points at `/sdk/runtime.js` instead of the retired
`/sdk/bootstrap.js`, and emits both marker attributes (`data-se-bootstrap` for
the npm client SDK, `data-se-boot` for the runtime). The `data-*` payload is
unchanged, so this is a drop-in — but the emitted markup differs, so snapshot
tests asserting the old `src` need updating.

`bootstrap.js` did two things beyond relaying attributes: minting the
`__se_anon_id` cookie and publishing `window.__SE_BOOTSTRAP`. The runtime now
does both, and additionally installs a working `window.shipeasy` from the SSR
payload — so an SSR page gets the vanilla-JS API for free, with one request
fewer than before.

**`/sdk/bootstrap.js` no longer exists.** Pages served by an older version of
this SDK will 404 on that tag and lose the anon cookie, so upgrade before the
next deploy.

## 0.19.0 — 2026-07-26

### feat: the SSR tag helpers take every argument from `configure`, plus a devtools tag

- **`Shipeasy.i18nScriptTag()` and `Shipeasy.bootstrapScriptTag()` now have
  no-argument overloads.** Every value falls back to the `configure` options —
  `clientKey`, `profile` (for both `profile` and `i18nProfile`), `cdnBaseUrl` —
  and no `user` renders an anonymous request. Explicit arguments still win, and a
  `null` argument means "use the configured value", so a template calls
  `Shipeasy.i18nScriptTag()` instead of repeating configuration at each callsite.
- **New `Shipeasy.devtoolsScriptTag()`** emits the hosted devtools overlay bundle
  (`se-devtools.js`) with `data-project-id` + `data-client-api-key`, deferred by
  default. The overlay opens with **Shift+Alt+S** or on any page loaded with
  `?se=1`. Its arguments are optional the same way.
- **New builder options** feeding those defaults: `.clientKey(String)` (the
  PUBLIC client key), `.profile(String)`, `.projectId(String)`,
  `.cdnBaseUrl(String)` — on both `Options` and `TestOptions`.
- A tag built with a missing key / project id still renders, and the SDK logs a
  warning naming the option to fill in — once per option, not once per render.
- No behaviour change for existing callsites: an explicitly passed key/profile
  still wins, and the profile fallback is still `"en:prod"` when nothing is
  configured. Mirrors the Ruby SDK 3.7.0, Python 0.21.0, PHP 0.20.0, Go 0.19.0
  and Kotlin 0.20.0.

## 0.18.0 — 2026-07-19

### feat(bootstrap): carry the server-identified user on the SSR tag as `data-user`

- `bootstrapScriptTag` now emits a `data-user` attribute — the HTML-escaped JSON
  of the same `user` it evaluates, minus `anonymous_id` and any null values, with
  keys sorted for a stable payload. It is emitted only when an identified
  attribute remains; an anonymous request (only an `anonymous_id`, or an empty
  user) carries no `data-user`. The browser SDK reads it and adopts the
  server-known identity on first paint, killing the anon to identified flip for a
  Java-backend + JS-frontend app so the same identity buckets flags on both
  sides. See `experiment-platform/18-identity-bucketing.md`. Mirrors
  `@shipeasy/sdk` (TS) 7.9.0 and the Python SDK 0.20.0.

## 0.17.1 — 2026-07-19

### Fix: honor the gatekeeper `stack` in local gate evaluation

- Local gate evaluation now evaluates a gate's ordered gatekeeper `stack` when
  present, instead of reading only the flat `rules` + `rolloutPct` columns. For
  modern gates the flat columns are lossy — a whitelist condition at 100%
  followed by a 0% public rollout flattens to `rules:[project_id in [...]],
  rolloutPct:0`, which the flat path wrongly read as "matches the whitelist AND
  is in a 0% bucket" = never true. Stack entries are now tried top-to-bottom and
  the gate passes on the first whose rules match AND whose bucket hits (with
  per-condition rollout %, `pass:"any"`/`"all"`, `bucketBy`, per-entry salt, and
  time-based `ramp` support), mirroring `@shipeasy/core`'s `evalGatekeeper`. A
  gate with no `stack` keeps the exact legacy flat behavior.

## 0.17.0 — 2026-07-13

### see(): inline extras on `.to`, ambient per-request extras

- **`to(outcome, extras)`** — the terminal now takes the extras inline, e.g.
  `see(e).causesThe("checkout").to("use cached prices", Map.of("order_id", oid))`.
  Equivalent to a final `.extras(...)`; folds over any earlier `.extras` (later
  wins). So there is no ordering to remember. `to(outcome)` is unchanged.
- **`See.addExtras(Map)` / `See.clearExtras()`** — an ambient per-request extras
  buffer. Call `See.addExtras(Map.of("order_id", id, "tenant", t))` from anywhere
  (any layer, not just the catch block) and every `see()` report that fires later
  on the same thread merges it in. The buffer is **thread-local** (concurrent
  requests never bleed), attaches to *every* report in scope, and is cleared per
  request by `AnonIdFilter` (register it like any servlet filter; outside a
  servlet request call `See.clearExtras()` at the end of a unit of work). A
  chained `.extras` / inline `.to` extra overrides an ambient key of the same
  name; ambient extras are sanitized and private-attribute-stripped like any
  other. `See.addExtras` works even before an engine is configured — it only
  writes the buffer — and never throws.

## 0.16.0 — 2026-07-08

### Experiment exposure fires on read

`universe(name).assign()` is now **side-effect free**. The single exposure is
logged **on read** — the first time an enrolled unit's param is read via
`Assignment.get(...)` — instead of eagerly at `assign()` time. An assignment that
is computed but never read logs nothing.

- **New `peek(...)` opt-out.** `Assignment.peek(String field, Object fallback)`
  and the typed `<T> T peek(String field, Class<T> type, T fallback)` read a
  resolved param **without** logging an exposure — the read-only counterparts to
  the `get(...)` overloads. Use them from background/analytics paths that must not
  count as an exposure.
- **Durable dedup.** Exposure is still deduped per process and now also durably
  per `(unit, experiment, group)` server-side, so repeated reads never
  double-count.

**BEHAVIOUR CHANGE.** Code that called `assign()` and relied on the exposure
firing without ever reading a param will no longer log one — read a param with
`get(...)` (or keep the existing read) to log it.

### Durable forced-but-gated overrides

The experiment resolver now honours durable **ID overrides** and **cohort/gate
overrides** delivered via the experiments blob. A matched override pins the unit
to its group **only if** the unit still passes targeting and isn't held out (it
is forced but still gated); ID overrides beat cohort overrides. This is net-new
resolution behaviour consumed from the blob — there is no new user-facing SDK
API. Running experiments are byte-identical (the new ordering rides
`hash_version: 3`).

## 0.15.0 — 2026-07-08

### Environment-derived network & telemetry (egress) defaults

The SDK is now **quiet by default outside production**. Two egress switches were
added, and both default **ON in production and OFF in every other environment**, so
an app that embeds the SDK never phones home from a dev machine or CI unless it
opts in.

- **`Shipeasy.options(key).isNetworkEnabled(boolean)`** — the master switch. When
  `false` the SDK is fully offline: rule fetch, `track`, exposure logging, `see()`
  reports **and** telemetry are all suppressed; reads resolve from overrides /
  seeded state / in-code defaults.
- **`Shipeasy.options(key).isTrackingEnabled(boolean)`** — per-evaluation usage
  telemetry only. Forced off whenever the network is disabled.
  `.disableTelemetry(boolean)` is now the back-compat inverse alias.

"Production" is resolved (new `isProductionEnv` helper) with this precedence:

1. A native runtime signal, in order — the `shipeasy.env` **system property**
   (`-Dshipeasy.env=...`), then env vars `SHIPEASY_ENV`, `APP_ENV`, `ENV`. Value
   `production`/`prod` (case-insensitive) ⇒ production; any other present value ⇒
   not production.
2. Otherwise the SDK's own `.env(...)` option (defaults to `"prod"`), so a real
   production deploy stays online by default while `.env("dev")` stays quiet.

An explicitly-passed `.isNetworkEnabled(...)` / `.isTrackingEnabled(...)` always
wins over the environment-derived default.

**BEHAVIOUR CHANGE.** Builds before 0.15.0 sent from every environment
unconditionally. To restore the old always-on behaviour on a non-production
deploy, set `SHIPEASY_ENV=production` (or pass `-Dshipeasy.env=production`), or
pass `.isNetworkEnabled(true)`.

## 0.14.0 — 2026-07-08

### BREAKING — experiments are now read by universe, not by name

The whole experiment read surface is replaced. A **universe is a mutual-exclusion
pool**: a unit is enrolled in **at most one** experiment in it, so you ask a
universe for an assignment instead of naming an experiment. `Engine.getExperiment`,
`Engine.logExposure`, `Client.getExperiment`, and `Client.logExposure` are
**removed**.

```java
// Before (removed):
ExperimentResult r = c.getExperiment("checkout_button", Map.of("color", "red"));
if (r.inExperiment && "green".equals(((Map<?,?>) r.params).get("color"))) { … }
c.logExposure("checkout_button");

// After:
Assignment a = c.universe("checkout").assign();               // Client binds the user
if ("green".equals(a.get("color", "red"))) { … }              // variant ?? universe default ?? fallback
// (exposure is auto-logged by assign() — no manual logExposure)
```

- **`universe(name).assign(user?)`** returns an `Assignment` (never throws):
  - `.name()` — the experiment the unit landed in, or `null` when not enrolled.
  - `.group()` — the assigned variant, or `null` when not enrolled.
  - `.enrolled()` — `== (group() != null)`.
  - `.get(field, fallback)` (and the typed `get(field, Class<T>, fallback)`) —
    resolves **variant override ?? universe default ?? fallback**. Works even when
    not enrolled (you get the universe default), because the universe now owns the
    param schema + defaults. On the bound `Client`, `universe(name).assign()` takes
    no user argument (it forwards the bound attributes); on the `Engine`,
    `universe(name).assign(user)` takes the user map.
- **Auto-exposure.** `assign()` logs a single exposure when the unit is enrolled,
  deduped per process (`uid:experiment:group`). The manual `logExposure` primitive
  is gone — reading *is* the exposure. No-op in test/snapshot mode.
- **Mutual exclusion (pooled assignment), per-experiment holdout gates, reserved
  headroom, and universe-default⊕variant param merge** are now honoured by local
  eval, matching the edge. Local eval reads the new optional experiment fields
  `holdoutGate`, `poolOffsetBp`, `poolSizeBp`, `reservedHeadroomBp`, `hashVersion`
  and the universe `param_schema`.
- The `evaluate()` SSR bootstrap payload now carries a top-level `universes`
  defaults map and a `universe` field per experiment entry, and each entry's
  `params` are the merged (universe-default ⊕ variant) params.

`overrideExperiment` (on `Engine` and the `Shipeasy` static) is kept as an
internal test seam — it now surfaces through `universe(name).assign()` when the
experiment exists in the loaded blob (it refines an experiment that lives in a
universe; it does not invent one in an empty universe).

Migration: replace each `getExperiment("<exp>", defaults)` with
`universe("<the experiment's universe>").assign()` and read fields via
`.get("field", fallbackFromDefaults)`; delete `logExposure` calls (exposure is
automatic).

## 0.13.0 — 2026-07-08

### Added

- **SDK self-monitoring for internal errors.** When the bound `Client`'s
  last-resort guard swallows an internal failure — a bug on Shipeasy's side, not
  the caller's — and returns the documented safe default, it now also reports
  that error to Shipeasy's own project so we can track and fix SDK bugs across
  every app the SDK runs in. This is a dedicated, baked-in destination (a public
  client-key ingest credential), entirely separate from your `see()` reporting:
  internal errors never land in your project or Errors tab. The report carries
  only the error itself plus a stable, deduped consequence (subject = the guarded
  operation, e.g. `Client.getFlag`) and is fire-and-forget — it can never slow
  down or break a read. On by default; opt out with
  `Shipeasy.options(apiKey).disableInternalErrorReporting(true)`. Test/offline
  mode never sends.

## 0.12.1 — 2026-07-07

### Fixed

- **Default API host now resolves.** The default base URL pointed at the
  unregistered domain `https://edge.shipeasy.dev`, so every `configure` fetch
  and every `getFlag`/`getConfig`/`getExperiment`/`track`/`see()` call failed
  with a DNS error unless `.baseUrl(...)` was set explicitly. Corrected to the
  real edge origin `https://api.shipeasy.ai` — the host the docs, CLI, and curl
  snippets already use. Explicit `.baseUrl(...)` overrides are unaffected.

## 0.12.0 — 2026-07-07

Fail-safe reads and a leveled `logLevel` option (uniform SDK contract, mirrors
`@shipeasy/sdk`).

### Added

- **`ai.shipeasy.LogLevel`** — a public enum `SILENT < ERROR < WARN < INFO < DEBUG`
  gating the SDK's own diagnostics. Set it with
  `Shipeasy.configure(Shipeasy.options(key).logLevel(LogLevel.INFO))`. Default is
  `WARN`; `null` resolves to `WARN`. The resolved level is mirrored into the
  static logging facade so the `See`/`Shipeasy` package-level log sites gate too.

### Changed

- **Runtime reads never throw into the caller.** `getFlag` / `getFlagDetail` /
  `getConfig` / `getExperiment` / `getKillswitch` (and the bound `Client`
  equivalents), plus `track` / `logExposure` / `see()`, now wrap their body in a
  defensive `try/catch(Throwable)`: any unexpected error is caught, logged at
  `ERROR` level, and the documented safe default is returned (`getFlag`→default,
  `getConfig`→default/null, `getExperiment`→not-enrolled control/defaultParams,
  `getKillswitch`→false, `track`/`logExposure`→void). Boot-time misconfiguration
  (`new Client(user)` before `configure`, `configureForOffline`,
  `new ShipeasyProvider()`, `Engine.init()`) still throws loudly.
- All internal diagnostic logging now routes through the leveled facade instead of
  logging unconditionally at `WARNING`.

## 0.11.0

Ship the generated OpenAPI **admin** client alongside the flags SDK.

### Added

- **`ai.shipeasy:shipeasy-admin-java`** — a NEW, separate, opt-in artifact (source
  under `./admin`): a generated (OpenAPI, okhttp + gson) client for the Shipeasy
  **admin** API (flags / experiments / configs / kill switches / metrics / errors
  / ops — full CRUD + reads). It ships as its own Maven artifact so this flags SDK
  (`ai.shipeasy:shipeasy`) keeps **zero** new runtime deps — consumers opt in with
  `ai.shipeasy:shipeasy-admin-java`. Mirrors the nested `admin` module pattern used
  by sdk-go/python. Generated via `openapi-generator` (see `apps/mobile` →
  `pnpm gen:clients java`).

## 0.10.0

The uniform SDK DX standard (experiment-platform doc 23). The documented surface
is now exactly `Shipeasy.configure()` (+ the test/offline siblings) and the bound
`new Client(user)`; the `Engine` stays public but undocumented.

### Added

- **`Shipeasy.configureForTesting(...)`** — no api key, zero network; seeds
  flags/configs/experiments overrides and registers the global engine so the bound
  `new Client(user)` reads them. **Replaces** prior config (unlike `configure`'s
  first-config-wins) so a test suite can reconfigure between cases.
- **`Shipeasy.configureForOffline(...)`** — evaluates the **real** rules from an
  in-memory snapshot or a JSON file, with overrides layered on top; also replaces
  prior config.
- **`Options.poll(true)`** — start the background poll internally (you never call
  `Engine.init()` yourself); the default is a one-shot fire-and-forget fetch.
  `Options` also gained `privateAttributes`/`stickyStore`.
- **Package-level statics** on `Shipeasy` so the docs never name the `Engine`:
  `overrideFlag` / `overrideConfig` / `overrideExperiment` / `clearOverrides`,
  `onChange`, `bootstrapScriptTag`, `i18nScriptTag` — delegating to the global.
- **`new ShipeasyProvider()`** global form — resolves the engine built by
  `Shipeasy.configure(...)`; the explicit `ShipeasyProvider(engine)` stays.
- **`ai.shipeasy.SkillInstaller`** — the opt-in installer
  (`java -cp shipeasy.jar ai.shipeasy.SkillInstaller install` / `print`) that
  copies the bundled agent skill (a classpath resource) into a consumer's project.

### Changed

- `getKillswitch(name, switchKey)` named-switch semantics: an **unconfigured**
  switch key now falls back to the kill switch's top-level value (cross-SDK
  contract) instead of returning false.
- `README.md` is now **generated** from `docs/` by `tools/GenReadme.java` (which
  also keeps the embedded skill resource in sync); CI enforces it. The docs were
  rewritten Engine-free around `configure()` + `Client`, with new `metrics/track`
  + `ops/see` snippet groups and specific placeholders.

## 0.9.0

- Add `track()`/`logExposure()` to the bound `Client` (experiments are now
  end-to-end Client-only; the `Engine` forms remain for advanced use). The
  bound `Client` already holds the resolved attribute map, so
  `client.track(event[, props])` derives the unit id from it (`user_id`, else
  `anonymous_id`) and `client.logExposure(experiment)` re-evaluates with the
  bound attributes — no user argument needed.

## 0.8.0

- **BREAKING — `Client` is now the lightweight, user-bound handle; the
  heavyweight client is renamed to `Engine`.** The class that owns the API key,
  HTTP, the blob cache, the poll timer, overrides, `track`, `see()` and the
  `forTesting`/`fromFile`/`fromSnapshot` factories is now `ai.shipeasy.Engine`
  (was `ai.shipeasy.Client`). Its public surface is otherwise unchanged — only
  the name. The `see()` default-engine wiring (last-constructed wins) now hooks
  off `Engine` construction via `See.setDefaultEngine(Engine)` (was
  `setDefaultClient`). Migration: replace `new Client(...)`/`Client.forTesting()`
  /`Client.fromSnapshot(...)` with the `Engine` equivalents, and
  `See.setDefaultClient` with `See.setDefaultEngine`.

- **New global `Shipeasy.configure(...)` + user-bound `new Client(user)`.** The
  primary flow is now two calls:

  ```java
  Shipeasy.configure(System.getenv("SHIPEASY_SERVER_KEY"));   // once, at startup
  boolean on = new Client(user).getFlag("new_checkout");      // per user/request
  ```

  - `Shipeasy.configure(String apiKey)` / `Shipeasy.configure(Shipeasy.Options)`
    builds **one** global `Engine` (first-config-wins idempotent), registers it
    as the `see()` default, and kicks off the one-shot fetch fire-and-forget.
    `Shipeasy.options(apiKey)` is a small builder (`.baseUrl`, `.env`,
    `.disableTelemetry`, `.attributes`).
  - `Shipeasy.Options.attributes(Function<Object, Map<String,Object>>)` is an
    optional transform from your own user object (any shape) to the Shipeasy
    attribute map. Default = identity (the user object IS the attribute map). The
    transform runs once, in the `Client` constructor.
  - The new lightweight `ai.shipeasy.Client` (`public Client(Object user)`)
    reads the global engine (throws `IllegalStateException` if `configure` was
    not called), applies the attributes transform once, binds the resulting
    attribute map, and exposes **user-argument-free** `getFlag(name)` /
    `getFlag(name, default)` / `getFlagDetail(name)` / `getConfig(name[,
    default])` / `getExperiment(name, defaultParams)` / `getKillswitch(name[,
    switchKey])`. It owns no HTTP/cache/timer — it forwards to the global engine
    with the bound attrs. Request-scoped `anonymous_id` (from `AnonIdFilter`/
    `AnonId`) is still merged by the engine at evaluation time.

- **New `Engine.getKillswitch(name[, switchKey])`** reading the `killswitches`
  blob (`{killed, switches}`) — whole-killswitch killed state, or a named
  per-key switch. `Engine.evaluate(user)` now emits the real `killswitches` map
  (boolean, or per-switch map) instead of an empty map, matching the browser
  bootstrap shape. The `VERSION` constant is corrected to track the published
  version.

## 0.7.0

- **SSR bootstrap script-tag helpers.** New `Client.evaluate(user)`
  batch-evaluate (every gate/config/experiment → a `{flags, configs,
  experiments, killswitches}` payload) plus `bootstrapScriptTag` and
  `i18nScriptTag` overloads, which emit the cross-platform declarative `<script>`
  tags carrying the SSR payload as `data-*` attributes. The static
  `se-bootstrap.js` loader hydrates `window.__SE_BOOTSTRAP` and writes the
  `__se_anon_id` cookie so the browser buckets identically to the server. **No
  SDK key is embedded** in the bootstrap tag.

## 0.6.0

- **`see()` structured error reporting.** Added the `see()` grammar mirroring
  `@shipeasy/sdk` (TS) and the Python SDK. Every handled exception documents its
  product *consequence*, not just its stack. Instance methods on `Client`:
  `see(Object problem)`, `seeViolation(String name)` and
  `controlFlowException(Throwable e)`; a package-level static facade `ai.shipeasy.See`
  (`See.see`, `See.violation`/`See.seeViolation`, `See.controlFlowException`)
  dispatches against the last-constructed `Client` (registered automatically in
  its constructor; `See.setDefaultClient(Client)` is the explicit setter). A
  global call before any client logs a warning and no-ops — it never throws.
  The fluent chain `see(e).causesThe("checkout").extras(Map.of(...)).to("use cached prices")`
  uses `to(outcome)` as the terminal (builds the wire event and fire-and-forgets
  the POST to `/collect` on the same scheduler as `track()`); `causesThe()` and
  `extras()` may be called in any order before `to()`, `extras()` merges, and
  `to()` is idempotent. `controlFlowException(e).because(reason)` marks the
  throwable expected (queryable via `ControlFlowChain.isExpected(e)`) and reports
  nothing. Events are `{type:"error", kind, error_type, message, stack?, subject,
  outcome, extras?, side:"server", env?, sdk_version, ts}` with the documented
  sanitization (≤20 keys, 200-char string values, drop null, keep
  String/finite-Number/Boolean), a per-process spam limiter (30s dedup, 25 cap),
  and private-attribute stripping. No-op in test/local mode like `track()`. Added
  `Client.VERSION` (`"0.6.0"`) as the single runtime source of `sdk_version`.

## Unreleased

- **OpenFeature provider.** Added `ai.shipeasy.openfeature.ShipeasyProvider`, an
  implementation of the OpenFeature server `dev.openfeature.sdk.FeatureProvider`
  contract that wraps a `Client`. Metadata name is `shipeasy`;
  `initialize()` calls `client.initOnce()`. Boolean evaluation routes to
  `getFlagDetail` and maps the Shipeasy reason onto OpenFeature
  (`RULE_MATCH→TARGETING_MATCH`, `DEFAULT→DEFAULT`, `OFF→DISABLED`,
  `OVERRIDE→STATIC`, `FLAG_NOT_FOUND→ERROR`+`FLAG_NOT_FOUND`,
  `CLIENT_NOT_READY→ERROR`+`PROVIDER_NOT_READY`); on an error code the default
  is returned. String/integer/double/object evaluation route to `getConfig`:
  absent → default with reason `DEFAULT`, wrong type → default with errorCode
  `TYPE_MISMATCH`, present + right type → value with reason `TARGETING_MATCH`.
  `targetingKey` becomes `user_id` and other context attributes are carried
  through for targeting. `dev.openfeature:sdk` is a `provided`-scope dependency
  — the consuming OpenFeature app supplies it, so it adds nothing to
  non-OpenFeature consumers. Mirrors the canonical
  `@shipeasy/sdk/openfeature-server` provider.
- **Private attributes.** Added `Client.privateAttributes(List<String>)` — a
  fluent setter naming attributes usable for targeting but never persisted in
  analytics (LD/Statsig `privateAttributes`). The server evaluates locally so
  private attrs never leave for evaluation at all; the only egress is
  `/collect`, and the listed keys are stripped from every outbound `track()`
  payload before it is POSTed. Mirrors `stripPrivate` in the canonical TS SDK.
- **Manual exposure (server).** Added `logExposure(String userId, String
  experimentName)` and an overload `logExposure(Map<String,Object> user, String
  experimentName)`. The server never auto-logs: this re-evaluates the experiment
  and, only when the user is enrolled, POSTs one
  `{type:"exposure", experiment, group, user_id, ts}` event to `/collect`. No-op
  in test mode or when the user isn't enrolled. Parity with the browser's
  auto-exposure.
- **Sticky bucketing (server).** Added a pluggable `StickyBucketStore`
  (`Map<String,StickyEntry> get(String unit)` / `void set(String unit, String
  exp, StickyEntry entry)`), the value type `StickyEntry(group, salt8)`, and an
  in-memory built-in `InMemoryStickyStore`. Supply one via
  `Client.stickyStore(store)`; absent ⇒ deterministic (fully backward
  compatible). Threaded into experiment eval after the holdout, before
  allocation: a stored entry for `(unit, exp)` whose `salt8` matches the
  experiment salt's 8-char prefix skips the allocation gate and returns the
  stored group with no re-pick (so a shrinking allocation keeps enrolled units
  in); a fresh pick is persisted; a salt mismatch or a missing stored group
  re-buckets and overwrites. Bucketing unit is the `pickIdentifier`-resolved
  identifier (honors `bucketBy`). Mirrors `StickyBucketStore` /
  `createInMemoryStickyStore` in the canonical TS SDK.
- **Per-experiment `bucketBy`.** Experiment evaluation now honors an optional
  `bucketBy` attribute (JSON `bucketBy`), bucketing on that user attribute (e.g.
  `company_id` to keep a whole org on one variant) instead of the individual.
  When set and the attribute is a non-empty string (or a number, stringified)
  it drives the holdout, allocation, and group hashes so all three agree;
  otherwise it falls back to `user_id ?? anonymous_id`. Mirrors `pickIdentifier`
  in the canonical core implementation.
- **Default values on `getFlag`/`getConfig`.** Added overloads
  `getFlag(name, user, defaultValue)` and `getConfig(name, defaultValue)`. The
  default is returned only when the value cannot be resolved (client not
  initialized, or the key is absent) — never when a flag evaluates to `false`.
- **Evaluation detail.** Added `FlagDetail` (`value()`/`reason()`) with reason
  constants (`OVERRIDE`, `CLIENT_NOT_READY`, `FLAG_NOT_FOUND`, `OFF`,
  `RULE_MATCH`, `DEFAULT`) and `getFlagDetail(name, user)`. The reason is
  computed at the SDK boundary without modifying the canonical `Eval.evalGate`;
  the "gate" usage beacon fires exactly once per call and never on `OVERRIDE`.
  `getFlag(name, user)` now delegates to `getFlagDetail(...).value()`.
- **Change listeners.** Added `onChange(Runnable)` returning a cancel
  `Runnable`. Listeners fire after a background poll applies new data (200, not
  304); never in local/test/snapshot mode. Each listener is invoked in a
  try/catch (logged on throw) and stored in a `CopyOnWriteArrayList`.
- **Offline file data source.** Added `Client.fromFile(path)` and
  `Client.fromSnapshot(flags, experiments)` — no-network clients backed by a
  captured `{ "flags": ..., "experiments": ... }` snapshot. Evaluations run the
  real eval against the snapshot; `override*` values apply on top.
- **Local-override test utility.** Added `Client.forTesting()` — a no-network,
  immediately-usable client (telemetry disabled, `init()`/`initOnce()`/`track()`
  are no-ops, no API key required). New override setters (also usable on a normal
  client) seed values for tests: `overrideFlag(name, value)`,
  `overrideConfig(name, value)`, `overrideExperiment(name, group, params)`, and
  `clearOverrides()`. An override always wins in `getFlag`/`getConfig`/
  `getExperiment`; `overrideExperiment` makes `getExperiment` return
  `new ExperimentResult(true, group, params)`. Overrides are stored in
  `ConcurrentHashMap`s to match the volatile-blob concurrency model.

## 0.3.0

- **Anonymous bucketing (`__se_anon_id`).** Added `AnonIdFilter`, a servlet
  `Filter` that mints the shared `__se_anon_id` first-party cookie for any
  request without one, and `AnonId` framework-agnostic primitives. Gate/
  experiment evaluations now default to the cookie id as `anonymous_id` (via a
  request `ThreadLocal`), so anonymous visitors bucket consistently across
  server renders and the browser with no per-call wiring. `jakarta.servlet-api`
  is a `provided` dependency (your container supplies it at runtime). Implements
  the cross-SDK contract in `18-identity-bucketing.md`.
- **Eval fix (no-unit gate rule).** A request with no `user_id`/`anonymous_id`
  now resolves a fully-rolled (100%) gate as **on** instead of always off; a
  fractional gate is still off until a stable unit exists. Matches the
  TypeScript reference SDK. Targeting rules are still evaluated first.

## 0.2.0

- Per-evaluation usage telemetry (fire-and-forget, on by default).

## 0.1.0

- Initial release: feature flags, configs, experiments, metric tracking.
