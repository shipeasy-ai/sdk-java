Render a translated label on the server with `Shipeasy.t()` — a missing key
returns the fallback (or the key), `{{var}}` placeholders are filled, and a numeric `count` picks
the plural form for the profile's locale.
Assumes `configure()` ran at startup — see Installation.

```java
import ai.shipeasy.Shipeasy;
import java.util.Map;

String cta   = Shipeasy.t("checkout.cta");                               // {{PROFILE}} profile
String items = Shipeasy.t("cart.items", Map.of("count", 3));             // cart.items.<plural form>
String ru    = Shipeasy.t("cart.items", Map.of("count", 3), "ru:prod");  // per-request profile
String subj  = Shipeasy.t("email.subject", "Welcome, {{name}}", Map.of("name", "Ada")); // fallback when missing

// Dates, numbers, money, lists and relative times in the same locale:
String total = Shipeasy.i18nFormat("ru:prod").currency(42.5, "EUR");     // "42,50 €"
```
