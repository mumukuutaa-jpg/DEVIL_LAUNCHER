package net.kdt.pojavlaunch.fragments;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.provider.DocumentsContract;
import android.text.TextUtils;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.ImageView;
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
import androidx.recyclerview.widget.DiffUtil;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.firebase.database.ValueEventListener;

import net.kdt.pojavlaunch.R;
import net.kdt.pojavlaunch.Tools;
import net.kdt.pojavlaunch.UiMotion;
import net.kdt.pojavlaunch.marketplace.FirebaseMarketplaceRepository;
import net.kdt.pojavlaunch.prefs.LauncherPreferences;
import net.kdt.pojavlaunch.remote.FirebaseSocialManager;
import net.kdt.pojavlaunch.ui.AvatarThumbLoader;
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
 * DEVIL LAUNCHER PRO — v1.0.4 unified Marketplace (Controls | Coin Shop).
 *
 * <p>One dark/crimson Obsidian screen. The Controls tab is the community
 * layout market (RTDB {@code market_layouts} + {@code share_codes}) with local
 * .json import/export as an offline fallback. The Coin Shop tab consumes the
 * same wallet as Daily Rewards and writes the color the chat will read from
 * {@code users/{uid}/profile/active_name_color}.</p>
 */
public class MarketplaceFragment extends Fragment {

    public static final String TAG = "MarketplaceFragment";
    public static final String ARG_TAB = "marketplace_tab";
    public static final int TAB_CONTROLS = 0;
    public static final int TAB_SHOP = 1;

    private static final SimpleDateFormat TIME_FORMAT =
            new SimpleDateFormat("dd MMM yyyy", Locale.US);

    private FirebaseSocialManager.Identity mIdentity;
    private String mUid = "";
    private String mDisplayName = "Player";

    private View mPaneControls, mPaneShop;
    private TextView mTabControls, mTabShop, mBalance, mPreviewName, mPreviewHint;
    private TextView mLayoutsEmpty;
    private EditText mCodeInput;
    private RecyclerView mLayoutsRecycler, mColorsRecycler;
    private LayoutAdapter mLayoutAdapter;
    private ColorAdapter mColorAdapter;

    private final List<FirebaseMarketplaceRepository.MarketLayout> mLayouts = new ArrayList<>();
    private long mCoins = 0L;
    private Set<String> mOwned = new HashSet<>();
    private String mActiveColor = null;
    private String mPreviewKey = null;
    private FirebaseMarketplaceRepository.ShopColor mSelectedForPreview;
    private FirebaseMarketplaceRepository.MarketLayout mSelectedLayout;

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

        mPaneControls = view.findViewById(R.id.mk_pane_controls);
        mPaneShop = view.findViewById(R.id.mk_pane_shop);
        mTabControls = view.findViewById(R.id.mk_tab_controls);
        mTabShop = view.findViewById(R.id.mk_tab_shop);
        mBalance = view.findViewById(R.id.mk_balance);
        mPreviewName = view.findViewById(R.id.mk_preview_name);
        mPreviewHint = view.findViewById(R.id.mk_preview_hint);
        mLayoutsEmpty = view.findViewById(R.id.mk_layouts_empty);
        mCodeInput = view.findViewById(R.id.mk_code_input);
        mLayoutsRecycler = view.findViewById(R.id.mk_layouts_recycler);
        mColorsRecycler = view.findViewById(R.id.mk_colors_recycler);

        UiMotion.pressFeedback(mTabControls, mTabShop, view.findViewById(R.id.mk_back),
                view.findViewById(R.id.mk_daily_btn));

        View back = view.findViewById(R.id.mk_back);
        if (back != null) back.setOnClickListener(v -> navigateHome());
        View daily = view.findViewById(R.id.mk_daily_btn);
        if (daily != null) daily.setOnClickListener(v ->
                DailyRewardsDialog.show(requireActivity(), () -> selectTab(TAB_SHOP)));

        mTabControls.setOnClickListener(v -> selectTab(TAB_CONTROLS));
        mTabShop.setOnClickListener(v -> selectTab(TAB_SHOP));

        View redeem = view.findViewById(R.id.mk_redeem_btn);
        if (redeem != null) redeem.setOnClickListener(v -> redeemCode());
        View upload = view.findViewById(R.id.mk_upload_btn);
        if (upload != null) upload.setOnClickListener(v ->
                mJsonPicker.launch(new String[]{"application/json", "text/plain", "*/*"}));
        View importLocal = view.findViewById(R.id.mk_import_btn);
        if (importLocal != null) importLocal.setOnClickListener(v ->
                mJsonPicker.launch(new String[]{"application/json", "text/plain", "*/*"}));
        View export = view.findViewById(R.id.mk_export_btn);
        if (export != null) export.setOnClickListener(v -> exportJson());

        mLayoutsRecycler.setLayoutManager(new LinearLayoutManager(requireContext()));
        mLayoutsRecycler.setHasFixedSize(true);
        mLayoutsRecycler.setItemViewCacheSize(10);
        mLayoutsRecycler.setItemAnimator(null);
        mLayoutAdapter = new LayoutAdapter();
        mLayoutsRecycler.setAdapter(mLayoutAdapter);

        mColorsRecycler.setLayoutManager(new LinearLayoutManager(requireContext()));
        mColorsRecycler.setHasFixedSize(true);
        mColorsRecycler.setItemViewCacheSize(10);
        mColorsRecycler.setItemAnimator(null);
        mColorAdapter = new ColorAdapter();
        mColorsRecycler.setAdapter(mColorAdapter);

        mPreviewName.setText(mDisplayName);
        applyPreviewColor(mActiveColor);

        Bundle args = getArguments();
int tab = args == null ? TAB_CONTROLS : args.getInt(ARG_TAB, TAB_CONTROLS);
        selectTab(tab);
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
        mLayoutsRecycler = null;
        mColorsRecycler = null;
        super.onDestroyView();
    }

    private void navigateHome() {
        if (!isAdded()) return;
        Tools.swapFragment(requireActivity(), LauncherHomeFragment.class, "ROOT_HOME", null);
    }

    private void selectTab(int tab) {
        boolean controls = tab == TAB_CONTROLS;
        if (mTabControls != null) {
            mTabControls.setSelected(controls);
            mTabControls.setTextColor(controls ? 0xFFFFFFFF : 0xFFD9C3C9);
        }
        if (mTabShop != null) {
            mTabShop.setSelected(!controls);
            mTabShop.setTextColor(controls ? 0xFFD9C3C9 : 0xFFFFFFFF);
        }
        if (mPaneControls != null) mPaneControls.setVisibility(controls ? View.VISIBLE : View.GONE);
        if (mPaneShop != null) mPaneShop.setVisibility(controls ? View.GONE : View.VISIBLE);
    }

    // ───────────────────────────── live data ─────────────────────────────

    private void bindLiveData() {
        if (mIdentity == null || TextUtils.isEmpty(mUid)) {
            toast("Offline: player identity unavailable");
            return;
        }
        FirebaseMarketplaceRepository.ensureProfile(mIdentity, null);

        mProfileListener = FirebaseMarketplaceRepository.observeProfile(mUid,
                new FirebaseMarketplaceRepository.ProfileListener() {
                    @Override public void onProfile(long coins, @NonNull Set<String> owned,
                                                    @Nullable String active) {
                        if (!isAdded()) return;
                        mCoins = coins;
                        mOwned = owned;
                        mActiveColor = active;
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
                        if (mLayoutsEmpty != null) {
                            mLayoutsEmpty.setVisibility(mLayouts.isEmpty() ? View.VISIBLE : View.GONE);
                        }
                        if (mLayoutAdapter != null) mLayoutAdapter.submit(mLayouts);
                    }

                    @Override public void onError(@NonNull String message) {
                        if (!isAdded()) toast("Market offline: " + message);
                    }
                });
    }

    private void applyPreviewColor(@Nullable String key) {
        if (mPreviewName == null) return;
        mPreviewKey = key;
        Integer argb = FirebaseMarketplaceRepository.colorArgb(key);
        mPreviewName.setTextColor(argb == null ? 0xFFFFFFFF : argb);
        FirebaseMarketplaceRepository.ShopColor c = FirebaseMarketplaceRepository.colorByKey(key);
        if (mPreviewHint != null) {
            mPreviewHint.setText(c == null ? "No name color equipped" : "Equipped: " + c.label);
        }
    }

    // ───────────────────────────── actions ─────────────────────────────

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
            LauncherPreferences.DEFAULT_PREF.edit()
                    .putString(LauncherPreferences.PREF_DEFAULTCTRL_PATH, target.getAbsolutePath())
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
            LauncherPreferences.DEFAULT_PREF.edit()
                    .putString(LauncherPreferences.PREF_DEFAULTCTRL_PATH, target.getAbsolutePath())
                    .apply();
            toast("Imported locally: " + name);
            showUploadDialog(json, name.replaceAll("\\.json$", ""));
        } catch (Throwable t) {
            toast("Import failed: " + t.getMessage());
        }
    }

    private void showUploadDialog(@NonNull String json, @NonNull String suggestedTitle) {
        if (!isAdded()) return;
        LinearLayout box = new LinearLayout(requireContext());
        box.setOrientation(LinearLayout.VERTICAL);
        int pad = (int) (16 * getResources().getDisplayMetrics().density);
        box.setPadding(pad, pad, pad, pad);
        EditText title = new EditText(requireContext());
        title.setHint("Layout title");
        title.setText(suggestedTitle);
        EditText tag = new EditText(requireContext());
        tag.setHint("Tag (PvP / Touch / KBM)");
        tag.setText("Touch");
        box.addView(title);
        box.addView(tag);

        new AlertDialog.Builder(requireContext())
                .setTitle("Upload to Community Market")
                .setMessage("Share this .json layout with other Devil Launcher players.")
                .setView(box)
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Upload", (d, which) -> {
                    if (mIdentity == null) {
                        toast("Offline: cannot upload");
                        return;
                    }
                    FirebaseMarketplaceRepository.uploadLayout(mIdentity,
                            title.getText().toString(), tag.getText().toString(), json,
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

    private static FirebaseMarketplaceRepository.MarketLayout copyLayout(
            @NonNull FirebaseMarketplaceRepository.MarketLayout src) {
        FirebaseMarketplaceRepository.MarketLayout copy =
                new FirebaseMarketplaceRepository.MarketLayout();
        copy.id = src.id;
        copy.title = src.title;
        copy.authorUid = src.authorUid;
        copy.authorName = src.authorName;
        copy.tag = src.tag;
        copy.layoutJson = src.layoutJson;
        copy.shareCode = src.shareCode;
        copy.downloadCount = src.downloadCount;
        copy.createdAt = src.createdAt;
        return copy;
    }

    private static boolean sameLayoutContent(
            @NonNull FirebaseMarketplaceRepository.MarketLayout a,
            @NonNull FirebaseMarketplaceRepository.MarketLayout b) {
        return TextUtils.equals(a.title, b.title)
                && TextUtils.equals(a.authorName, b.authorName)
                && TextUtils.equals(a.authorUid, b.authorUid)
                && TextUtils.equals(a.tag, b.tag)
                && TextUtils.equals(a.layoutJson, b.layoutJson)
                && TextUtils.equals(a.shareCode, b.shareCode)
                && a.downloadCount == b.downloadCount
                && a.createdAt == b.createdAt;
    }

    @NonNull
    private static String avatarNameForAuthor(@Nullable String authorName) {
        if (authorName == null) return "";
        String clean = authorName.trim();
        int hash = clean.indexOf('#');
        if (hash > 0) clean = clean.substring(0, hash).trim();
        return clean;
    }

    private final class LayoutAdapter extends RecyclerView.Adapter<LayoutAdapter.VH> {
        private List<FirebaseMarketplaceRepository.MarketLayout> mLayoutSnapshots =
                new ArrayList<>();

        void submit(@NonNull List<FirebaseMarketplaceRepository.MarketLayout> source) {
            final List<FirebaseMarketplaceRepository.MarketLayout> oldList = mLayoutSnapshots;
            final List<FirebaseMarketplaceRepository.MarketLayout> newList =
                    new ArrayList<>(source.size());
            for (FirebaseMarketplaceRepository.MarketLayout item : source) {
                newList.add(copyLayout(item));
            }
            mLayoutSnapshots = newList;
            DiffUtil.calculateDiff(new DiffUtil.Callback() {
                @Override public int getOldListSize() { return oldList.size(); }
                @Override public int getNewListSize() { return newList.size(); }

                @Override
                public boolean areItemsTheSame(int oldPos, int newPos) {
                    FirebaseMarketplaceRepository.MarketLayout a = oldList.get(oldPos);
                    FirebaseMarketplaceRepository.MarketLayout b = newList.get(newPos);
                    if (!TextUtils.isEmpty(a.id) || !TextUtils.isEmpty(b.id)) {
                        return TextUtils.equals(a.id, b.id);
                    }
                    return TextUtils.equals(a.title, b.title)
                            && TextUtils.equals(a.authorUid, b.authorUid);
                }

                @Override
                public boolean areContentsTheSame(int oldPos, int newPos) {
                    return sameLayoutContent(oldList.get(oldPos), newList.get(newPos));
                }
            }, false).dispatchUpdatesTo(this);
        }

        final class VH extends RecyclerView.ViewHolder {
            ImageView avatar;
            TextView title, author, meta, install, code;
            VH(@NonNull View v) {
                super(v);
                avatar = v.findViewById(R.id.mkl_avatar);
                title = v.findViewById(R.id.mkl_title);
                author = v.findViewById(R.id.mkl_author);
                meta = v.findViewById(R.id.mkl_meta);
                install = v.findViewById(R.id.mkl_install);
                code = v.findViewById(R.id.mkl_code);
            }
        }

        @NonNull @Override public VH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            View v = LayoutInflater.from(parent.getContext())
                    .inflate(R.layout.item_market_layout, parent, false);
            UiMotion.pressFeedback(v.findViewById(R.id.mkl_install), v.findViewById(R.id.mkl_code));
            VH h = new VH(v);
            h.install.setOnClickListener(view -> {
                int pos = h.getBindingAdapterPosition();
                if (pos == RecyclerView.NO_POSITION || pos >= mLayoutSnapshots.size()) return;
                installLayout(mLayoutSnapshots.get(pos));
            });
            h.code.setOnClickListener(view -> {
                int pos = h.getBindingAdapterPosition();
                if (pos == RecyclerView.NO_POSITION || pos >= mLayoutSnapshots.size()) return;
                showShareCodeDialog(mLayoutSnapshots.get(pos));
            });
            return h;
        }

        @Override public void onBindViewHolder(@NonNull VH h, int position) {
            FirebaseMarketplaceRepository.MarketLayout l = mLayoutSnapshots.get(position);
            h.title.setText(l.title);
            h.author.setText(TextUtils.isEmpty(l.authorName) ? "Unknown author" : "by " + l.authorName);
            String when = l.createdAt > 0L
                    ? TIME_FORMAT.format(new Date(l.createdAt)) : "recently";
            h.meta.setText(l.tag + "  ·  " + l.downloadCount + " installs  ·  " + when);
            String avatarName = avatarNameForAuthor(l.authorName);
            if (TextUtils.isEmpty(avatarName)) {
                AvatarThumbLoader.clear(h.avatar);
                h.avatar.setImageResource(R.drawable.ic_profile_player);
            } else {
                AvatarThumbLoader.loadMinecraftHead(h.avatar, avatarName, 64,
                        R.drawable.ic_profile_player);
            }
        }

        @Override
        public void onViewRecycled(@NonNull VH holder) {
            super.onViewRecycled(holder);
            if (holder.avatar != null) AvatarThumbLoader.clear(holder.avatar);
        }

        @Override public int getItemCount() { return mLayoutSnapshots.size(); }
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
                mSelectedForPreview = color;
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
            h.status.setTextColor(active ? 0xFFFF6B76 : owned ? 0xFF8BE9A1 : 0xFFAE969D);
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
