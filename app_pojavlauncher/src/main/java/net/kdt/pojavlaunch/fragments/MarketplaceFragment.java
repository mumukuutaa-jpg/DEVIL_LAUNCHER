package net.kdt.pojavlaunch.fragments;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.provider.DocumentsContract;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.OnBackPressedCallback;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.fragment.app.Fragment;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.firebase.database.ValueEventListener;

import net.kdt.pojavlaunch.R;
import net.kdt.pojavlaunch.Tools;
import net.kdt.pojavlaunch.UiMotion;
import net.kdt.pojavlaunch.marketplace.FirebaseMarketplaceRepository;
import net.kdt.pojavlaunch.marketplace.PvpPresetCatalog;
import net.kdt.pojavlaunch.prefs.LauncherPreferences;
import net.kdt.pojavlaunch.remote.FirebaseSocialManager;
import net.kdt.pojavlaunch.theme.ThemeManager;
import net.kdt.pojavlaunch.ui.DailyRewardsDialog;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.InputStream;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * DEVIL LAUNCHER PRO v1.0.7 — Marketplace 2.0.
 *
 * <p>Flat matte obsidian/crimson market with four categories (Controls,
 * Cursors, Themes, Modpacks), live search, Most Downloaded / Newest sorting,
 * star ratings and the curated 1-tap PvP control presets (Sword, NethPot,
 * Mace, UHC) + PvP modpack optimization card. The Coin Shop stays available
 * from the header and community layouts remain fully compatible with the
 * existing {@code market_layouts} + {@code layout_installs} Firebase nodes.</p>
 */
public class MarketplaceFragment extends Fragment {

    public static final String TAG = "MarketplaceFragment";
    public static final String ARG_TAB = "marketplace_tab";
    public static final int TAB_CONTROLS = 0;
    public static final int TAB_SHOP = 1;

    private static final int CAT_CONTROLS = 0;
    private static final int CAT_CURSORS = 1;
    private static final int CAT_THEMES = 2;
    private static final int CAT_MODPACKS = 3;

    private static final int CARD_HEADER = 0;
    private static final int CARD_PRESET = 1;
    private static final int CARD_LAYOUT = 2;
    private static final int CARD_THEME = 3;
    private static final int CARD_CURSOR = 4;
    private static final int CARD_MODPACK_OPT = 5;

    private static final SimpleDateFormat TIME_FORMAT =
            new SimpleDateFormat("dd MMM yyyy", Locale.US);

    private FirebaseSocialManager.Identity mIdentity;
    private String mUid = "";
    private String mDisplayName = "Player";

    private View mPaneMarket, mPaneShop, mControlsTools;
    private TextView mBalance, mPreviewName, mPreviewHint, mEmpty, mSortBtn, mShopBtn;
    private TextView mWatermarkButton;
    private boolean mWatermarkOwned, mWatermarkPending;
    private boolean mCosmeticsLoaded, mCosmeticPending;
    private TextView mCatControls, mCatCursors, mCatThemes, mCatModpacks;
    private EditText mCodeInput, mSearchInput;
    private RecyclerView mMarketRecycler, mColorsRecycler;
    private MarketAdapter mMarketAdapter;
    private ColorAdapter mColorAdapter;

    private final List<FirebaseMarketplaceRepository.MarketLayout> mLayouts = new ArrayList<>();
    private long mCoins = 0L;
    private Set<String> mOwned = new HashSet<>();
    private String mActiveColor = null;
    private String mPreviewKey = null;
    private FirebaseMarketplaceRepository.MarketLayout mSelectedLayout;
    private String mQuery = "";
    private boolean mSortNewest = false;
    private int mCategory = CAT_CONTROLS;
    private boolean mShopMode = false;

    private ValueEventListener mProfileListener, mLayoutsListener;

    private final ActivityResultLauncher<String[]> mJsonPicker =
            registerForActivityResult(new ActivityResultContracts.OpenDocument(), this::onJsonPicked);

    public MarketplaceFragment() {
        super(R.layout.fragment_marketplace);
    }

    @Override
    public void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        try {
            mIdentity = FirebaseMarketplaceRepository.identity(requireContext());
            mUid = mIdentity.uid;
            mDisplayName = TextUtils.isEmpty(mIdentity.displayName())
                    ? "Player" : mIdentity.displayName();
        } catch (Throwable ignored) {
            mIdentity = null;
        }
        requireActivity().getOnBackPressedDispatcher().addCallback(this,
                new OnBackPressedCallback(true) {
                    @Override public void handleOnBackPressed() { navigateHome(); }
                });
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);

        mPaneMarket = view.findViewById(R.id.mk_pane_market);
        mPaneShop = view.findViewById(R.id.mk_pane_shop);
        mControlsTools = view.findViewById(R.id.mk_controls_tools);
        mBalance = view.findViewById(R.id.mk_balance);
        mWatermarkButton = view.findViewById(R.id.mk_watermark_unlock);
        mWatermarkButton.setOnClickListener(v -> confirmWatermarkPurchase());
        updateWatermarkButton();
        mPreviewName = view.findViewById(R.id.mk_preview_name);
        mPreviewHint = view.findViewById(R.id.mk_preview_hint);
        mEmpty = view.findViewById(R.id.mk_layouts_empty);
        mSortBtn = view.findViewById(R.id.mk_sort_btn);
        mShopBtn = view.findViewById(R.id.mk_shop_btn);
        mCatControls = view.findViewById(R.id.mk_cat_controls);
        mCatCursors = view.findViewById(R.id.mk_cat_cursors);
        mCatThemes = view.findViewById(R.id.mk_cat_themes);
        mCatModpacks = view.findViewById(R.id.mk_cat_modpacks);
        mCodeInput = view.findViewById(R.id.mk_code_input);
        mSearchInput = view.findViewById(R.id.mk_search_input);
        mMarketRecycler = view.findViewById(R.id.mk_market_recycler);
        mColorsRecycler = view.findViewById(R.id.mk_colors_recycler);

        View back = view.findViewById(R.id.mk_back);
        View daily = view.findViewById(R.id.mk_daily_btn);
        View redeem = view.findViewById(R.id.mk_redeem_btn);
        View upload = view.findViewById(R.id.mk_upload_btn);
        View importLocal = view.findViewById(R.id.mk_import_btn);
        View export = view.findViewById(R.id.mk_export_btn);
        UiMotion.pressFeedback(back, daily, redeem, upload, importLocal, export,
                mSortBtn, mShopBtn, mCatControls, mCatCursors, mCatThemes, mCatModpacks);

        if (back != null) back.setOnClickListener(v -> navigateHome());
        if (daily != null) daily.setOnClickListener(v ->
                DailyRewardsDialog.show(requireActivity(), () -> setShopMode(true)));
        if (mShopBtn != null) mShopBtn.setOnClickListener(v -> setShopMode(!mShopMode));
        if (redeem != null) redeem.setOnClickListener(v -> redeemCode());
        if (upload != null) upload.setOnClickListener(v ->
                mJsonPicker.launch(new String[]{"application/json", "text/plain", "*/*"}));
        if (importLocal != null) importLocal.setOnClickListener(v ->
                mJsonPicker.launch(new String[]{"application/json", "text/plain", "*/*"}));
        if (export != null) export.setOnClickListener(v -> exportJson());

        if (mCatControls != null) mCatControls.setOnClickListener(v -> selectCategory(CAT_CONTROLS));
        if (mCatCursors != null) mCatCursors.setOnClickListener(v -> selectCategory(CAT_CURSORS));
        if (mCatThemes != null) mCatThemes.setOnClickListener(v -> selectCategory(CAT_THEMES));
        if (mCatModpacks != null) mCatModpacks.setOnClickListener(v -> selectCategory(CAT_MODPACKS));

        if (mSortBtn != null) mSortBtn.setOnClickListener(v -> {
            mSortNewest = !mSortNewest;
            mSortBtn.setText(mSortNewest ? "SORT: NEWEST" : "SORT: MOST DOWNLOADED");
            rebuildCards();
        });

        if (mSearchInput != null) {
            mSearchInput.addTextChangedListener(new TextWatcher() {
                @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
                @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                    mQuery = s == null ? "" : s.toString().trim().toLowerCase(Locale.ROOT);
                    rebuildCards();
                }
                @Override public void afterTextChanged(Editable s) {}
            });
        }

        mMarketRecycler.setLayoutManager(new LinearLayoutManager(requireContext()));
        mMarketRecycler.setHasFixedSize(false);
        mMarketRecycler.setItemViewCacheSize(12);
        mMarketRecycler.setItemAnimator(null);
        mMarketAdapter = new MarketAdapter();
        mMarketRecycler.setAdapter(mMarketAdapter);

        mColorsRecycler.setLayoutManager(new LinearLayoutManager(requireContext()));
        mColorsRecycler.setHasFixedSize(true);
        mColorsRecycler.setItemViewCacheSize(10);
        mColorsRecycler.setItemAnimator(null);
        mColorAdapter = new ColorAdapter();
        mColorsRecycler.setAdapter(mColorAdapter);

        if (mPreviewName != null) mPreviewName.setText(mDisplayName);
        applyPreviewColor(mActiveColor);

        Bundle args = getArguments();
        int tab = args == null ? TAB_CONTROLS : args.getInt(ARG_TAB, TAB_CONTROLS);
        if (tab == TAB_SHOP) setShopMode(true);
        else selectCategory(CAT_CONTROLS);
        bindLiveData();
    }

    @Override
    public void onDestroyView() {
        if (mProfileListener != null && !TextUtils.isEmpty(mUid)) {
            FirebaseMarketplaceRepository.removeProfileListener(mUid, mProfileListener);
            mProfileListener = null;
        }
        if (mLayoutsListener != null) {
            FirebaseMarketplaceRepository.removeLayoutsListener(mLayoutsListener);
            mLayoutsListener = null;
        }
        mMarketRecycler = null;
        mColorsRecycler = null;
        mWatermarkButton = null;
        super.onDestroyView();
    }

    private void navigateHome() {
        if (!isAdded()) return;
        Tools.swapFragment(requireActivity(), LauncherHomeFragment.class, "ROOT_HOME", null);
    }

    // ───────────────────────────── navigation ─────────────────────────────

    private void setShopMode(boolean shop) {
        mShopMode = shop;
        if (mPaneMarket != null) mPaneMarket.setVisibility(shop ? View.GONE : View.VISIBLE);
        if (mPaneShop != null) mPaneShop.setVisibility(shop ? View.VISIBLE : View.GONE);
        if (mShopBtn != null) {
            mShopBtn.setText(shop ? "MARKET" : "SHOP");
            mShopBtn.setTextColor(shop ? 0xFFE50914 : 0xFFF4F4F5);
        }
    }

    private void selectCategory(int category) {
        mCategory = category;
        setShopMode(false);
        TextView[] cats = {mCatControls, mCatCursors, mCatThemes, mCatModpacks};
        for (int i = 0; i < cats.length; i++) {
            TextView tv = cats[i];
            if (tv == null) continue;
            boolean active = i == category;
            tv.setSelected(active);
            tv.setTextColor(active ? 0xFFF4F4F5 : 0xFF9CA3AF);
            tv.setAlpha(active ? 1f : 0.82f);
        }
        if (mControlsTools != null) {
            mControlsTools.setVisibility(category == CAT_CONTROLS ? View.VISIBLE : View.GONE);
        }
        rebuildCards();
    }

    // ───────────────────────────── live data ─────────────────────────────

    private void bindLiveData() {
        if (mIdentity == null || TextUtils.isEmpty(mUid)) {
            toast("Offline: player identity unavailable");
            rebuildCards();
            return;
        }
        FirebaseMarketplaceRepository.ensureProfile(mIdentity, null);

        mProfileListener = FirebaseMarketplaceRepository.observeProfile(mUid,
                new FirebaseMarketplaceRepository.ProfileListener() {
                    @Override public void onProfile(long coins, @NonNull Set<String> owned,
                                                    @Nullable String active, boolean watermarkRemoved, @NonNull Set<String> cosmetics) {
                        if (!isAdded()) return;
                        mCoins = coins;
                        mOwned = owned;
                        mActiveColor = active;
                        mWatermarkOwned = watermarkRemoved;
                        mCosmeticsLoaded = true;
                        net.kdt.pojavlaunch.marketplace.CosmeticEntitlements.accept(mUid, cosmetics);
                        rebuildCards();
                        net.kdt.pojavlaunch.recorder.RecorderManager.cacheWatermarkEntitlement(
                                requireContext().getApplicationContext(), mUid, watermarkRemoved);
                        updateWatermarkButton();
                        if (mBalance != null) {
                            mBalance.setText(String.format(Locale.US, "%,d", coins) + " COINS");
                        }
                        if (mPreviewKey == null) applyPreviewColor(active);
                        if (mColorAdapter != null) {
                            mColorAdapter.setEquipped(active);
                            mColorAdapter.refresh();
                        }
                    }

                    @Override public void onError(@NonNull String message) {
                        if (isAdded()) toast("Wallet offline: " + message);
                    }
                });

        mLayoutsListener = FirebaseMarketplaceRepository.observeLayouts(
                new FirebaseMarketplaceRepository.LayoutsListener() {
                    @Override public void onLayouts(@NonNull List<FirebaseMarketplaceRepository.MarketLayout> layouts) {
                        if (!isAdded()) return;
                        mLayouts.clear();
                        mLayouts.addAll(layouts);
                        rebuildCards();
                    }

                    @Override public void onError(@NonNull String message) {
                        if (isAdded()) {
                            toast("Market offline: " + message);
                            rebuildCards();
                        }
                    }
                });
    }

    private void applyPreviewColor(@Nullable String key) {
        if (mPreviewName == null) return;
        mPreviewKey = key;
        Integer argb = FirebaseMarketplaceRepository.colorArgb(key);
        mPreviewName.setTextColor(argb == null ? 0xFFF4F4F5 : argb);
        FirebaseMarketplaceRepository.ShopColor c = FirebaseMarketplaceRepository.colorByKey(key);
        if (mPreviewHint != null) {
            mPreviewHint.setText(c == null ? "No name color equipped" : "Equipped: " + c.label);
        }
    }

    // ───────────────────────────── card building ─────────────────────────────

    private static final class CursorPreset {
        final String id, name, description;
        final int glowColor, glowRadius, scale, opacity;
        final float rating;
        CursorPreset(String id, String name, String description, int glowColor,
                     int glowRadius, int scale, int opacity, float rating) {
            this.id = id; this.name = name; this.description = description;
            this.glowColor = glowColor; this.glowRadius = glowRadius;
            this.scale = scale; this.opacity = opacity; this.rating = rating;
        }
    }

    private static final CursorPreset[] CURSOR_PRESETS = {
            new CursorPreset("crimson", "Crimson Reticle", "Sharp red glow around the classic pointer — built for PvP.",
                    0xFFE50914, 6, 100, 100, 5.0f),
            new CursorPreset("ice", "Obsidian Ice Glow", "Cool cyan halo with a slightly larger hit-friendly cursor.",
                    0xFF38BDF8, 8, 108, 100, 4.9f),
            new CursorPreset("violet", "Cyber Violet Pulse", "Violet neon glow tuned for dark themes.",
                    0xFFA855F7, 7, 100, 100, 4.8f),
            new CursorPreset("emerald", "Emerald Precision", "Thin emerald outline with crisp visibility.",
                    0xFF10B981, 5, 96, 100, 4.7f)
    };

    private static final class MarketCard {
        int type;
        String badge = "", title = "", subtitle = "", meta = "", ratingText = "";
        boolean ratingEmpty = true;
        int accentColor = 0xFFE50914;
        boolean primaryEnabled = true;
        String primaryLabel = "", secondaryLabel = "";
        PvpPresetCatalog.Preset preset;
        ThemeManager.Preset theme;
        CursorPreset cursor;
        FirebaseMarketplaceRepository.MarketLayout layout;
    }

    private void rebuildCards() {
        if (mMarketAdapter == null || !isAdded()) return;
        List<MarketCard> cards = new ArrayList<>();
        String q = mQuery;

        if (mCategory == CAT_CONTROLS) {
            cards.add(section("PVP CONTROL PRESETS", "1-TAP · SWORD · NETHPOT · MACE · UHC"));
            for (PvpPresetCatalog.Preset p : PvpPresetCatalog.all()) {
                if (!matches(q, p.name, p.tagline, p.description, "pvp preset control")) continue;
                MarketCard c = new MarketCard();
                c.type = CARD_PRESET;
                c.badge = "CONTROL PRESET";
                c.title = p.name + " PvP Preset";
                c.subtitle = p.tagline + " — " + p.description;
                c.meta = "Curated · 1-tap import · " + (PvpPresetCatalog.isPresetActive(p.id) ? "ACTIVE" : "Ready");
                c.ratingText = "CURATED";
                c.ratingEmpty = true;
                c.accentColor = p.accentColor;
                c.primaryLabel = PvpPresetCatalog.isPresetActive(p.id) ? "RE-APPLY" : "APPLY";
                c.secondaryLabel = "";
                c.preset = p;
                cards.add(c);
            }
            cards.add(section("COMMUNITY CONTROLS", ""));
            appendCommunityLayouts(cards, "Controls", q);
        } else if (mCategory == CAT_CURSORS) {
            cards.add(section("CURSOR PACKS", "TAP APPLY · OR OPEN CURSOR STUDIO"));
            for (CursorPreset p : CURSOR_PRESETS) {
                if (!matches(q, p.name, p.description, "cursor pointer crosshair")) continue;
                MarketCard c = new MarketCard();
                c.type = CARD_CURSOR;
                c.badge = "CURSOR PACK";
                c.title = p.name;
                c.subtitle = p.description;
                boolean ownsCursor = net.kdt.pojavlaunch.marketplace.CursorEntitlement.canEquip(requireContext());
                c.meta = ownsCursor ? "OWNED · Studio and all cursor presets"
                        : "LOCKED · bundle: 20,000 coins";
                c.ratingText = "CURATED";
                c.ratingEmpty = true;
                c.accentColor = p.glowColor;
                c.primaryLabel = mCosmeticPending ? "PENDING" : !mCosmeticsLoaded ? "CHECKING" : ownsCursor ? "APPLY" : "BUY";
                c.primaryEnabled = mCosmeticsLoaded && !mCosmeticPending;
                c.secondaryLabel = "STUDIO";
                c.cursor = p;
                cards.add(c);
            }

        } else if (mCategory == CAT_THEMES) {
            cards.add(section("LAUNCHER THEMES", "MANUAL SWITCH · PERSISTED LOCALLY"));
            String selectedId = ThemeManager.getSelectedPreset().id;
            for (ThemeManager.Preset p : ThemeManager.PRESETS) {
                if (!matches(q, p.name, p.id, "theme accent dark")) continue;
                MarketCard c = new MarketCard();
                c.type = CARD_THEME;
                c.badge = "LAUNCHER THEME";
                c.title = p.name;
                c.subtitle = "Flat matte dark surfaces with a dedicated accent — switch manually at any time.";
                boolean freeTheme = "default_crimson".equals(p.id);
                boolean ownsTheme = ThemeManager.canApplyPreset(requireContext(), p);
                c.meta = freeTheme ? "FREE · manual selection"
                        : ownsTheme ? "OWNED · manual selection" : "LOCKED · 20,000 coins";
                c.ratingText = "CURATED";
                c.ratingEmpty = true;
                c.accentColor = p.accentColor;
                c.primaryLabel = mCosmeticPending ? "PENDING" : !freeTheme && !mCosmeticsLoaded ? "CHECKING"
                        : !ownsTheme ? "BUY" : p.id.equals(selectedId) ? "ACTIVE ✓" : "APPLY";
                c.primaryEnabled = !mCosmeticPending && (freeTheme || mCosmeticsLoaded);
                c.secondaryLabel = "";
                c.theme = p;
                cards.add(c);
            }

        } else {
            cards.add(section("PVP MODPACK · 1-TAP OPTIMIZE", "CURATED PERFORMANCE STACK"));
            if (matches(q, "pvp modpack optimize sodium lithium ferritecore krypton", "modpack")) {
                MarketCard c = new MarketCard();
                c.type = CARD_MODPACK_OPT;
                c.badge = "PVP OPTIMIZATION";
                c.title = "PvP optimization guide";
                c.subtitle = "Recommended mods are not installed by this guide. "
                        + "One tap enables the launcher PERFORMANCE mode without touching your renderer or JVM flags.";
                c.meta = "1-tap optimize · " + (PvpPresetCatalog.isOptimized() ? "OPTIMIZED ✓" : "Not applied");
                c.ratingText = "CURATED";
                c.ratingEmpty = true;
                c.accentColor = 0xFFF59E0B;
                c.primaryLabel = PvpPresetCatalog.isOptimized() ? "OPTIMIZED ✓" : "OPTIMIZE";
                c.secondaryLabel = "INFO";
                cards.add(c);
            }

        }

        // Drop empty section headers when there is nothing in that section.
        List<MarketCard> compact = new ArrayList<>();
        for (int i = 0; i < cards.size(); i++) {
            MarketCard c = cards.get(i);
            if (c.type == CARD_HEADER) {
                boolean hasContent = false;
                for (int j = i + 1; j < cards.size(); j++) {
                    if (cards.get(j).type == CARD_HEADER) break;
                    hasContent = true;
                    break;
                }
                if (!hasContent) continue;
            }
            compact.add(c);
        }
        boolean empty = compact.isEmpty();
        if (mEmpty != null) mEmpty.setVisibility(empty ? View.VISIBLE : View.GONE);
        if (mMarketRecycler != null) mMarketRecycler.setVisibility(empty ? View.GONE : View.VISIBLE);
        mMarketAdapter.submit(compact);
    }

    private void appendCommunityLayouts(@NonNull List<MarketCard> cards,
                                        @NonNull String category,
                                        @NonNull String query) {
        List<FirebaseMarketplaceRepository.MarketLayout> filtered = new ArrayList<>();
        for (FirebaseMarketplaceRepository.MarketLayout l : mLayouts) {
            String cat = FirebaseMarketplaceRepository.normalizeCategory(l.category);
            if (!cat.equalsIgnoreCase(category)) continue;
            if (!matches(query, l.title, l.authorName, l.tag, l.category)) continue;
            filtered.add(l);
        }
        Collections.sort(filtered, (a, b) -> mSortNewest
                ? Long.compare(b.createdAt, a.createdAt)
                : Long.compare(b.downloadCount, a.downloadCount));
        if (filtered.isEmpty()) return;
        if (cards.isEmpty() || cards.get(cards.size() - 1).type != CARD_HEADER) {
            cards.add(section(category.toUpperCase(Locale.US) + " · COMMUNITY", ""));
        }
        for (FirebaseMarketplaceRepository.MarketLayout l : filtered) {
            MarketCard c = new MarketCard();
            c.type = CARD_LAYOUT;
            c.badge = category.toUpperCase(Locale.US) + " · COMMUNITY";
            c.title = l.title;
            c.subtitle = "by " + (TextUtils.isEmpty(l.authorName) ? "Unknown author"
                    : FirebaseSocialManager.displayNameWithoutTag(l.authorName));
            String when = l.createdAt > 0L ? TIME_FORMAT.format(new Date(l.createdAt)) : "recently";
            c.meta = l.tag + " · " + l.downloadCount + " installs · " + when;
            if (l.rating > 0.0 && l.ratingCount > 0L) {
                c.ratingText = String.format(Locale.US, "★ %.1f (%d)", l.rating, l.ratingCount);
                c.ratingEmpty = false;
            } else if (l.rating > 0.0) {
                c.ratingText = String.format(Locale.US, "★ %.1f", l.rating);
                c.ratingEmpty = false;
            } else {
                c.ratingText = "NOT RATED";
                c.ratingEmpty = true;
            }
            c.primaryLabel = "INSTALL";
            c.secondaryLabel = "CODE";
            c.layout = l;
            cards.add(c);
        }
    }

    private static MarketCard section(@NonNull String title, @NonNull String subtitle) {
        MarketCard c = new MarketCard();
        c.type = CARD_HEADER;
        c.title = title;
        c.subtitle = subtitle;
        return c;
    }

    private static boolean matches(@NonNull String query, @Nullable String... fields) {
        if (TextUtils.isEmpty(query)) return true;
        for (String f : fields) {
            if (f != null && f.toLowerCase(Locale.ROOT).contains(query)) return true;
        }
        return false;
    }

    private boolean isCursorActive(@NonNull CursorPreset p) {
        try {
            android.content.SharedPreferences sp = LauncherPreferences.DEFAULT_PREF;
            if (sp == null) return false;
            return p.id.equals(sp.getString("market_cursor_preset", ""))
                    && sp.getBoolean("custom_cursor_enabled", false);
        } catch (Throwable ignored) {
            return false;
        }
    }

    // ───────────────────────────── actions ─────────────────────────────

    private void installPreset(@NonNull PvpPresetCatalog.Preset preset) {
        try {
            PvpPresetCatalog.install(requireContext(), preset);
            toast("Applied " + preset.name + " PvP preset (" + preset.fileName + ")");
            rebuildCards();
        } catch (Throwable t) {
            toast("Could not apply preset: " + t.getMessage());
        }
    }

    private void applyCursorPreset(@NonNull CursorPreset p) {
        try {
            android.content.SharedPreferences.Editor editor = LauncherPreferences.DEFAULT_PREF.edit();
            editor.putBoolean("custom_cursor_enabled", true)
                    .putInt("custom_cursor_glow_radius", p.glowRadius)
                    .putInt("custom_cursor_glow_color", p.glowColor)
                    .putFloat("custom_cursor_scale", (float) p.scale)
                    .putInt("custom_cursor_opacity", p.opacity)
                    .putString("market_cursor_preset", p.id)
                    .apply();
            LauncherPreferences.loadPreferences(requireContext());
            toast("Applied cursor pack: " + p.name);
            rebuildCards();
        } catch (Throwable t) {
            toast("Could not apply cursor: " + t.getMessage());
        }
    }

    private void showModpackInfoDialog() {
        if (!isAdded()) return;
        StringBuilder info = new StringBuilder("Curated PvP modpack stack:\n\n");
        for (int i = 0; i < PvpPresetCatalog.MODPACK_LINES.length; i++) {
            info.append(i + 1).append(". ").append(PvpPresetCatalog.MODPACK_LINES[i]).append('\n');
        }
        info.append("\n1-tap optimize switches the launcher to its PERFORMANCE mode. ")
                .append("Install these mods for your Minecraft version from Manage Mods; ")
                .append("your renderer and JVM settings are never modified automatically.");
        new AlertDialog.Builder(requireContext())
                .setTitle("PvP optimization guide")
                .setMessage(info.toString())
                .setNegativeButton("Close", null)
                .setPositiveButton("Optimize Now", (d, w) -> {
                    PvpPresetCatalog.applyOptimization();
                    toast("PvP optimization enabled — PERFORMANCE mode");
                    rebuildCards();
                })
                .show();
    }

    private void showRateDialog(@NonNull FirebaseMarketplaceRepository.MarketLayout layout) {
        if (!isAdded()) return;
        String[] options = {"5 ★ — Amazing", "4 ★ — Great", "3 ★ — Good", "2 ★ — Okay", "1 ★ — Poor"};
        new AlertDialog.Builder(requireContext())
                .setTitle("Rate " + layout.title)
                .setItems(options, (d, which) -> {
                    int stars = 5 - which;
                    if (mIdentity == null || TextUtils.isEmpty(layout.id)) {
                        toast("Offline: rating unavailable");
                        return;
                    }
                    FirebaseMarketplaceRepository.rateLayout(layout.id, stars,
                            new FirebaseMarketplaceRepository.ResultCallback() {
                                @Override public void onSuccess(@NonNull String message) {
                                    if (isAdded()) toast(message);
                                }
                                @Override public void onError(@NonNull String message) {
                                    if (isAdded()) toast(message);
                                }
                            });
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void redeemCode() {
        if (mCodeInput == null) return;
        String raw = mCodeInput.getText() == null ? "" : mCodeInput.getText().toString();
        if (TextUtils.isEmpty(raw.trim())) {
            toast("Enter a share code like DV-A7K2");
            return;
        }
        FirebaseMarketplaceRepository.redeemShareCode(raw,
                new FirebaseMarketplaceRepository.LayoutCallback() {
                    @Override public void onLayout(@NonNull FirebaseMarketplaceRepository.MarketLayout layout) {
                        if (isAdded()) installLayout(layout);
                    }

                    @Override public void onError(@NonNull String message) {
                        if (isAdded()) toast(message);
                    }
                });
    }

    private void installLayout(@NonNull FirebaseMarketplaceRepository.MarketLayout layout) {
        String invalid = FirebaseMarketplaceRepository.validateLayoutJson(layout.layoutJson);
        if (invalid != null) {
            toast(invalid);
            return;
        }
        try {
            File dir = new File(Tools.CTRLMAP_PATH);
            if (!dir.exists() && !dir.mkdirs()) throw new java.io.IOException("Cannot create controls folder");
            File target = new File(dir, layout.safeFileName());
            Tools.write(target.getAbsolutePath(), layout.layoutJson);
            LauncherPreferences.PREF_DEFAULTCTRL_PATH = target.getAbsolutePath();
            LauncherPreferences.DEFAULT_PREF.edit()
                    .putString("defaultCtrl", target.getAbsolutePath())
                    .apply();
            mSelectedLayout = layout;
            toast("Installed: " + layout.title);
            FirebaseMarketplaceRepository.registerInstall(mIdentity, layout,
                    new FirebaseMarketplaceRepository.ResultCallback() {
                        @Override public void onSuccess(@NonNull String message) {
                            if (isAdded()) toast(message);
                        }

                        @Override public void onError(@NonNull String message) {
                            if (isAdded()) toast("Saved locally. Reward sync: " + message);
                        }
                    });
        } catch (Throwable t) {
            toast("Could not save layout: " + t.getMessage());
        }
    }

    private void onJsonPicked(@Nullable Uri uri) {
        if (uri == null || !isAdded()) return;
        try (InputStream in = requireContext().getContentResolver().openInputStream(uri)) {
            if (in == null) throw new java.io.IOException("Cannot read file");
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[16384];
            int read;
            while ((read = in.read(buf)) != -1) out.write(buf, 0, read);
            final String json = out.toString("UTF-8");
            final String invalid = FirebaseMarketplaceRepository.validateLayoutJson(json);
            if (invalid != null) {
                toast(invalid);
                return;
            }
            String name = Tools.getFileName(requireContext(), uri);
            if (TextUtils.isEmpty(name)) name = "imported_controls.json";
            name = name.replaceAll("[^A-Za-z0-9._-]", "_");
            if (!name.toLowerCase(Locale.ROOT).endsWith(".json")) name += ".json";
            File dir = new File(Tools.CTRLMAP_PATH);
            if (!dir.exists() && !dir.mkdirs()) throw new java.io.IOException("Cannot create controls folder");
            File target = new File(dir, name);
            Tools.write(target.getAbsolutePath(), json);
            LauncherPreferences.PREF_DEFAULTCTRL_PATH = target.getAbsolutePath();
            LauncherPreferences.DEFAULT_PREF.edit()
                    .putString("defaultCtrl", target.getAbsolutePath())
                    .apply();
            toast("Imported locally: " + name);
            showUploadDialog(json, name.replaceAll("\\.json$", ""));
        } catch (Throwable t) {
            toast("Import failed: " + t.getMessage());
        }
    }

    private void showUploadDialog(@NonNull String json, @NonNull String suggestedTitle) {
        if (!isAdded()) return;
        boolean darkMode = mCategory != CAT_THEMES;
        LinearLayout box = new LinearLayout(requireContext());
        box.setOrientation(LinearLayout.VERTICAL);
        int pad = (int) (16 * getResources().getDisplayMetrics().density);
        box.setPadding(pad, pad, pad, pad);
        EditText title = new EditText(requireContext());
        title.setHint("Layout title");
        title.setText(suggestedTitle);
        EditText tag = new EditText(requireContext());
        tag.setHint("Tag (PvP / Touch / KBM)");
        tag.setText("PvP");
        box.addView(title);
        box.addView(tag);

        new AlertDialog.Builder(requireContext())
                .setTitle("Upload to Marketplace")
                .setMessage("Share this .json layout with other Devil Launcher players.")
                .setView(box)
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Upload", (d, which) -> {
                    if (mIdentity == null) {
                        toast("Offline: cannot upload");
                        return;
                    }
                    // Uploads contain control-layout JSON, not cursor or modpack files.
                    String category = "Controls";
                    FirebaseMarketplaceRepository.uploadLayout(mIdentity,
                            title.getText().toString(), tag.getText().toString(), category, json,
                            new FirebaseMarketplaceRepository.UploadCallback() {
                                @Override public void onSuccess(@NonNull String id, @NonNull String code) {
                                    if (isAdded()) toast("Uploaded! Share code: " + code);
                                }

                                @Override public void onError(@NonNull String message) {
                                    if (isAdded()) toast(message);
                                }
                            });
                })
                .show();
    }

    private void exportJson() {
        try {
            String json;
            String baseName;
            if (mSelectedLayout != null) {
                json = mSelectedLayout.layoutJson;
                baseName = mSelectedLayout.safeFileName();
            } else {
                String path = LauncherPreferences.PREF_DEFAULTCTRL_PATH;
                if (TextUtils.isEmpty(path)) {
                    toast("Select a market layout first, or open Custom Controls");
                    return;
                }
                json = Tools.read(path);
                baseName = "devil_controls.json";
            }
            if (FirebaseMarketplaceRepository.validateLayoutJson(json) != null) {
                toast("The selected layout is not valid JSON");
                return;
            }
            File dir = new File(Tools.CTRLMAP_PATH);
            if (!dir.exists() && !dir.mkdirs()) throw new java.io.IOException("Cannot create controls folder");
            File out = new File(dir, baseName);
            Tools.write(out.getAbsolutePath(), json);
            Uri uri = DocumentsContract.buildDocumentUri(
                    getString(R.string.storageProviderAuthorities), out.getName());
            Intent share = new Intent(Intent.ACTION_SEND);
            share.setType("application/json");
            share.putExtra(Intent.EXTRA_STREAM, uri);
            share.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            share.putExtra(Intent.EXTRA_SUBJECT, out.getName());
            startActivity(Intent.createChooser(share, "Export control layout"));
        } catch (Throwable t) {
            toast("Export failed: " + t.getMessage());
        }
    }

    private void showShareCodeDialog(@NonNull FirebaseMarketplaceRepository.MarketLayout layout) {
        if (!isAdded()) return;
        View root = LayoutInflater.from(requireContext())
                .inflate(R.layout.dialog_market_share_code, null);
        TextView codeText = root.findViewById(R.id.dsc_code_text);
        codeText.setText("…");
        AlertDialog dialog = new AlertDialog.Builder(requireContext())
                .setView(root)
                .setCancelable(true)
                .create();
        root.findViewById(R.id.dsc_close).setOnClickListener(v -> dialog.dismiss());

        root.findViewById(R.id.dsc_copy).setOnClickListener(v -> {
            ClipboardManager cm = (ClipboardManager) requireContext()
                    .getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null) cm.setPrimaryClip(ClipData.newPlainText("Devil share code", codeText.getText()));
            toast("Share code copied");
        });
        root.findViewById(R.id.dsc_share).setOnClickListener(v -> {
            Intent send = new Intent(Intent.ACTION_SEND);
            send.setType("text/plain");
            send.putExtra(Intent.EXTRA_TEXT, "Install my controls on DEVIL LAUNCHER with code "
                    + codeText.getText());
            startActivity(Intent.createChooser(send, "Share control code"));
        });
        dialog.show();

        FirebaseMarketplaceRepository.shareCodeForLayout(layout.id,
                new FirebaseMarketplaceRepository.ResultCallback() {
                    @Override public void onSuccess(@NonNull String code) {
                        if (isAdded()) codeText.setText(code);
                    }

                    @Override public void onError(@NonNull String message) {
                        if (isAdded()) {
                            codeText.setText("Unavailable");
                            toast(message);
                        }
                    }
                });
    }

    private void updateWatermarkButton() {
        if (mWatermarkButton == null) return;
        mWatermarkButton.setEnabled(net.kdt.pojavlaunch.recorder.RecorderAvailability.isAvailable()
                && !mWatermarkOwned && !mWatermarkPending);
        mWatermarkButton.setAlpha(mWatermarkButton.isEnabled() ? 1f : .65f);
        mWatermarkButton.setText(!net.kdt.pojavlaunch.recorder.RecorderAvailability.isAvailable()
                ? (mWatermarkOwned ? "🔒 Recorder coming soon · watermark removal owned" : "🔒 Recorder · Coming Soon 🔜")
                : mWatermarkPending ? "Purchase pending · waiting for Firebase"
                : mWatermarkOwned ? "Watermark removal · OWNED"
                : "Remove recording watermark · 30,000 coins");
    }

    private void confirmWatermarkPurchase() {
        if (!net.kdt.pojavlaunch.recorder.RecorderAvailability.isAvailable()
                || !isAdded() || mIdentity == null || mWatermarkPending || mWatermarkOwned) return;
        final String uid = mUid;
        final Context appContext = requireContext().getApplicationContext();
        new AlertDialog.Builder(requireContext())
                .setTitle("Remove recording watermark?")
                .setMessage("Spend 30,000 Devil Coins to permanently unlock watermark-free recording for this account? A purchase may remain pending until Firebase responds.")
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Unlock", (dialog, which) -> {
                    mWatermarkPending = true;
                    updateWatermarkButton();
                    FirebaseMarketplaceRepository.buyWatermarkRemoval(uid,
                            new FirebaseMarketplaceRepository.ResultCallback() {
                                @Override public void onSuccess(@NonNull String message) {
                                    net.kdt.pojavlaunch.recorder.RecorderManager.cacheWatermarkEntitlement(appContext, uid, true);
                                    mWatermarkPending = false;
                                    mWatermarkOwned = true;
                                    if (isAdded() && uid.equals(mUid)) { updateWatermarkButton(); toast(message); }
                                }
                                @Override public void onError(@NonNull String message) {
                                    mWatermarkPending = false;
                                    if (isAdded() && uid.equals(mUid)) { updateWatermarkButton(); toast("Purchase failed: " + message); }
                                }
                            });
                }).show();
    }

    private void confirmCosmeticPurchase(@NonNull String key, @NonNull String label) {
        if (!isAdded() || mIdentity == null || !mCosmeticsLoaded || mCosmeticPending) return;
        final String uid = mUid;
        new AlertDialog.Builder(requireContext()).setTitle("Unlock " + label + "?")
                .setMessage("Spend 20,000 coins? Purchase may remain pending until Firebase responds.")
                .setNegativeButton("Cancel", null).setPositiveButton("Unlock", (dialog, which) -> {
                    mCosmeticPending = true;
                    rebuildCards();
                    FirebaseMarketplaceRepository.buyCosmetic(uid, key, new FirebaseMarketplaceRepository.ResultCallback() {
                        @Override public void onSuccess(@NonNull String message) {
                            net.kdt.pojavlaunch.marketplace.CosmeticEntitlements.add(uid, key);
                            mCosmeticPending = false;
                            if (isAdded() && uid.equals(mUid)) { rebuildCards(); toast(message); }
                        }
                        @Override public void onError(@NonNull String message) {
                            mCosmeticPending = false;
                            if (isAdded() && uid.equals(mUid)) { rebuildCards(); toast("Purchase failed: " + message); }
                        }
                    });
                }).show();
    }

    private void buyColor(@NonNull FirebaseMarketplaceRepository.ShopColor color) {
        if (mIdentity == null) {
            toast("Offline: cannot purchase");
            return;
        }
        FirebaseMarketplaceRepository.buyColor(mUid, color.key,
                new FirebaseMarketplaceRepository.ResultCallback() {
                    @Override public void onSuccess(@NonNull String message) {
                        if (!isAdded()) return;
                        toast(message);
                        applyPreviewColor(color.key);
                        if (mColorAdapter != null) mColorAdapter.refresh();
                    }

                    @Override public void onError(@NonNull String message) {
                        if (isAdded()) toast(message);
                    }
                });
    }

    private void equipColor(@Nullable String key) {
        FirebaseMarketplaceRepository.setActiveColor(mUid, key,
                new FirebaseMarketplaceRepository.ResultCallback() {
                    @Override public void onSuccess(@NonNull String message) {
                        if (!isAdded()) return;
                        toast(message);
                        applyPreviewColor(key);
                        if (mColorAdapter != null) mColorAdapter.refresh();
                    }

                    @Override public void onError(@NonNull String message) {
                        if (isAdded()) toast(message);
                    }
                });
    }

    private void toast(@NonNull String message) {
        if (isAdded()) Toast.makeText(requireContext(), message, Toast.LENGTH_SHORT).show();
    }

    // ───────────────────────────── adapters ─────────────────────────────

    private final class MarketAdapter extends RecyclerView.Adapter<RecyclerView.ViewHolder> {
        private final List<MarketCard> mItems = new ArrayList<>();

        void submit(@NonNull List<MarketCard> cards) {
            mItems.clear();
            mItems.addAll(cards);
            notifyDataSetChanged();
        }

        @Override public int getItemViewType(int position) {
            return mItems.get(position).type == CARD_HEADER ? 0 : 1;
        }

        @Override public int getItemCount() { return mItems.size(); }

        final class HeaderVH extends RecyclerView.ViewHolder {
            final TextView title, subtitle;
            HeaderVH(@NonNull View v) {
                super(v);
                title = v.findViewById(R.id.mks_title);
                subtitle = v.findViewById(R.id.mks_subtitle);
            }
        }

        final class CardVH extends RecyclerView.ViewHolder {
            final View accent;
            final TextView badge, title, subtitle, meta, rating, secondary, primary;
            CardVH(@NonNull View v) {
                super(v);
                accent = v.findViewById(R.id.mkc_accent);
                badge = v.findViewById(R.id.mkc_badge);
                title = v.findViewById(R.id.mkc_title);
                subtitle = v.findViewById(R.id.mkc_subtitle);
                meta = v.findViewById(R.id.mkc_meta);
                rating = v.findViewById(R.id.mkc_rating);
                secondary = v.findViewById(R.id.mkc_secondary);
                primary = v.findViewById(R.id.mkc_primary);
            }
        }

        @NonNull @Override public RecyclerView.ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            LayoutInflater inflater = LayoutInflater.from(parent.getContext());
            if (viewType == 0) {
                return new HeaderVH(inflater.inflate(R.layout.item_market_section, parent, false));
            }
            View v = inflater.inflate(R.layout.item_market_card, parent, false);
            CardVH h = new CardVH(v);
            UiMotion.pressFeedback(h.primary, h.secondary);
            h.primary.setOnClickListener(view -> {
                int pos = h.getBindingAdapterPosition();
                if (pos == RecyclerView.NO_POSITION || pos >= mItems.size()) return;
                MarketCard c = mItems.get(pos);
                handlePrimary(c);
            });
            h.secondary.setOnClickListener(view -> {
                int pos = h.getBindingAdapterPosition();
                if (pos == RecyclerView.NO_POSITION || pos >= mItems.size()) return;
                MarketCard c = mItems.get(pos);
                handleSecondary(c);
            });
            // The checked-in RTDB rules do not authorize updates at a layout node.
            // Display existing ratings, but do not offer a write that would be rejected.
            h.rating.setOnClickListener(null);
            h.rating.setClickable(false);
            h.rating.setFocusable(false);
            return h;
        }

        @Override public void onBindViewHolder(@NonNull RecyclerView.ViewHolder holder, int position) {
            MarketCard c = mItems.get(position);
            if (holder instanceof HeaderVH) {
                HeaderVH h = (HeaderVH) holder;
                h.title.setText(c.title);
                h.subtitle.setText(c.subtitle == null ? "" : c.subtitle);
                h.subtitle.setVisibility(TextUtils.isEmpty(c.subtitle) ? View.GONE : View.VISIBLE);
                return;
            }
            CardVH h = (CardVH) holder;
            h.accent.setBackgroundColor(c.accentColor);
            h.badge.setText(c.badge);
            h.badge.setTextColor(c.accentColor);
            h.title.setText(c.title);
            h.subtitle.setText(c.subtitle);
            h.meta.setText(c.meta);
            h.rating.setText(c.ratingText);
            h.rating.setTextColor(c.ratingEmpty ? 0xFF6B7280 : 0xFFF59E0B);

            boolean hasSecondary = !TextUtils.isEmpty(c.secondaryLabel);
            h.secondary.setVisibility(hasSecondary ? View.VISIBLE : View.GONE);
            h.secondary.setText(c.secondaryLabel);
            h.primary.setText(c.primaryLabel);
            h.primary.setEnabled(c.primaryEnabled);
            h.primary.setAlpha(c.primaryEnabled ? 1f : 0.5f);
        }
    }

    private void handlePrimary(@NonNull MarketCard c) {
        switch (c.type) {
            case CARD_PRESET:
                if (c.preset != null) installPreset(c.preset);
                break;
            case CARD_THEME:
                if (c.theme != null && ThemeManager.canApplyPreset(requireContext(), c.theme)) {
                    ThemeManager.applyPreset(requireContext(), c.theme);
                    toast("Applied theme: " + c.theme.name);
                    requireActivity().recreate();
                } else if (c.theme != null) {
                    confirmCosmeticPurchase(net.kdt.pojavlaunch.marketplace.CosmeticCatalog.themeKey(c.theme.id), c.theme.name);
                }
                break;
            case CARD_CURSOR:
                if (c.cursor != null && net.kdt.pojavlaunch.marketplace.CursorEntitlement.canEquip(requireContext()))
                    applyCursorPreset(c.cursor);
                else confirmCosmeticPurchase(net.kdt.pojavlaunch.marketplace.CosmeticCatalog.CURSOR_BUNDLE, "Cursor bundle");
                break;
            case CARD_MODPACK_OPT:
                PvpPresetCatalog.applyOptimization();
                toast("PvP optimization enabled — PERFORMANCE mode");
                rebuildCards();
                break;
            case CARD_LAYOUT:
                if (c.layout != null) installLayout(c.layout);
                break;
            default:
                break;
        }
    }

    private void handleSecondary(@NonNull MarketCard c) {
        switch (c.type) {
            case CARD_LAYOUT:
                if (c.layout != null) showShareCodeDialog(c.layout);
                break;
            case CARD_CURSOR:
                Tools.swapFragment(requireActivity(), CursorCustomizationFragment.class,
                        CursorCustomizationFragment.TAG, null);
                break;
            case CARD_MODPACK_OPT:
                showModpackInfoDialog();
                break;
            default:
                break;
        }
    }

    private final class ColorAdapter extends RecyclerView.Adapter<ColorAdapter.VH> {
        private String mEquipped;

        void setEquipped(@Nullable String key) { mEquipped = key; }

        void refresh() {
            if (getItemCount() > 0) notifyItemRangeChanged(0, getItemCount());
        }

        final class VH extends RecyclerView.ViewHolder {
            View swatch;
            TextView name, price, status, buy, equip;
            VH(@NonNull View v) {
                super(v);
                swatch = v.findViewById(R.id.msc_swatch);
                name = v.findViewById(R.id.msc_name);
                price = v.findViewById(R.id.msc_price);
                status = v.findViewById(R.id.msc_status);
                buy = v.findViewById(R.id.msc_buy);
                equip = v.findViewById(R.id.msc_equip);
            }
        }

        @NonNull @Override public VH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            View v = LayoutInflater.from(parent.getContext())
                    .inflate(R.layout.item_shop_color, parent, false);
            UiMotion.pressFeedback(v.findViewById(R.id.msc_buy), v.findViewById(R.id.msc_equip));
            VH h = new VH(v);
            h.buy.setOnClickListener(view -> {
                int pos = h.getBindingAdapterPosition();
                List<FirebaseMarketplaceRepository.ShopColor> colors =
                        FirebaseMarketplaceRepository.shopColors();
                if (pos == RecyclerView.NO_POSITION || pos >= colors.size()) return;
                buyColor(colors.get(pos));
            });
            h.equip.setOnClickListener(view -> {
                int pos = h.getBindingAdapterPosition();
                List<FirebaseMarketplaceRepository.ShopColor> colors =
                        FirebaseMarketplaceRepository.shopColors();
                if (pos == RecyclerView.NO_POSITION || pos >= colors.size()) return;
                FirebaseMarketplaceRepository.ShopColor color = colors.get(pos);
                boolean active = color.key.equalsIgnoreCase(mEquipped == null ? "" : mEquipped);
                equipColor(active ? null : color.key);
            });
            h.itemView.setOnClickListener(view -> {
                int pos = h.getBindingAdapterPosition();
                List<FirebaseMarketplaceRepository.ShopColor> colors =
                        FirebaseMarketplaceRepository.shopColors();
                if (pos == RecyclerView.NO_POSITION || pos >= colors.size()) return;
                FirebaseMarketplaceRepository.ShopColor color = colors.get(pos);
                applyPreviewColor(color.key);
            });
            return h;
        }

        @Override public void onBindViewHolder(@NonNull VH h, int position) {
            FirebaseMarketplaceRepository.ShopColor c =
                    FirebaseMarketplaceRepository.shopColors().get(position);
            boolean owned = mOwned.contains(c.key);
            boolean active = c.key.equalsIgnoreCase(mEquipped == null ? "" : mEquipped);
            h.swatch.setBackgroundColor(c.argb);
            h.name.setText(c.label);
            h.price.setText(c.priceLabel() + " coins");
            h.status.setText(active ? "EQUIPPED" : owned ? "OWNED" : "LOCKED");
            h.status.setTextColor(active ? 0xFFDC2626 : owned ? 0xFF22C55E : 0xFF6B7280);
            h.buy.setVisibility(owned ? View.GONE : View.VISIBLE);
            h.buy.setEnabled(mCoins >= c.price);
            h.buy.setAlpha(mCoins >= c.price ? 1f : 0.45f);
            if (owned) {
                h.equip.setVisibility(View.VISIBLE);
                h.equip.setText(active ? "UNEQUIP" : "EQUIP");
            } else {
                h.equip.setVisibility(View.GONE);
            }
        }

        @Override public int getItemCount() {
            return FirebaseMarketplaceRepository.shopColors().size();
        }
    }
}
