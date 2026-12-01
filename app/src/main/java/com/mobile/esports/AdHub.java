package com.mobile.esports;

import android.app.Activity;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;

import com.unity3d.mediation.*;
import com.unity3d.mediation.banner.*;
import com.unity3d.mediation.rewarded.*;
import com.unity3d.mediation.interstitial.*;

/**
 * Single ad source: Unity LevelPlay (mediation). Every other network (AdMob, AppLovin, Mintegral, Liftoff...) is
 * added INSIDE the LevelPlay dashboard + adapters, so no other SDK lives in this file.
 * Rewarded ad: only on the RP claim. Banner: pinned to the TOP of the screen (away from game buttons).
 * All calls must happen on the UI thread.
 */
class AdHub {
    interface Result { void done(String id, boolean ok); }

    private final Activity act;
    private final FrameLayout holder;
    private final Result cb;

    // ---- admin config (pushed from HTML) ----
    private boolean configured = false, on = true, lpOn = true, bannerOn = true, debug = false, consent = false;
    private String lpKey = "", lpRewardedId = "", lpBannerId = "", lpInterId = "";
    private boolean bannerWanted = false;
    private long lastRetry = 0;

    // ---- debug (admin toggle "Ad Debug Messages") ----
    private String lSt = "-";
    private void dbg(String m) { if (debug) try { android.widget.Toast.makeText(act, m, android.widget.Toast.LENGTH_LONG).show(); } catch (Throwable ignored) {} }
    private static String cut(String x) { x = x == null ? "" : x.replaceAll("\\s+", " "); return x.length() > 160 ? x.substring(0, 160) : x; }
    private void dbgDialog(String m) {
        if (!debug) return;
        try { new android.app.AlertDialog.Builder(act).setTitle("Ad debug").setMessage(m).setPositiveButton("OK", null).show(); } catch (Throwable ignored) {}
    }
    private long initAt = 0; private String bannerSt = "-"; private int bannerTries = 0;
    private String stat() { return "LevelPlay: " + lSt + "\nconfigured=" + configured + " on=" + on + " lpOn=" + lpOn + "\ninitStarted=" + lpInitStarted + " ready=" + lpReady + (initAt > 0 ? " (" + ((System.currentTimeMillis() - initAt) / 1000) + "s)" : "") + "\nbanner=" + bannerSt + " (wanted=" + bannerWanted + ")" + "\nrewardedAd ready=" + (lpAd != null && lpAd.isAdReady()); }

    // ---- LevelPlay state ----
    private boolean lpInitStarted = false, lpReady = false, lpBannerFailed = false, lpEarned = false;
    private LevelPlayRewardedAd lpAd; private String lpAdUnit = ""; private String lpPendingId;

    // ---- banner ----
    private View bannerView; private String bannerNet = "";

    AdHub(Activity act, FrameLayout holder, Result cb) { this.act = act; this.holder = holder; this.cb = cb; }

    // ================= config =================
    void consentGranted() { consent = true; apply(); }

    void configure(String json) {
        try {
            org.json.JSONObject o = new org.json.JSONObject(json);
            on = o.optBoolean("on", true);
            lpOn = o.optBoolean("unityOn", true);
            bannerOn = o.optBoolean("bannerOn", true);
            lpKey = plc(o.optString("lpKey", ""));
            lpRewardedId = plc(o.optString("lpRewarded", ""));
            lpBannerId = plc(o.optString("lpBanner", ""));
            lpInterId = plc(o.optString("lpInter", ""));
            debug = o.optBoolean("adDebug", false);
            configured = true;
        } catch (Exception e) { return; }
        apply();
    }

    void setBannerWanted(boolean w) { bannerWanted = w; updateBannerVisibility(); }

    private static String plc(String s) { return s.replaceAll("[^A-Za-z0-9_\\-]", ""); }

    private String appKey() { return lpKey.isEmpty() ? act.getString(R.string.levelplay_app_key) : lpKey; }
    private String rewardedUnit() { return lpRewardedId.isEmpty() ? act.getString(R.string.levelplay_rewarded_id) : lpRewardedId; }
    private String interUnitId() { return lpInterId.isEmpty() ? act.getString(R.string.levelplay_interstitial_id) : lpInterId; }
    private String bannerUnit() { return lpBannerId.isEmpty() ? act.getString(R.string.levelplay_banner_id) : lpBannerId; }

    private boolean lpUsable() { return on && lpOn && !appKey().isEmpty() && !rewardedUnit().isEmpty(); }

    /** Loads both up front so the fallback is ready the moment LevelPlay has no ad. */
    private void apply() {
        if (lpUsable()) initLevelPlay();
        refreshBanner();
    }

    private void retryAll() {
        long now = System.currentTimeMillis();
        if (now - lastRetry < 15000) return;
        lastRetry = now;
        lpBannerFailed = false;
        if (lpUsable()) { if (lpReady) loadLp(); else initLevelPlay(); }
    }

    // ================= rewarded =================
    void showRewarded(final String id) {
        if (lpUsable() && lpReady && lpAd != null && lpAd.isAdReady()) { dbg("Ad: LEVELPLAY"); showLp(id); return; }                       // 1) LevelPlay
        retryAll();
        if (lpUsable() && !lpInitStarted) initLevelPlay();
        waitForAd(id, 0);
    }

    /** The ad may still be starting up / loading: check every 500 ms for up to 10 s before giving up. */
    private void waitForAd(final String id, final int tries) {
        if (lpUsable() && lpReady && lpAd != null && lpAd.isAdReady()) { dbg("Ad: LEVELPLAY"); showLp(id); return; }
        if (tries >= 20) {
            dbgDialog("NO AD\n\n" + stat() + "\n\nLevelPlay key set=" + (!appKey().isEmpty()) + "\nrewarded unit=" + rewardedUnit() + "\nbanner unit=" + bannerUnit());
            retryAll();
            cb.done(id, false);
            return;
        }
        if (tries > 0 && tries % 6 == 0) { if (lpReady) loadLp(); else if (!lpInitStarted) initLevelPlay(); }
        new android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(() -> waitForAd(id, tries + 1), 500);
    }

    // ---------- LevelPlay ----------
    private void initLevelPlay() {
        if (lpInitStarted) { if (lpReady) loadLp(); return; }
        lpInitStarted = true; initAt = System.currentTimeMillis();
        new android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(() -> { if (!lpReady && lpInitStarted && lSt.equals("-")) { lSt = "init TIMEOUT (25s, no reply)"; lpInitStarted = false; } }, 25000);
        try {
            LevelPlayInitRequest req = new LevelPlayInitRequest.Builder(appKey()).build();
            LevelPlay.init(act.getApplicationContext(), req, new LevelPlayInitListener() {
                @Override public void onInitFailed(LevelPlayInitError error) { act.runOnUiThread(() -> { lSt = "init FAIL " + cut(String.valueOf(error)); lpInitStarted = false; lpBannerFailed = true; refreshBanner(); }); }
                @Override public void onInitSuccess(LevelPlayConfiguration configuration) { act.runOnUiThread(() -> { lSt = "init ok"; lpReady = true; loadLp(); refreshBanner(); }); }
            });
        } catch (Throwable t) { lpInitStarted = false; lSt = "init EXC " + cut(String.valueOf(t)); }
    }

    private void loadLp() {
        if (!lpReady) return;
        loadInter();
        try {
            if (lpAd == null || !rewardedUnit().equals(lpAdUnit)) {
                lpAdUnit = rewardedUnit();
                lpAd = new LevelPlayRewardedAd(lpAdUnit);
                lpAd.setListener(new LevelPlayRewardedAdListener() {
                    @Override public void onAdLoaded(LevelPlayAdInfo info) { lSt = "ad ready"; }
                    @Override public void onAdLoadFailed(LevelPlayAdError error) { lSt = "load FAIL " + cut(String.valueOf(error)); }
                    @Override public void onAdDisplayed(LevelPlayAdInfo info) {}
                    @Override public void onAdRewarded(LevelPlayReward reward, LevelPlayAdInfo info) { lpEarned = true; }
                    @Override public void onAdDisplayFailed(LevelPlayAdError error, LevelPlayAdInfo info) { act.runOnUiThread(() -> { lSt = "show FAIL " + cut(String.valueOf(error)); lpResult(false); loadLp(); }); }
                    @Override public void onAdClicked(LevelPlayAdInfo info) {}
                    @Override public void onAdClosed(LevelPlayAdInfo info) { act.runOnUiThread(() -> { lpResult(lpEarned); lpEarned = false; loadLp(); }); }
                    @Override public void onAdInfoChanged(LevelPlayAdInfo info) {}
                });
            }
            if (!lpAd.isAdReady()) lpAd.loadAd();
        } catch (Throwable t) { lSt = "load EXC " + cut(String.valueOf(t)); }
    }

    private void lpResult(boolean ok) { String id = lpPendingId; lpPendingId = null; if (id != null) cb.done(id, ok); }

    private void showLp(final String id) { lpPendingId = id; lpEarned = false; try { lpAd.showAd(act); } catch (Throwable t) { lpResult(false); } }


    // ================= interstitial (shown by the app's bottom bar, at most once every N minutes) =================
    private LevelPlayInterstitialAd interAd; private String interUnit = ""; private volatile boolean interReady = false;

    boolean interReady() { return interReady; }

    private void loadInter() {
        if (!lpUsable() || !lpReady || interUnitId().isEmpty()) return;
        try {
            if (interAd == null || !interUnitId().equals(interUnit)) {
                interUnit = interUnitId(); interReady = false;
                interAd = new LevelPlayInterstitialAd(interUnit);
                interAd.setListener(new LevelPlayInterstitialAdListener() {
                    @Override public void onAdLoaded(LevelPlayAdInfo info) { interReady = true; }
                    @Override public void onAdLoadFailed(LevelPlayAdError error) { interReady = false; }
                    @Override public void onAdDisplayed(LevelPlayAdInfo info) {}
                    @Override public void onAdDisplayFailed(LevelPlayAdError error, LevelPlayAdInfo info) { interReady = false; act.runOnUiThread(() -> loadInter()); }
                    @Override public void onAdClicked(LevelPlayAdInfo info) {}
                    @Override public void onAdClosed(LevelPlayAdInfo info) { interReady = false; act.runOnUiThread(() -> loadInter()); }
                    @Override public void onAdInfoChanged(LevelPlayAdInfo info) {}
                });
            }
            if (!interAd.isAdReady()) interAd.loadAd(); else interReady = true;
        } catch (Throwable t) { interReady = false; }
    }

    void showInterstitial() {
        try {
            if (interAd != null && interAd.isAdReady()) { interReady = false; interAd.showAd(act); }
            else loadInter();
        } catch (Throwable ignored) {}
    }

    // ================= banner =================
    /** LevelPlay banner only (other networks are mediated inside LevelPlay). */
    private String bannerNetwork() {
        if (configured && bannerOn && lpUsable() && lpReady && !bannerUnit().isEmpty() && !lpBannerFailed) return "levelplay";   // never before the admin config arrived
        return "";
    }

    private void refreshBanner() {
        String want = bannerNetwork();
        if (want.equals(bannerNet) && (bannerView != null || want.isEmpty())) { updateBannerVisibility(); return; }
        removeBanner();
        if ("loaded".equals(bannerSt)) bannerSt = "-";
        bannerNet = want;
        dbg("Banner: " + (want.isEmpty() ? "NONE" : want.toUpperCase()));
        if (want.isEmpty()) { updateBannerVisibility(); return; }
        try {
            if ("levelplay".equals(want)) {
                LevelPlayBannerAdView.Config cfg = new LevelPlayBannerAdView.Config.Builder().setAdSize(LevelPlayAdSize.BANNER).build();
                LevelPlayBannerAdView b = new LevelPlayBannerAdView(act, bannerUnit(), cfg);
                b.setBannerListener(new LevelPlayBannerAdViewListener() {
                    @Override public void onAdLoaded(LevelPlayAdInfo info) { act.runOnUiThread(() -> { bannerSt = "loaded"; bannerTries = 0; dbg("Banner loaded"); updateBannerVisibility(); }); }
                    @Override public void onAdLoadFailed(LevelPlayAdError error) { act.runOnUiThread(() -> {
                        bannerSt = "FAIL " + cut(String.valueOf(error)); dbg("Banner " + bannerSt);
                        lpBannerFailed = true; refreshBanner();
                        if (bannerTries++ < 6) new android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(() -> { lpBannerFailed = false; refreshBanner(); }, 20000);
                    }); }
                    @Override public void onAdDisplayed(LevelPlayAdInfo info) {}
                    @Override public void onAdDisplayFailed(LevelPlayAdInfo info, LevelPlayAdError error) {}
                    @Override public void onAdClicked(LevelPlayAdInfo info) {}
                    @Override public void onAdExpanded(LevelPlayAdInfo info) {}
                    @Override public void onAdCollapsed(LevelPlayAdInfo info) {}
                    @Override public void onAdLeftApplication(LevelPlayAdInfo info) {}
                });
                holder.addView(b, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.CENTER_HORIZONTAL));
                b.loadAd(); bannerView = b;
            }
        } catch (Throwable e) { bannerView = null; lpBannerFailed = true; }
        updateBannerVisibility();
    }

    private void removeBanner() {
        try { if (bannerView instanceof LevelPlayBannerAdView) ((LevelPlayBannerAdView) bannerView).destroy(); } catch (Throwable ignored) {}
        holder.removeAllViews(); bannerView = null; bannerNet = "";
    }

    private android.widget.TextView dbgStrip;

    /** Why there is no banner right now (shown in the debug strip). */
    private String bannerWhy() {
        if (!bannerOn) return "OFF (admin Banner switch)";
        if (!on) return "OFF (admin Ads master switch)";
        if (!lpOn) return "OFF (admin LevelPlay switch)";
        if (!lpReady) return "waiting for LevelPlay init (" + lSt + ")";
        if (bannerUnit().isEmpty()) return "no banner unit id";
        return "-".equals(bannerSt) ? (bannerView != null ? "loading..." : "not started") : bannerSt;
    }

    private void updateBannerVisibility() {
        boolean loaded = "loaded".equals(bannerSt) && bannerView != null;
        boolean strip = debug && bannerWanted && !loaded;
        try {
            if (strip) {
                if (dbgStrip == null) {
                    dbgStrip = new android.widget.TextView(act);
                    dbgStrip.setTextColor(0xFFFFFFFF); dbgStrip.setBackgroundColor(0xCC7F1D1D); dbgStrip.setTextSize(11); dbgStrip.setPadding(16, 8, 16, 8);
                }
                dbgStrip.setText("📢 Banner: " + bannerWhy() + "\nunit=" + bannerUnit() + " tries=" + bannerTries);
                if (dbgStrip.getParent() == null) holder.addView(dbgStrip, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT));
            } else if (dbgStrip != null && dbgStrip.getParent() != null) {
                holder.removeView(dbgStrip);
            }
        } catch (Throwable ignored) {}
        holder.setVisibility(bannerWanted && (bannerView != null || strip) ? View.VISIBLE : View.GONE);
    }

    void pause() {}
    void resume() {}
    void destroy() { removeBanner(); }
}
