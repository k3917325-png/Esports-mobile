# TradeRank

Trading simulator (virtual $10,000 start, 90-day seasons, leaderboard) — Android app `com.sportsreward.app` (Play Store listing) + web app + admin panel.

| Kya | Kahan hai |
|---|---|
| **App (UI, chart, trading, leaderboard)** | `traderank-app/index.html` (GitHub Pages par host hota hai; update ke liye naya APK nahi chahiye) |
| **Admin panel** | `traderank-admin/index.html` (`admin.html` isi par redirect karta hai) |
| **Privacy Policy / Terms** | `traderank-app/legal.html` (`#privacy`, `#terms`) |
| **Android wrapper** (WebView, AdMob / Unity LevelPlay, offline page) | `app/` (Kotlin, flavors `lite` / `full`) |
| **Firestore rules** | `firestore.rules` (Firebase project `traderank-bb288`) |
| **Builds** | `.github/workflows/build-apk.yml` (test APK), `build-release-aab.yml` (signed Play AAB, `lite`) |

Purana GameNest Rewards code branch `gamenest-backup` mein safe hai.

Secrets (signed AAB): `RELEASE_KEYSTORE_PASSWORD`, `RELEASE_KEY_ALIAS`, `RELEASE_KEY_PASSWORD`. Variable: `ADMOB_APP_ID`.
Keystore (`*.jks`) kabhi repo mein commit mat karna.
