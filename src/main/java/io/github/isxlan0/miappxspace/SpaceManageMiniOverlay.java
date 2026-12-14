package io.github.isxlan0.miappxspace;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Outline;
import android.graphics.Typeface;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.CombinedVibration;
import android.os.Handler;
import android.os.Looper;
import android.os.Parcelable;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.os.VibratorManager;
import android.provider.Settings;
import android.text.InputType;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup.LayoutParams;
import android.view.ViewOutlineProvider;
import android.view.WindowManager;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.GridLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.PopupWindow;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Compact shell-triggered space manager styled after cebian's space card.
 *  Two capsule tabs: 空间管理 (enable/disable) and 应用管理 (launch/freeze/uninstall).
 *  Multi-select rows with per-space unlock entry. No Activity, no cebian changes. */
final class SpaceManageMiniOverlay {
    static final String ACTION = "io.github.isxlan0.miappxspace.action.SPACE_MANAGE_MINI";
    private static final int CARD_RADIUS_DP = 32;
    private static final int BLUR_RADIUS_DP = 57;
    /** Real display density, captured on show. round() must use the same density as the
     *  blur/outline corners; a fixed 2x made the border radius smaller than the blur on
     *  xxxhdpi devices (Xiaomi 13 Ultra is ~2.75), which looked mismatched. */
    private static float DENSITY = 2f;

    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static volatile WindowManager manager;
    private static volatile View root;
    private static volatile View unlockDialog;
    private static LinearLayout headerActions;

    private static final String PREF_UI = "miapp_ui";
    private static final String KEY_MINI_ONLY_MULTI = "mini_only_multi";
    private static final int TAB_SPACE = 0, TAB_APP = 1;
    private static int tab = TAB_SPACE;
    private static final Set<Integer> selectedSpaces = new LinkedHashSet<Integer>();
    private static final Set<String> selectedApps = new LinkedHashSet<String>();

    // cached data for the app tab
    private static int[] spaceIds = new int[0];
    private static String[] spaceNames = new String[0];
    private static String[] spaceStates = new String[0];
    private static boolean[] spaceOwned = new boolean[0];
    private static int appUserId = -1;
    // app-tab local filter state and immutable snapshot (mirrors MainActivity).
    private static String appQuery = "";
    private static boolean miniOnlyMulti;
    private static int miniLoadGeneration;
    // Inline search panel (never a separate dialog: dialogs with an app context cannot take
    // an IME token from an overlay and made the card disappear on some MIUI builds).
    private static boolean searchOpen;
    private static EditText appSearchField;
    private static View searchPanel;
    // Inline rename panel for the space tab; AlertDialog cannot take an IME/token from overlay.
    private static View renamePanel;
    private static EditText renameField;
    /** Live ImageViews of the current mini grid for incremental icon painting. */
    private static final class MiniIconSlot {
        final ImageView view; final boolean system;
        MiniIconSlot(ImageView v, boolean s) { view = v; system = s; }
    }
    private static final HashMap<String, MiniIconSlot> miniIconViews = new HashMap<String, MiniIconSlot>();
    private static final class MiniAppSnapshot {
        final String[] packages, labels; final boolean[] system, frozen, multi;
        MiniAppSnapshot(String[] p, String[] l, boolean[] s, boolean[] f, boolean[] m) {
            packages = p; labels = l; system = s; frozen = f; multi = m;
        }
        int size() { return packages == null ? 0 : packages.length; }
    }
    private static volatile MiniAppSnapshot miniApps;
    /** Owner-space app list used only by the search button; never shown as a space chip. */
    private static volatile MiniAppSnapshot ownerApps;
    private static volatile boolean ownerAppsLoading;

    // palette handles for the current card
    private static int C_surface, C_row, C_rowSel, C_ink, C_muted, C_accent, C_accentInk,
            C_accentBg, C_danger, C_dangerBg, C_border, C_disabled;

    private SpaceManageMiniOverlay() {}

    static boolean isShowing() { return root != null; }
    static void toggle(Context context) { if (isShowing()) dismiss(); else show(context); }
    static void dismiss() {
        if (Looper.myLooper() != Looper.getMainLooper()) { MAIN.post(new Runnable() { public void run() { dismissNow(); } }); return; }
        dismissNow();
    }
    static boolean show(Context context) {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            MAIN.post(new Runnable() { public void run() { show(context); } });
            return true;
        }
        return showOnMain(context);
    }
    private static void dismissNow() {
        WindowManager wm = manager; View view = root;
        manager = null; root = null; unlockDialog = null;
        selectedSpaces.clear(); selectedApps.clear();
        appQuery = ""; miniApps = null; miniLoadGeneration++; // miniOnlyMulti is persisted
        searchOpen = false; appSearchField = null; searchPanel = null; miniIconViews.clear();
        renamePanel = null; renameField = null;
        headerActions = null; ownerApps = null; ownerAppsLoading = false;
        if (spaceManagerPopup != null) { try { spaceManagerPopup.dismiss(); } catch (Throwable ignored) { } spaceManagerPopup = null; }
        if (wm != null && view != null) try { wm.removeView(view); } catch (Throwable ignored) { }
    }

    @SuppressLint("InflateParams")
    private static boolean showOnMain(Context context) {
        dismissNow();
        final Context app = context.getApplicationContext();
        DENSITY = app.getResources().getDisplayMetrics().density;
        miniOnlyMulti = app.getSharedPreferences(PREF_UI, 0).getBoolean(KEY_MINI_ONLY_MULTI, false);
        if (!Settings.canDrawOverlays(app)) { toast(app, "请先允许 MiApp XSpace 显示在其他应用上层"); return false; }
        WindowManager wm = (WindowManager) app.getSystemService(Context.WINDOW_SERVICE);
        if (wm == null) return false;
        boolean dark = (app.getResources().getConfiguration().uiMode & android.content.res.Configuration.UI_MODE_NIGHT_MASK)
                == android.content.res.Configuration.UI_MODE_NIGHT_YES;
        C_surface = dark ? Color.parseColor("#2B2D31") : Color.parseColor("#FFFFFF");
        C_row = dark ? Color.parseColor("#36393F") : Color.parseColor("#F3F5F9");
        C_rowSel = dark ? Color.parseColor("#3D5070") : Color.parseColor("#E3EBFF");
        C_ink = dark ? Color.parseColor("#F2F3F5") : Color.parseColor("#1A2130");
        C_muted = dark ? Color.parseColor("#AEB4BF") : Color.parseColor("#6B7484");
        C_accent = dark ? Color.parseColor("#8AB4FF") : Color.parseColor("#345BD6");
        C_accentInk = dark ? Color.parseColor("#10182B") : Color.parseColor("#FFFFFF");
        C_accentBg = dark ? Color.parseColor("#3D5070") : Color.parseColor("#E3EBFF");
        C_danger = dark ? Color.parseColor("#FFAFA6") : Color.parseColor("#C64236");
        C_dangerBg = dark ? Color.parseColor("#5A2E2A") : Color.parseColor("#FBE6E3");
        C_border = dark ? Color.parseColor("#454951") : Color.parseColor("#E1E6F0");
        C_disabled = dark ? Color.parseColor("#4A4E56") : Color.parseColor("#E6E9EF");

        // scrim (click outside to dismiss)
        final FrameLayout shade = new FrameLayout(app);
        shade.setBackgroundColor(Color.argb(100, 0, 0, 0));
        shade.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { dismiss(); } });

        // Dedicated backdrop, mirroring cebian's LocalFrostedGlassBackdrop: a solid rounded
        // fallback first, replaced by a native BackgroundBlurDrawable once ViewRootImpl is
        // available. The card itself stays transparent with only a border so the blur shows.
        final View backdrop = new View(app);
        backdrop.setBackground(round(C_surface, C_border, CARD_RADIUS_DP));
        backdrop.setOutlineProvider(new ViewOutlineProvider() {
            @Override public void getOutline(View v, Outline outline) {
                outline.setRoundRect(0, 0, v.getWidth(), v.getHeight(), dp(app, CARD_RADIUS_DP));
            }
        });
        backdrop.setClipToOutline(true);
        FrameLayout.LayoutParams backParams = new FrameLayout.LayoutParams(dp(app, 340), dp(app, 500));
        backParams.gravity = Gravity.CENTER;
        shade.addView(backdrop, backParams);

        // card
        final LinearLayout card = new LinearLayout(app);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(round(Color.TRANSPARENT, C_border, CARD_RADIUS_DP));
        card.setElevation(dp(app, 12));
        card.setPadding(dp(app, 18), dp(app, 16), dp(app, 18), dp(app, 14));
        card.setClickable(true);
        card.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { } });
        // fixed-size card: narrow width, fixed height; content scrolls inside
        FrameLayout.LayoutParams cardParams = new FrameLayout.LayoutParams(dp(app, 340), dp(app, 500));
        cardParams.gravity = Gravity.CENTER;
        shade.addView(card, cardParams);

        // header
        LinearLayout header = new LinearLayout(app);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout titles = new LinearLayout(app); titles.setOrientation(LinearLayout.VERTICAL);
        TextView title = new TextView(app); title.setText("空间管理"); title.setTextSize(17);
        title.setTypeface(Typeface.DEFAULT, Typeface.BOLD); title.setTextColor(C_ink);
        TextView sub = new TextView(app); sub.setText("多选后一键操作"); sub.setTextSize(12); sub.setTextColor(C_muted);
        titles.addView(title); titles.addView(sub);
        header.addView(titles, new LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f));
        // The X close button is intentionally gone: outside-tap still dismisses. The
        // top-right slot is reserved for app-tab search/filter icon buttons.
        headerActions = new LinearLayout(app); headerActions.setOrientation(LinearLayout.HORIZONTAL);
        headerActions.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        header.addView(headerActions, new LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT));
        card.addView(header, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));

        // capsule tab bar
        LinearLayout tabs = new LinearLayout(app); tabs.setOrientation(LinearLayout.HORIZONTAL);
        tabs.setBackground(round(C_row, C_border, 50));
        tabs.setPadding(dp(app, 3), dp(app, 3), dp(app, 3), dp(app, 3));
        LinearLayout.LayoutParams tabsP = new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        tabsP.topMargin = dp(app, 14);
        card.addView(tabs, tabsP);
        final TextView tabSpace = tabButton(app, "空间管理", true);
        final TextView tabApp = tabButton(app, "应用管理", false);
        tabSpace.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { haptic(v); tab = TAB_SPACE; render(app, card, tabSpace, tabApp); } });
        tabApp.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { haptic(v); tab = TAB_APP; render(app, card, tabSpace, tabApp); } });
        tabs.addView(tabSpace, new LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f));
        tabs.addView(tabApp, new LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f));

        // content + footer are rebuilt on tab switch
        tab = TAB_SPACE;
        render(app, card, tabSpace, tabApp);

        WindowManager.LayoutParams params = new WindowManager.LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                        | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
                        | WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
                android.graphics.PixelFormat.TRANSLUCENT);
        params.gravity = Gravity.CENTER;
        try { wm.addView(shade, params); manager = wm; root = shade; }
        catch (Throwable t) { toast(app, "悬浮窗显示失败：" + t.getMessage()); return false; }
        setupBackdropBlur(backdrop, dp(app, CARD_RADIUS_DP), dp(app, BLUR_RADIUS_DP),
                dark ? 0x661C1C1E : 0x66F5F5F7, 1);
        return true;
    }

    /** Java port of cebian's LocalFrostedGlassBackdrop.setupBackgroundBlur(). Falls back to
     *  the existing solid rounded drawable when the ROM has no cross-window blur or the
     *  window is software-rendered. One post retry covers a fresh overlay whose ViewRootImpl
     *  is not ready at addView() time. */
    private static void setupBackdropBlur(final View view, final float cornerPx, final int blurPx,
                                          final int tint, final int retriesLeft) {
        if (view == null) return;
        try {
            if (view.isAttachedToWindow() && !view.isHardwareAccelerated()) return;
            Drawable blur = view.getBackground();
            if (blur == null || !blur.getClass().getName().contains("BackgroundBlurDrawable")) {
                Drawable created = createBlurDrawable(view);
                if (created == null) {
                    if (retriesLeft > 0) view.post(new Runnable() { public void run() {
                        if (view.isAttachedToWindow()) setupBackdropBlur(view, cornerPx, blurPx, tint, retriesLeft - 1);
                    } });
                    return;
                }
                view.setBackground(created);
                blur = created;
            }
            Method setBlurRadius = blur.getClass().getMethod("setBlurRadius", Integer.TYPE);
            Method setCornerRadius = blur.getClass().getMethod("setCornerRadius", Float.TYPE);
            Method setColor = blur.getClass().getMethod("setColor", Integer.TYPE);
            setBlurRadius.invoke(blur, blurPx);
            setCornerRadius.invoke(blur, cornerPx);
            setColor.invoke(blur, tint);
            view.postInvalidateOnAnimation();
        } catch (Throwable ignored) {
            // Keep the solid rounded fallback already installed on the view.
        }
    }

    private static Drawable createBlurDrawable(View view) {
        try {
            Method getViewRootImpl = View.class.getDeclaredMethod("getViewRootImpl");
            getViewRootImpl.setAccessible(true);
            Object rootImpl = getViewRootImpl.invoke(view);
            if (rootImpl == null) return null;
            Method create;
            try { create = rootImpl.getClass().getMethod("createBackgroundBlurDrawable"); }
            catch (NoSuchMethodException hidden) {
                create = rootImpl.getClass().getDeclaredMethod("createBackgroundBlurDrawable");
                create.setAccessible(true);
            }
            Object created = create.invoke(rootImpl);
            return created instanceof Drawable ? (Drawable) created : null;
        } catch (Throwable ignored) { return null; }
    }

    private static TextView tabButton(Context app, String text, boolean selected) {
        TextView v = new TextView(app); v.setText(text); v.setTextSize(13);
        v.setGravity(Gravity.CENTER); v.setPadding(dp(app, 6), dp(app, 9), dp(app, 6), dp(app, 9));
        styleTab(v, selected);
        return v;
    }
    private static void styleTab(TextView v, boolean selected) {
        v.setBackground(round(selected ? C_accentBg : Color.TRANSPARENT, Color.TRANSPARENT, 50));
        v.setTextColor(selected ? C_accent : C_muted);
        v.setTypeface(Typeface.DEFAULT, selected ? Typeface.BOLD : Typeface.NORMAL);
    }

    /** Rebuild content region after header(0)+tabs(1): app tab gets a fixed selector(2),
     *  then a weight=1 scrolling list; space tab gets only the scrolling list. Footer last. */
    private static synchronized void render(final Context app, LinearLayout card, TextView tabSpace, TextView tabApp) {
        styleTab(tabSpace, tab == TAB_SPACE); styleTab(tabApp, tab == TAB_APP);
        // The card is rebuilt here, so the inline search field is gone. Closing search
        // always clears the keyword and returns the grid to the current space.
        searchOpen = false; appQuery = ""; appSearchField = null; searchPanel = null; miniIconViews.clear();
        renamePanel = null; renameField = null;
        // Drop everything after header+tabs; otherwise a previous tab's view stays
        // and both tab contents stack up on every switch.
        while (card.getChildCount() > 2) card.removeViewAt(2);

        // App tab: pinned space selector (outside ScrollView so it never scrolls away).
        final LinearLayout pinned;
        if (tab == TAB_APP) {
            LinearLayout p = new LinearLayout(app); p.setOrientation(LinearLayout.VERTICAL);
            pinned = p;
            LinearLayout.LayoutParams pinP = new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
            pinP.topMargin = dp(app, 10);
            card.addView(pinned, pinP);
        } else pinned = null;

        // Scrolling content fills the remaining fixed height.
        final ScrollView list = new ScrollView(app);
        list.setVerticalScrollBarEnabled(false); list.setHorizontalScrollBarEnabled(false);
        list.setFillViewport(true);
        final LinearLayout rows = new LinearLayout(app); rows.setOrientation(LinearLayout.VERTICAL);
        list.addView(rows, new ScrollView.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
        LinearLayout.LayoutParams listP = new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f);
        listP.topMargin = dp(app, 10);
        card.addView(list, listP);

        LinearLayout footer = new LinearLayout(app); footer.setOrientation(LinearLayout.HORIZONTAL);
        footer.setTag("mini:footer");
        footer.setGravity(Gravity.CENTER_VERTICAL);
        // Consume taps inside the footer so a missed capsule button can never fall through
        // to the outside-tap scrim and dismiss the whole panel.
        footer.setClickable(true);
        footer.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { } });
        LinearLayout.LayoutParams footerP = new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        footerP.topMargin = dp(app, 12);
        card.addView(footer, footerP);

        // Top-right header actions only on the app tab; the X close button is gone.
        if (headerActions != null) {
            headerActions.removeAllViews();
            if (tab == TAB_SPACE) {
                ImageView addIcon = iconButton(app, MainActivity.VecIcon.PLUS,
                        C_accent, C_accentBg, new View.OnClickListener() {
                            public void onClick(View v) { haptic(v); showSpaceManagerDialog(app, card, tabSpace, tabApp); }
                        });
                headerActions.addView(addIcon, new LinearLayout.LayoutParams(dp(app, 34), dp(app, 34)));
            }
            if (tab == TAB_APP && pinned != null) {
                ImageView searchIcon = iconButton(app, MainActivity.VecIcon.SEARCH,
                        appQuery.isEmpty() ? C_muted : C_accent, C_row, new View.OnClickListener() {
                            public void onClick(View v) { haptic(v); toggleSearchPanel(app, pinned, rows, footer, card, tabSpace, tabApp); }
                        });
                headerActions.addView(searchIcon, new LinearLayout.LayoutParams(dp(app, 34), dp(app, 34)));
                final ImageView filterIcon = iconButton(app, MainActivity.VecIcon.FILTER,
                        miniOnlyMulti ? C_accent : C_muted, miniOnlyMulti ? C_accentBg : C_row,
                        new View.OnClickListener() { public void onClick(View v) {
                            haptic(v);
                            if (searchOpen) { toast(app, "请先关闭搜索"); return; }
                            if (appUserId == 0) { toast(app, "主空间不参与多开过滤"); return; }
                            miniOnlyMulti = !miniOnlyMulti;
                            app.getSharedPreferences(PREF_UI, 0).edit()
                                    .putBoolean(KEY_MINI_ONLY_MULTI, miniOnlyMulti).apply();
                            ImageView btn = (ImageView) v;
                            btn.setColorFilter(miniOnlyMulti ? C_accent : C_muted,
                                    android.graphics.PorterDuff.Mode.SRC_IN);
                            btn.setBackground(round(miniOnlyMulti ? C_accentBg : C_row, C_border, 50));
                            drawMiniAppGrid(app, rows, footer, card, tabSpace, tabApp);
                        }});
                LinearLayout.LayoutParams fp = new LinearLayout.LayoutParams(dp(app, 34), dp(app, 34));
                fp.leftMargin = dp(app, 6);
                headerActions.addView(filterIcon, fp);
            }
        }

        addMessage(rows, "正在读取…", C_muted);
        if (tab == TAB_SPACE) loadSpaces(app, rows, list, footer, card, tabSpace, tabApp);
        else loadApps(app, pinned, rows, list, footer, card, tabSpace, tabApp);
    }

    private static void loadSpaces(final Context app, final LinearLayout rows, final ScrollView list,
                                   final LinearLayout footer, final LinearLayout card,
                                   final TextView tabSpace, final TextView tabApp) {
        new Thread(new Runnable() { public void run() {
            Bundle resultTmp = null; String err = null;
            try { resultTmp = ProfileRpc.call("list-spaces", null, -1); }
            catch (Throwable t) { err = t.getMessage(); }
            final Bundle result = resultTmp; final String finalErr = err;
            MAIN.post(new Runnable() { public void run() {
                if (root == null || tab != TAB_SPACE) return;
                rows.removeAllViews();
                if (result == null || result.containsKey("error")) {
                    addMessage(rows, "读取失败：" + (finalErr != null ? finalErr : result.getString("error")), C_muted); return;
                }
                final int[] ids = result.getIntArray("ids");
                final String[] names = result.getStringArray("names");
                final String[] states = result.getStringArray("states");
                final boolean[] owned = result.getBooleanArray("owned");
                if (ids == null || names == null || states == null || ids.length == 0) { addMessage(rows, "未发现可用空间", C_muted); return; }
                spaceIds = ids; spaceNames = names; spaceStates = states; spaceOwned = owned;
                // 3-column grid, same geometry as the app grid for a consistent look.
                GridLayout grid = new GridLayout(app);
                grid.setColumnCount(3);
                grid.setAlignmentMode(GridLayout.ALIGN_BOUNDS);
                Set<Integer> valid = new LinkedHashSet<Integer>();
                for (int i = 0; i < ids.length; i++) {
                    final int id = ids[i];
                    // Stock clone (999) is system-owned but still supports enable/disable;
                    // only deletion must be reserved for module-owned spaces.
                    boolean selectable = id == CloneSlots.STOCK
                            || (owned != null && i < owned.length && owned[i]);
                    if (!selectable) { selectedSpaces.remove(id); }
                    else valid.add(id);
                    final String name = names[i], state = i < states.length ? states[i] : "";
                    GridLayout.LayoutParams cellLp = new GridLayout.LayoutParams();
                    cellLp.width = 0; cellLp.height = LayoutParams.WRAP_CONTENT;
                    cellLp.columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f);
                    cellLp.setMargins(dp(app, 4), dp(app, 4), dp(app, 4), dp(app, 4));
                    grid.addView(spaceCell(app, id, name, state, selectable, footer, card, tabSpace, tabApp), cellLp);
                }
                rows.addView(grid, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
                selectedSpaces.retainAll(valid);
                renderSpaceFooter(app, footer, card, tabSpace, tabApp);
            }});
        }}, "MiApp-mini-spaces").start();
    }

    /** Split "系统分身（应用2）" / "分身 4（xxx）" into main label + small subtitle. */
    private static String[] splitSpaceLabel(String name) {
        String n = name == null ? "未知空间" : name;
        int a = n.indexOf('（'), b = n.lastIndexOf('）');
        if (a > 0 && b > a) return new String[]{ n.substring(0, a).trim(), n.substring(a + 1, b).trim() };
        return new String[]{ n, "" };
    }
    /** [textColor, backgroundColor] for a space state badge, consistent light/dark. */
    private static int[] stateColors(String s) {
        if (s != null && s.contains("运行中")) return new int[]{ Color.parseColor("#7BC69A"), Color.parseColor("#1E3B2C") };
        if (s != null && s.contains("未解锁")) return new int[]{ Color.parseColor("#F0B25E"), Color.parseColor("#4A3518") };
        if (s != null && (s.contains("已禁用") || s.contains("静默") || s.contains("不存在")))
            return new int[]{ Color.parseColor("#F08A7E"), Color.parseColor("#4A2320") };
        return new int[]{ C_muted, C_row };
    }
    /** Space card in the 3-column grid; mirrors appCell's geometry (icon + label + state). */
    private static View spaceCell(final Context app, final int id, final String name, final String state,
                                  final boolean selectable, final LinearLayout footer, final LinearLayout card,
                                  final TextView tabSpace, final TextView tabApp) {
        final LinearLayout cell = new LinearLayout(app); cell.setOrientation(LinearLayout.VERTICAL);
        cell.setGravity(Gravity.CENTER_HORIZONTAL);
        final boolean sel = selectedSpaces.contains(id);
        cell.setBackground(round(sel ? C_rowSel : C_row, sel ? C_accent : C_border, 16));
        cell.setPadding(dp(app, 6), dp(app, 10), dp(app, 6), dp(app, 8));
        // Space icon: vector glyph in a tinted box, same 36dp footprint as an app icon.
        int kind = id == 0 ? MainActivity.VecIcon.PHONE
                : id == CloneSlots.STOCK ? MainActivity.VecIcon.STORAGE : MainActivity.VecIcon.TREE;
        ImageView image = new ImageView(app);
        MainActivity.VecIcon glyph = new MainActivity.VecIcon(kind);
        glyph.setColorFilter(selectable ? C_accent : C_muted, android.graphics.PorterDuff.Mode.SRC_IN);
        image.setImageDrawable(glyph);
        image.setBackground(round(C_accentBg, Color.TRANSPARENT, 12));
        image.setPadding(dp(app, 6), dp(app, 6), dp(app, 6), dp(app, 6));
        image.setLayoutParams(new LinearLayout.LayoutParams(dp(app, 36), dp(app, 36)));
        cell.addView(image);
        String[] parts = splitSpaceLabel(name);
        TextView label = new TextView(app); label.setText(parts[0]); label.setTextSize(11);
        label.setTextColor(selectable ? C_ink : C_muted); label.setGravity(Gravity.CENTER);
        label.setSingleLine(true); label.setEllipsize(TextUtils.TruncateAt.END);
        cell.addView(label, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
        // Small subtitle (应用2 / MiApp XSpace 999 ...) under the main name.
        if (!parts[1].isEmpty()) {
            TextView sub = new TextView(app); sub.setText(parts[1]); sub.setTextSize(9);
            sub.setTextColor(C_muted); sub.setGravity(Gravity.CENTER);
            sub.setSingleLine(true); sub.setEllipsize(TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
            sp.topMargin = dp(app, 1); cell.addView(sub, sp);
        }
        // State badge, consistent with the app grid's status line.
        int[] sc = stateColors(state);
        TextView st = new TextView(app); st.setText(state); st.setTextSize(9);
        st.setTextColor(sc[0]); st.setBackground(round(sc[1], Color.TRANSPARENT, 8));
        st.setPadding(dp(app, 5), dp(app, 2), dp(app, 5), dp(app, 2));
        st.setGravity(Gravity.CENTER); st.setSingleLine(true); st.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams stLp = new LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
        stLp.topMargin = dp(app, 3); cell.addView(st, stLp);
        // Unlocked profiles get a small "解锁" chip (same pattern as the old row).
        if (state.contains("未解锁")) {
            TextView unlock = new TextView(app); unlock.setText("解锁"); unlock.setTextSize(9);
            unlock.setTextColor(C_accent);
            unlock.setPadding(dp(app, 6), dp(app, 2), dp(app, 6), dp(app, 2));
            unlock.setBackground(round(C_accentBg, C_accentBg, 50));
            LinearLayout.LayoutParams ulp = new LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
            ulp.topMargin = dp(app, 3); unlock.setLayoutParams(ulp);
            unlock.setOnClickListener(new View.OnClickListener() { public void onClick(View v) {
                haptic(v); unlockWithStoredPin(app, id, name, card, tabSpace, tabApp);
            }});
            cell.addView(unlock);
        }
        if (selectable) cell.setOnClickListener(new View.OnClickListener() { public void onClick(View v) {
            haptic(v);
            // Local selection update only: no render(), which would tear down the grid.
            final boolean nowSel;
            if (selectedSpaces.contains(id)) { selectedSpaces.remove(id); nowSel = false; }
            else { selectedSpaces.add(id); nowSel = true; }
            cell.setBackground(round(nowSel ? C_rowSel : C_row, nowSel ? C_accent : C_border, 16));
            renderSpaceFooter(app, footer, card, tabSpace, tabApp);
        }});
        return cell;
    }

    private static void renderSpaceFooter(Context app, LinearLayout footer, final LinearLayout card,
                                          final TextView tabSpace, final TextView tabApp) {
        footer.removeAllViews();
        TextView enable = pill(app, "启用", C_accent, C_accentBg, selectedSpaces.isEmpty());
        TextView disable = pill(app, "禁用", C_danger, C_dangerBg, selectedSpaces.isEmpty());
        enable.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { haptic(v); batchSpace(app, "enable", card, tabSpace, tabApp); } });
        disable.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { haptic(v); batchSpace(app, "disable", card, tabSpace, tabApp); } });
        final boolean renameDisabled = selectedSpaces.isEmpty() || selectedSpaces.size() > 1;
        final TextView rename = pill(app, "重命名", C_accent, C_accentBg, renameDisabled);
        // Keep the capsule clickable even when visually disabled so the tap is consumed and
        // can never fall through to the outside-tap scrim and dismiss the panel.
        rename.setEnabled(true);
        rename.setClickable(true);
        rename.setOnClickListener(new View.OnClickListener() { public void onClick(View v) {
            haptic(v);
            if (renameDisabled) {
                toast(app, selectedSpaces.isEmpty() ? "请先选择一个空间" : "一次只能重命名一个空间");
                return;
            }
            int pick = selectedSpaces.iterator().next();
            String label = spaceName(pick);
            showRenameInline(app, pick, label, card, tabSpace, tabApp);
        }});
        footer.addView(enable, new LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f));
        LinearLayout.LayoutParams gp = new LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f); gp.leftMargin = dp(app, 8);
        footer.addView(disable, gp);
        LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f); rp.leftMargin = dp(app, 8);
        footer.addView(rename, rp);
    }

    /** Inline rename field inside the overlay card. Same reason as toggleSearchPanel(): an
     *  AlertDialog built with the application context has no valid window token from an
     *  overlay, so the input never appeared and the card vanished on some MIUI builds. */
    private static void showRenameInline(final Context app, final int id, final String label,
                                         final LinearLayout card, final TextView tabSpace, final TextView tabApp) {
        if (id == 0) { toast(app, "机主空间不能重命名"); return; }
        String[] parts = splitSpaceLabel(label == null ? "" : label);
        final String mainSeed = parts[0], subSeed = parts[1];
        if (renamePanel != null && renamePanel.getParent() == card) card.removeView(renamePanel);

        final LinearLayout panel = new LinearLayout(app);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setBackground(round(C_row, C_border, 12));
        panel.setPadding(dp(app, 12), dp(app, 8), dp(app, 12), dp(app, 8));
        TextView title = new TextView(app);
        title.setText("重命名空间"); title.setTextSize(12); title.setTextColor(C_accent);
        panel.addView(title, new LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT));

        final EditText mainInput = new EditText(app);
        mainInput.setHint("空间名称"); mainInput.setText(mainSeed); mainInput.setSingleLine(true);
        mainInput.setBackground(null); mainInput.setTextColor(C_ink); mainInput.setHintTextColor(C_muted);
        mainInput.setTextSize(14);
        LinearLayout.LayoutParams mp = new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        mp.topMargin = dp(app, 4);
        panel.addView(mainInput, mp);
        final EditText subInput = new EditText(app);
        subInput.setHint("副标（可留空，如 应用2）"); subInput.setText(subSeed); subInput.setSingleLine(true);
        subInput.setBackground(null); subInput.setTextColor(C_ink); subInput.setHintTextColor(C_muted);
        subInput.setTextSize(13);
        LinearLayout.LayoutParams sp2 = new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        sp2.topMargin = dp(app, 2);
        panel.addView(subInput, sp2);

        LinearLayout actions = new LinearLayout(app); actions.setOrientation(LinearLayout.HORIZONTAL);
        actions.setGravity(Gravity.END);
        LinearLayout.LayoutParams ap = new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        ap.topMargin = dp(app, 4);
        panel.addView(actions, ap);
        TextView cancel = pill(app, "取消", C_muted, C_row, false);
        TextView save = pill(app, "保存", C_accent, C_accentBg, false);
        cancel.setOnClickListener(new View.OnClickListener() { public void onClick(View v) {
            haptic(v); hideKeyboard(app, mainInput);
            if (panel.getParent() == card) card.removeView(panel);
            renamePanel = null; renameField = null;
        }});
        save.setOnClickListener(new View.OnClickListener() { public void onClick(View v) {
            haptic(v);
            final String main = mainInput.getText().toString().trim();
            final String sub = subInput.getText().toString().trim();
            if (main.isEmpty()) { toast(app, "空间名称不能为空"); return; }
            final String next = sub.isEmpty() ? main : main + "（" + sub + "）";
            hideKeyboard(app, mainInput);
            if (panel.getParent() == card) card.removeView(panel);
            renamePanel = null; renameField = null;
            new Thread(new Runnable() { public void run() {
                String err = null;
                try {
                    Bundle r = ProfileRpc.call("rename-space", next, id);
                    if (r != null && r.containsKey("error")) err = r.getString("error");
                } catch (Throwable t) { err = t.getMessage(); }
                final String fe = err;
                MAIN.post(new Runnable() { public void run() {
                    toast(app, fe == null ? "已重命名为 " + next : "重命名失败：" + fe);
                    render(app, card, tabSpace, tabApp);
                }});
            }}, "MiApp-mini-rename").start();
        }});
        LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(dp(app, 72), LayoutParams.WRAP_CONTENT);
        actions.addView(cancel, cp);
        LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(dp(app, 72), LayoutParams.WRAP_CONTENT);
        sp.leftMargin = dp(app, 8);
        actions.addView(save, sp);

        // Insert just below the tabs, above the scrolling list.
        LinearLayout.LayoutParams pp = new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        pp.topMargin = dp(app, 8);
        card.addView(panel, 2, pp);
        renamePanel = panel; renameField = mainInput;
        mainInput.post(new Runnable() { public void run() {
            mainInput.requestFocus();
            InputMethodManager imm = (InputMethodManager) app.getSystemService(Context.INPUT_METHOD_SERVICE);
            if (imm != null) imm.showSoftInput(mainInput, InputMethodManager.SHOW_IMPLICIT);
        }});
    }

    private static void batchSpace(Context app, String action, final LinearLayout card, final TextView tabSpace, final TextView tabApp) {
        final List<Integer> ids = new ArrayList<Integer>(selectedSpaces);
        if (ids.isEmpty()) return;
        final boolean disable = "disable".equals(action);
        new Thread(new Runnable() { public void run() {
            int ok = 0; String err = null; int stillLocked = 0;
            for (int id : ids) try {
                if (disable) {
                    // 1.0.42: overlay 「禁用」 follows the main UI semantics — really stop
                    // the workspace via set-space-state disable / stopUser(id, true, null).
                    // 1.0.37 enable replays the cached unified challenge, so re-enable can
                    // recover unlocked even though stopUser clears the CE key.
                    Bundle r = ProfileRpc.call("set-space-state", "disable", id);
                    if (r != null && !r.containsKey("error")) ok++;
                    else err = r == null ? "empty reply" : r.getString("error");
                } else {
                    // 1.0.38: enabling must reuse the verified 1.0.37 path — startProfile
                    // plus replay of the owner's cached unified challenge — otherwise a
                    // profile stopped by the main UI (stopUser cleared CE) stays 未解锁.
                    Bundle state = ProfileRpc.call("set-space-state", "enable", id);
                    if (state == null || state.containsKey("error")) {
                        err = state == null ? "empty reply" : state.getString("error");
                        continue;
                    }
                    if (state.containsKey("unlocked") && !state.getBoolean("unlocked")) stillLocked++;
                    // Compatibility: restore app states left frozen by older builds or by
                    // the app-management tab. The stock profile (999) rejects freeze/unfreeze;
                    // enable above already made it running+unlocked, so don't count that as error.
                    Bundle r = ProfileRpc.call("set-space-freeze", "unfreeze", id);
                    if (r != null && !r.containsKey("error")) ok++;
                    else if (id == CloneSlots.STOCK) ok++;
                    else err = r == null ? "empty reply" : r.getString("error");
                }
            } catch (Throwable t) { err = t.getMessage(); }
            final int done = ok; final String finalErr = err; final int locked = stillLocked;
            MAIN.post(new Runnable() { public void run() {
                String msg = (disable ? "已关闭工作空间" : "已启用") + " " + done + " 个空间";
                if (locked > 0) msg += "；" + locked + " 个仍锁定，需重启解锁";
                if (finalErr != null) msg += "；" + finalErr;
                toast(app, msg);
                render(app, card, tabSpace, tabApp);
            }});
        }}, "MiApp-mini-batch-space").start();
    }

    // ---------------- app tab ----------------
    /** All RPC work happens on one background thread: fetch the space list (now including
     *  the owner), the app list for the chosen user, plus real icons via the app-local
     *  AppIcons loader; then post ONE immutable snapshot to the UI thread. Search and the
     *  multi-open filter are applied locally against that snapshot — no re-fetch. */
    private static void loadApps(final Context app, final LinearLayout pinned, final LinearLayout rows, final ScrollView list,
                                 final LinearLayout footer, final LinearLayout card,
                                 final TextView tabSpace, final TextView tabApp) {
        final LinearLayout appRows = rows;
        appRows.removeAllViews();
        final int generation = ++miniLoadGeneration;
        new Thread(new Runnable() { public void run() {
            Bundle spaces = null;
            if (spaceIds == null || spaceIds.length == 0) {
                try { spaces = ProfileRpc.call("list-spaces", null, -1); } catch (Throwable ignored) { }
                if (spaces != null && !spaces.containsKey("error")) {
                    spaceIds = spaces.getIntArray("ids"); spaceNames = spaces.getStringArray("names");
                    spaceStates = spaces.getStringArray("states"); spaceOwned = spaces.getBooleanArray("owned");
                }
            }
            // Owner space is intentionally NOT a chip: the search button queries it on
            // demand instead, which keeps this list short and loading fast.
            final List<Integer> candidates = new ArrayList<Integer>();
            if (spaceIds != null) for (int id : spaceIds)
                if (id != 0) candidates.add(Integer.valueOf(id));
            int target = -1;
            if (!candidates.isEmpty()) {
                if (appUserId < 0 || !candidates.contains(Integer.valueOf(appUserId))) target = candidates.get(0).intValue();
                else target = appUserId;
            }
            Bundle result = null; String err = null;
            if (target >= 0) {
                try { result = ProfileRpc.call("list-space-packages", null, target); }
                catch (Throwable t) { err = t.getMessage(); }
            } else err = "无可用空间";
            final int finalTarget = target;
            final Bundle finalResult = result;
            final String finalErr = err;
            MAIN.post(new Runnable() { public void run() {
                if (root == null || tab != TAB_APP || generation != miniLoadGeneration) return;
                appUserId = finalTarget;
                // pinned: horizontal space selector (owner is searched on demand, not listed)
                LinearLayout selector = new LinearLayout(app); selector.setOrientation(LinearLayout.HORIZONTAL);
                HorizontalScrollView hs = new HorizontalScrollView(app); hs.setHorizontalScrollBarEnabled(false);
                hs.addView(selector);
                pinned.removeAllViews();
                LinearLayout.LayoutParams hsP = new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
                hsP.bottomMargin = dp(app, 2);
                pinned.addView(hs, hsP);
                TextView selectedChip = null;
                for (final int id : candidates) {
                    TextView chip = new TextView(app);
                    chip.setText(spaceName(id)); chip.setTextSize(12);
                    chip.setPadding(dp(app, 10), dp(app, 6), dp(app, 10), dp(app, 6));
                    styleChip(chip, id == appUserId);
                    if (id == appUserId) selectedChip = chip;
                    chip.setOnClickListener(new View.OnClickListener() { public void onClick(View v) {
                        haptic(v);
                        if (appUserId == id) {
                            centerMiniSpaceChip((HorizontalScrollView) chip.getParent().getParent(), v);
                            return;
                        }
                        appUserId = id; selectedApps.clear();
                        // Reload only the app area (pinned chips + grid), not the whole card.
                        // render() removed header/tabs and re-added them, which flashed on
                        // every space switch. loadApps() keeps header/tabs intact.
                        for (int k = 0; k < selector.getChildCount(); k++) {
                            View child = selector.getChildAt(k);
                            if (child instanceof TextView) styleChip((TextView) child, child == v);
                        }
                        appRows.removeAllViews();
                        addMessage(appRows, "正在读取…", C_muted);
                        loadApps(app, pinned, rows, list, footer, card, tabSpace, tabApp);
                    }});
                    LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
                    cp.rightMargin = dp(app, 6);
                    selector.addView(chip, cp);
                }
                centerMiniSpaceChip(hs, selectedChip);
                if (finalResult == null || finalResult.containsKey("error")) {
                    appRows.removeAllViews();
                    addMessage(appRows, "读取应用失败：" + (finalErr != null ? finalErr : finalResult.getString("error")), C_muted);
                    return;
                }
                String[] pkgs = finalResult.getStringArray("packages");
                String[] labels = finalResult.getStringArray("labels");
                boolean[] system = finalResult.getBooleanArray("system");
                boolean[] frozen = finalResult.getBooleanArray("frozen");
                boolean[] multi = finalResult.getBooleanArray("multi");
                int count = pkgs == null ? 0 : pkgs.length;
                Parcelable[] rawIcons = finalResult.getParcelableArray("icons");
                if (rawIcons != null && pkgs != null) for (int i = 0; i < count && i < rawIcons.length; i++)
                    if (rawIcons[i] instanceof Bitmap) AppIcons.put(pkgs[i], (Bitmap) rawIcons[i]);
                miniApps = new MiniAppSnapshot(pkgs, labels, system, frozen, multi);
                // Render immediately with cached/placeholder icons, then fill icons batch by
                // batch. The card no longer waits for hundreds of icon lookups.
                drawMiniAppGrid(app, rows, footer, card, tabSpace, tabApp);
                List<String> ordered = orderedMiniIconPackages(miniApps, appQuery, miniOnlyMulti, finalTarget);
                for (int start = 0; start < ordered.size(); start += 40) {
                    if (generation != miniLoadGeneration) return;
                    List<String> batch = ordered.subList(start, Math.min(ordered.size(), start + 40));
                    AppIcons.prefetchFromServer(batch, finalTarget);
                    for (String pkg : batch) if (AppIcons.cached(pkg) == null) AppIcons.loadLocal(app, pkg);
                    MAIN.post(new Runnable() { public void run() {
                        if (root != null && tab == TAB_APP && generation == miniLoadGeneration) refreshMiniIcons(app);
                    }});
                }
            }});
        }}, "MiApp-mini-apps-" + generation).start();
    }

    /** Render the app grid purely from the current snapshot + local search/filter state. */
    private static void drawMiniAppGrid(final Context app, final LinearLayout rows, final LinearLayout footer,
                                        final LinearLayout card, final TextView tabSpace, final TextView tabApp) {
        if (root == null || tab != TAB_APP) return;
        rows.removeAllViews();
        miniIconViews.clear();
        // Search mode is ALWAYS owner-space only; chips still show clone spaces only.
        MiniAppSnapshot snap = searchOpen ? ownerApps : miniApps;
        final int actionUserId = searchOpen ? 0 : appUserId;
        if (searchOpen && snap == null) {
            addMessage(rows, ownerAppsLoading ? "正在读取主空间应用…" : "主空间应用读取失败", C_muted);
            return;
        }
        if (snap == null || snap.size() == 0) {
            addMessage(rows, searchOpen ? "主空间没有应用" : "该空间暂无应用", C_muted);
            return;
        }
        String q = appQuery == null ? "" : appQuery.trim().toLowerCase(java.util.Locale.ROOT);
        GridLayout grid = new GridLayout(app);
        grid.setColumnCount(3);
        grid.setAlignmentMode(GridLayout.ALIGN_BOUNDS);
        List<String> valid = new ArrayList<String>();
        int shown = 0;
        for (int i = 0; i < snap.size(); i++) {
            String pkg = snap.packages[i]; if (pkg == null) continue;
            String label = i < snap.labels.length ? snap.labels[i] : pkg;
            boolean sys = i < snap.system.length && snap.system[i];
            boolean frz = i < snap.frozen.length && snap.frozen[i];
            boolean mlt = i < snap.multi.length && snap.multi[i];
            if (miniOnlyMulti && !searchOpen && actionUserId != 0 && !mlt) continue;
            if (!q.isEmpty() && !label.toLowerCase(java.util.Locale.ROOT).contains(q)
                    && !pkg.toLowerCase(java.util.Locale.ROOT).contains(q)) continue;
            shown++;
            if (sys) selectedApps.remove(pkg); else valid.add(pkg);
            GridLayout.LayoutParams cellLp = new GridLayout.LayoutParams();
            cellLp.width = 0; cellLp.height = LayoutParams.WRAP_CONTENT;
            cellLp.columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f);
            cellLp.setMargins(dp(app, 4), dp(app, 4), dp(app, 4), dp(app, 4));
            grid.addView(appCell(app, pkg, label, sys, frz, AppIcons.cached(pkg), mlt,
                    actionUserId, footer, card, tabSpace, tabApp), cellLp);
        }
        selectedApps.retainAll(valid);
        if (shown == 0) addMessage(rows, "没有匹配的应用", C_muted);
        else rows.addView(grid, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
        renderAppFooter(app, footer, card, tabSpace, tabApp);
    }

    /** Small square icon button used by the app-tab controls. */
    private static ImageView iconButton(Context app, int kind, int tint, int bg, View.OnClickListener click) {
        ImageView v = new ImageView(app);
        MainActivity.VecIcon icon = new MainActivity.VecIcon(kind);
        icon.setColorFilter(tint, android.graphics.PorterDuff.Mode.SRC_IN);
        v.setImageDrawable(icon);
        v.setBackground(round(bg, C_border, 50));
        v.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        v.setPadding(dp(app, 8), dp(app, 8), dp(app, 8), dp(app, 8));
        v.setOnClickListener(click);
        return v;
    }
    /** Inline search field inside the card. A Dialog with an application context has no
     *  valid window token from an overlay and was making the card disappear; keeping the
     *  field in the overlay window lets MIUI's IME attach normally. */
    private static void toggleSearchPanel(final Context app, final LinearLayout pinned, final LinearLayout rows,
                                          final LinearLayout footer, final LinearLayout card,
                                          final TextView tabSpace, final TextView tabApp) {
        if (searchOpen) {
            // Closing the search box clears the keyword and goes back to the current space.
            searchOpen = false;
            appQuery = "";
            hideKeyboard(app, appSearchField);
            if (searchPanel != null) pinned.removeView(searchPanel);
            searchPanel = null; appSearchField = null;
            drawMiniAppGrid(app, rows, footer, card, tabSpace, tabApp);
            return;
        }
        searchOpen = true;
        appQuery = "";
        ensureOwnerApps(app, rows, footer, card, tabSpace, tabApp);
        LinearLayout panel = new LinearLayout(app); panel.setOrientation(LinearLayout.HORIZONTAL);
        panel.setGravity(Gravity.CENTER_VERTICAL);
        panel.setBackground(round(C_row, C_border, 12));
        panel.setPadding(dp(app, 10), dp(app, 4), dp(app, 6), dp(app, 4));
        final EditText input = new EditText(app);
        input.setInputType(InputType.TYPE_CLASS_TEXT);
        input.setHint("搜索主空间应用 / 包名");
        input.setText(appQuery);
        input.setSingleLine(true);
        input.setBackground(null);
        input.setTextColor(C_ink);
        input.setHintTextColor(C_muted);
        input.setTextSize(13);
        input.addTextChangedListener(new android.text.TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            public void onTextChanged(CharSequence s, int a, int b, int c) {
                appQuery = s == null ? "" : s.toString();
                drawMiniAppGrid(app, rows, footer, card, tabSpace, tabApp);
            }
            public void afterTextChanged(android.text.Editable s) { }
        });
        panel.addView(input, new LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f));
        TextView clear = new TextView(app); clear.setText("✕"); clear.setTextSize(15);
        clear.setTextColor(C_muted); clear.setPadding(dp(app, 8), dp(app, 4), dp(app, 4), dp(app, 4));
        clear.setOnClickListener(new View.OnClickListener() { public void onClick(View v) {
            appQuery = ""; input.setText(""); drawMiniAppGrid(app, rows, footer, card, tabSpace, tabApp);
        }});
        panel.addView(clear, new LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT));
        LinearLayout.LayoutParams pp = new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        pp.topMargin = dp(app, 6);
        pinned.addView(panel, pp);
        searchPanel = panel; appSearchField = input;
        input.post(new Runnable() { public void run() {
            input.requestFocus();
            InputMethodManager imm = (InputMethodManager) app.getSystemService(Context.INPUT_METHOD_SERVICE);
            if (imm != null) imm.showSoftInput(input, InputMethodManager.SHOW_IMPLICIT);
        }});
    }
    private static void hideKeyboard(Context app, View v) {
        if (v == null) return;
        try {
            InputMethodManager imm = (InputMethodManager) app.getSystemService(Context.INPUT_METHOD_SERVICE);
            if (imm != null) imm.hideSoftInputFromWindow(v.getWindowToken(), 0);
        } catch (Throwable ignored) { }
    }
    /** Visible/filtered packages first so the first icon batches cover the screen. */
    private static List<String> orderedMiniIconPackages(MiniAppSnapshot snap, String query,
                                                        boolean onlyMulti, int userId) {
        List<String> first = new ArrayList<String>(), rest = new ArrayList<String>();
        String q = query == null ? "" : query.trim().toLowerCase(java.util.Locale.ROOT);
        for (int i = 0; i < snap.size(); i++) {
            String pkg = snap.packages[i]; if (pkg == null) continue;
            String label = i < snap.labels.length ? snap.labels[i] : pkg;
            boolean wanted = (!q.isEmpty() && (label.toLowerCase(java.util.Locale.ROOT).contains(q)
                    || pkg.toLowerCase(java.util.Locale.ROOT).contains(q)))
                    || (onlyMulti && userId != 0 && i < snap.multi.length && snap.multi[i]);
            (wanted ? first : rest).add(pkg);
        }
        first.addAll(rest);
        return first;
    }
    /** UI-thread only: paint newly loaded icons without rebuilding the grid. */
    private static void refreshMiniIcons(Context app) {
        if (miniIconViews.isEmpty()) return;
        for (Map.Entry<String, MiniIconSlot> e : miniIconViews.entrySet()) {
            Bitmap b = AppIcons.cached(e.getKey());
            if (b != null) e.getValue().view.setImageDrawable(appIconDrawable(app, b, e.getValue().system));
        }
    }

    /** Keep the selected space chip centered in the pinned horizontal space strip. */
    private static void centerMiniSpaceChip(final HorizontalScrollView hs, final View chip) {
        if (hs == null || chip == null) return;
        hs.post(new Runnable() { public void run() {
            View content = hs.getChildAt(0);
            if (content == null) return;
            int max = Math.max(0, content.getWidth() - hs.getWidth());
            int target = chip.getLeft() - (hs.getWidth() - chip.getWidth()) / 2;
            hs.smoothScrollTo(Math.max(0, Math.min(target, max)), 0);
        }});
    }
    private static void styleChip(TextView v, boolean selected) {
        v.setBackground(round(selected ? C_accentBg : C_row, selected ? C_accent : C_border, 50));
        v.setTextColor(selected ? C_accent : C_muted);
        v.setTypeface(Typeface.DEFAULT, selected ? Typeface.BOLD : Typeface.NORMAL);
    }
    private static String spaceName(int id) {
        if (spaceIds == null || spaceNames == null) return "用户 " + id;
        for (int i = 0; i < spaceIds.length && i < spaceNames.length; i++) if (spaceIds[i] == id) return spaceNames[i];
        return "用户 " + id;
    }
    private static Drawable appIconDrawable(Context app, Bitmap bitmap, boolean sys) {
        if (bitmap == null || bitmap.isRecycled()) {
            MainActivity.VecIcon fallback = new MainActivity.VecIcon(MainActivity.VecIcon.APPS);
            fallback.setColorFilter(sys ? C_muted : C_accent, android.graphics.PorterDuff.Mode.SRC_IN);
            return fallback;
        }
        BitmapDrawable icon = new BitmapDrawable(app.getResources(), bitmap);
        icon.setAntiAlias(true);
        icon.setGravity(Gravity.CENTER);
        return icon;
    }
    private static View appCell(final Context app, final String pkg, final String label, final boolean sys, final boolean frz,
                                Bitmap icon, final boolean mlt, final int actionUserId,
                                final LinearLayout footer, final LinearLayout card,
                                final TextView tabSpace, final TextView tabApp) {
        final LinearLayout cell = new LinearLayout(app); cell.setOrientation(LinearLayout.VERTICAL);
        cell.setGravity(Gravity.CENTER_HORIZONTAL);
        // Tag the cell with its package so batch actions can refresh just the affected
        // cards instead of rebuilding the whole grid (which caused a visible flash).
        cell.setTag(pkg == null ? "mini:app:null" : "mini:app:" + pkg);
        final boolean sel = selectedApps.contains(pkg);
        cell.setBackground(round(sel ? C_rowSel : C_row, sel ? C_accent : C_border, 16));
        cell.setPadding(dp(app, 6), dp(app, 10), dp(app, 6), dp(app, 8));
        ImageView image = new ImageView(app);
        image.setImageDrawable(appIconDrawable(app, icon, sys));
        image.setLayoutParams(new LinearLayout.LayoutParams(dp(app, 36), dp(app, 36)));
        cell.addView(image);
        if (pkg != null) miniIconViews.put(pkg, new MiniIconSlot(image, sys));
        String shortLabel = label;
        int cut = label == null ? -1 : label.indexOf("（");
        if (cut > 0) shortLabel = label.substring(0, cut);
        final String finalShortLabel = shortLabel;
        TextView name = new TextView(app); name.setText(shortLabel); name.setTextSize(11);
        name.setTextColor(sys ? C_muted : C_ink); name.setGravity(Gravity.CENTER);
        name.setSingleLine(true); name.setEllipsize(TextUtils.TruncateAt.END);
        cell.addView(name, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
        TextView st = new TextView(app);
        // Frozen state takes priority so a frozen app is obvious at a glance; multi-open
        // apps that are not frozen keep the 多开 marker, plain enabled apps show 已启用.
        st.setText(frz ? "已冻结" : (mlt ? "多开" : "已启用"));
        st.setTextSize(10);
        st.setTextColor(frz ? Color.parseColor("#F0B25E") : (mlt ? C_accent : Color.parseColor("#7BC69A")));
        cell.addView(st, new LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT));
        if (!sys) cell.setOnClickListener(new View.OnClickListener() { public void onClick(View v) {
            haptic(v);
            final boolean nowSel;
            if (selectedApps.contains(pkg)) { selectedApps.remove(pkg); nowSel = false; }
            else { selectedApps.add(pkg); nowSel = true; }
            cell.setBackground(round(nowSel ? C_rowSel : C_row, nowSel ? C_accent : C_border, 16));
            renderAppFooter(app, footer, card, tabSpace, tabApp);
        }});
        // Long press: full per-app menu (launch / freeze / uninstall / add to another space).
        cell.setOnLongClickListener(new View.OnLongClickListener() { public boolean onLongClick(View v) {
            haptic(v);
            showAppMenu(app, v, pkg, finalShortLabel, sys, frz, actionUserId,
                    footer, card, tabSpace, tabApp);
            return true;
        }});
        return cell;
    }

    /** Per-app menu from a long press. PopupWindow attaches to the overlay view's window
     *  token, so it does not close the card the way a context-less Dialog does. */
    private static void showAppMenu(final Context app, final View anchor, final String pkg, final String label,
                                    final boolean sys, final boolean frz, final int userId,
                                    final LinearLayout footer, final LinearLayout card,
                                    final TextView tabSpace, final TextView tabApp) {
        LinearLayout menu = new LinearLayout(app);
        menu.setOrientation(LinearLayout.VERTICAL);
        menu.setBackground(round(C_surface, C_border, 16));
        menu.setPadding(dp(app, 6), dp(app, 6), dp(app, 6), dp(app, 6));
        menuItem(app, menu, "启动", C_accent, new Runnable() { public void run() {
            singleAppAction(app, "launch", pkg, userId, card, tabSpace, tabApp);
        }});
        menuItem(app, menu, frz ? "解冻" : "冻结", C_danger, new Runnable() { public void run() {
            singleAppAction(app, frz ? "unfreeze" : "freeze", pkg, userId, card, tabSpace, tabApp);
        }});
        menuItem(app, menu, "卸载", C_danger, new Runnable() { public void run() {
            singleAppAction(app, "uninstall", pkg, userId, card, tabSpace, tabApp);
        }});
        // Only owner-space search results need "add to another space"; clone apps already
        // live in a space and the software's own menu handles that case.
        final PopupWindow[] menuHolder = new PopupWindow[1];
        if (userId == 0) menuItem(app, menu, "添加到其他空间", C_accent, new Runnable() { public void run() {
            if (menuHolder[0] != null) menuHolder[0].dismiss();
            showAddToSpaceDialog(app, anchor, pkg, label, footer, card, tabSpace, tabApp);
        }});
        menuHolder[0] = new PopupWindow(menu, dp(app, 190), LayoutParams.WRAP_CONTENT, true);
        menuHolder[0].setOutsideTouchable(true);
        menuHolder[0].setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        try { menuHolder[0].showAsDropDown(anchor, 0, -dp(app, 20)); }
        catch (Throwable t) { toast(app, "菜单显示失败：" + t.getMessage()); }
    }
    private static void menuItem(Context app, LinearLayout parent, String text, int color, final Runnable click) {
        TextView v = new TextView(app);
        v.setText(text); v.setTextSize(13); v.setTextColor(color);
        v.setPadding(dp(app, 12), dp(app, 10), dp(app, 12), dp(app, 10));
        v.setOnClickListener(new View.OnClickListener() { public void onClick(View view) {
            haptic(view); click.run();
        }});
        parent.addView(v, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
    }
    private static void singleAppAction(Context app, String action, String pkg, int userId,
                                        LinearLayout card, TextView tabSpace, TextView tabApp) {
        if (userId == 0 && !"launch".equals(action)) {
            toast(app, "主空间应用不支持" + ("uninstall".equals(action) ? "卸载" : "冻结/解冻"));
            return;
        }
        selectedApps.clear(); selectedApps.add(pkg);
        batchApp(app, action, userId, card, tabSpace, tabApp);
    }
    /** Load the owner app list once for search. Only the search icon uses it; the chip row
     *  never shows the owner space, so opening the app tab stays fast. */
    private static void ensureOwnerApps(final Context app, final LinearLayout rows, final LinearLayout footer,
                                        final LinearLayout card, final TextView tabSpace, final TextView tabApp) {
        if (ownerApps != null || ownerAppsLoading) return;
        ownerAppsLoading = true;
        new Thread(new Runnable() { public void run() {
            MiniAppSnapshot snap = null;
            try {
                Bundle result = ProfileRpc.call("list-space-packages", null, 0);
                if (result != null && !result.containsKey("error")) {
                    snap = new MiniAppSnapshot(result.getStringArray("packages"),
                            result.getStringArray("labels"), result.getBooleanArray("system"),
                            result.getBooleanArray("frozen"), result.getBooleanArray("multi"));
                }
            } catch (Throwable ignored) { }
            final MiniAppSnapshot loaded = snap;
            ownerApps = loaded;
            MAIN.post(new Runnable() { public void run() {
                ownerAppsLoading = false;
                if (root != null && tab == TAB_APP && searchOpen)
                    drawMiniAppGrid(app, rows, footer, card, tabSpace, tabApp);
            }});
            if (loaded == null || loaded.packages == null) return;
            List<String> ordered = orderedMiniIconPackages(loaded, "", false, 0);
            for (int start = 0; start < ordered.size(); start += 40) {
                List<String> batch = ordered.subList(start, Math.min(ordered.size(), start + 40));
                AppIcons.prefetchFromServer(batch, 0);
                for (String pkg : batch) if (AppIcons.cached(pkg) == null) AppIcons.loadLocal(app, pkg);
                MAIN.post(new Runnable() { public void run() {
                    if (root != null && tab == TAB_APP && searchOpen) refreshMiniIcons(app);
                }});
            }
        }}, "MiApp-mini-owner-search").start();
    }

    /** Pick a target CLONE to install the selected app into, then refresh.
     *  The space list is shown as a PopupWindow anchored to the long-pressed cell. An
     *  AlertDialog built with the application context has no valid window token from an
     *  overlay, so it silently failed to appear (same root cause fixed for rename in 1.0.53). */
    private static void showAddToSpaceDialog(final Context app, final View anchor, final String pkg, final String label,
                                             final LinearLayout footer, final LinearLayout card,
                                             final TextView tabSpace, final TextView tabApp) {
        new Thread(new Runnable() { public void run() {
            Bundle instances = null, spaces = null; String err = null;
            try {
                instances = ProfileRpc.call("instances", pkg, -1);
                spaces = ProfileRpc.call("list-spaces", null, -1);
            } catch (Throwable t) { err = t.getMessage(); }
            final Bundle fin = instances, fsp = spaces; final String fe = err;
            MAIN.post(new Runnable() { public void run() {
                if (root == null) return;
                if (fe != null || fsp == null) { toast(app, "读取分身失败：" + fe); return; }
                int[] have = fin == null ? null : fin.getIntArray("ids");
                final java.util.Set<Integer> installedIn = new java.util.HashSet<Integer>();
                if (have != null) for (int id : have) installedIn.add(id);
                final int[] ids = fsp.getIntArray("ids");
                final String[] names = fsp.getStringArray("names");
                final boolean[] owned = fsp.getBooleanArray("owned");
                final List<Integer> targets = new ArrayList<Integer>(); final List<String> tn = new ArrayList<String>();
                if (ids != null) for (int i = 0; i < ids.length; i++) {
                    int t = ids[i];
                    if (t == 0 || t == appUserId || installedIn.contains(t)) continue;
                    if (owned == null || i >= owned.length || !owned[i]) continue;
                    targets.add(t); tn.add((names != null && i < names.length) ? names[i] : ("分身 " + t));
                }
                if (targets.isEmpty()) { toast(app, "没有可添加的其他分身"); return; }
                LinearLayout spaceMenu = new LinearLayout(app);
                spaceMenu.setOrientation(LinearLayout.VERTICAL);
                spaceMenu.setBackground(round(C_surface, C_border, 16));
                spaceMenu.setPadding(dp(app, 6), dp(app, 6), dp(app, 6), dp(app, 6));
                TextView title = new TextView(app);
                title.setText("添加 " + label + " 到分身");
                title.setTextSize(12); title.setTextColor(C_accent);
                title.setPadding(dp(app, 12), dp(app, 8), dp(app, 12), dp(app, 8));
                spaceMenu.addView(title, new LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT));
                final PopupWindow[] menuHolder = new PopupWindow[1];
                for (int i = 0; i < targets.size(); i++) {
                    final int target = targets.get(i);
                    final String tname = tn.get(i);
                    menuItem(app, spaceMenu, tname, C_accent, new Runnable() { public void run() {
                        if (menuHolder[0] != null) menuHolder[0].dismiss();
                        new Thread(new Runnable() { public void run() {
                            String err2 = null; boolean added = false;
                            try {
                                Bundle r = ProfileRpc.call("add-to-space", pkg, target);
                                if (r == null || r.containsKey("error")) err2 = r == null ? "empty reply" : r.getString("error");
                                else added = r.getBoolean("added", false) || r.getBoolean("already", false);
                            } catch (Throwable t) { err2 = t.getMessage(); }
                            final String fe2 = err2; final boolean fa = added;
                            MAIN.post(new Runnable() { public void run() {
                                toast(app, fa ? "已添加到 " + tname : ("添加失败：" + fe2));
                                render(app, card, tabSpace, tabApp);
                            }});
                        }}, "MiApp-mini-add-space").start();
                    }});
                }
                menuItem(app, spaceMenu, "取消", C_muted, new Runnable() { public void run() {
                    if (menuHolder[0] != null) menuHolder[0].dismiss();
                }});
                menuHolder[0] = new PopupWindow(spaceMenu, dp(app, 210), LayoutParams.WRAP_CONTENT, true);
                menuHolder[0].setOutsideTouchable(true);
                menuHolder[0].setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
                try { menuHolder[0].showAsDropDown(anchor, 0, -dp(app, 20)); }
                catch (Throwable t) { toast(app, "空间列表显示失败：" + t.getMessage()); }
            }});
        }}, "MiApp-mini-add-targets").start();
    }

    /** Space-manager dialog opened from the "+" in the space tab header. Lists every
     *  non-owner space with per-row delete (module-owned only, two-step confirm) plus a
     *  "new space" card. PopupWindow anchored to the overlay root avoids the application-
     *  context AlertDialog token problem; content is rebuilt from the cached space snapshot. */
    private static volatile android.widget.PopupWindow spaceManagerPopup;
    private static void showSpaceManagerDialog(final Context app, final LinearLayout card,
                                               final TextView tabSpace, final TextView tabApp) {
        if (root == null) return;
        if (spaceManagerPopup != null) { try { spaceManagerPopup.dismiss(); } catch (Throwable ignored) { } spaceManagerPopup = null; }
        final LinearLayout panel = new LinearLayout(app);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setBackground(round(C_surface, C_border, 18));
        panel.setPadding(dp(app, 14), dp(app, 12), dp(app, 14), dp(app, 12));

        TextView title = new TextView(app);
        title.setText("空间管理"); title.setTextSize(15); title.setTextColor(C_accent);
        title.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        title.setPadding(0, 0, 0, dp(app, 8));
        panel.addView(title, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));

        ScrollView sv = new ScrollView(app);
        sv.setVerticalScrollBarEnabled(false);
        final LinearLayout rows = new LinearLayout(app); rows.setOrientation(LinearLayout.VERTICAL);
        sv.addView(rows, new ScrollView.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
        LinearLayout.LayoutParams svp = new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f);
        svp.topMargin = dp(app, 4);
        panel.addView(sv, svp);

        int[] ids = spaceIds; String[] names = spaceNames; String[] states = spaceStates; boolean[] owned = spaceOwned;
        if (ids != null && names != null) for (int i = 0; i < ids.length; i++) {
            final int id = ids[i];
            if (id == 0) continue; // owner space is never listed here
            final String name = names[i];
            final String state = (states != null && i < states.length) ? states[i] : "";
            final boolean canDelete = owned != null && i < owned.length && owned[i];
            final LinearLayout row = new LinearLayout(app); row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setBackground(round(C_row, C_border, 12));
            row.setPadding(dp(app, 12), dp(app, 10), dp(app, 8), dp(app, 10));
            LinearLayout info = new LinearLayout(app); info.setOrientation(LinearLayout.VERTICAL);
            TextView nm = new TextView(app); nm.setText(name); nm.setTextSize(13); nm.setTextColor(C_ink);
            nm.setSingleLine(true); nm.setEllipsize(TextUtils.TruncateAt.END);
            TextView stt = new TextView(app); stt.setText("ID " + id + " · " + state);
            stt.setTextSize(10); stt.setTextColor(stateColors(state)[0]);
            info.addView(nm); info.addView(stt);
            row.addView(info, new LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f));
            if (canDelete) {
                ImageView del = iconButton(app, MainActivity.VecIcon.DELETE,
                        C_danger, C_dangerBg, new View.OnClickListener() { public void onClick(View v) {
                            haptic(v);
                            confirmDeleteSpace(app, id, name, row, card, tabSpace, tabApp);
                        }});
                LinearLayout.LayoutParams dp2 = new LinearLayout.LayoutParams(dp(app, 32), dp(app, 32));
                dp2.leftMargin = dp(app, 6);
                row.addView(del, dp2);
            }
            LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
            rp.bottomMargin = dp(app, 6);
            rows.addView(row, rp);
        }
        if (rows.getChildCount() == 0) addMessage(rows, "暂无可管理的空间", C_muted);

        TextView add = pill(app, "＋ 新建空间", C_accent, C_accentBg, false);
        add.setPadding(dp(app, 12), dp(app, 12), dp(app, 12), dp(app, 12));
        add.setOnClickListener(new View.OnClickListener() { public void onClick(View v) {
            haptic(v); createSpaceFromMini(app, card, tabSpace, tabApp);
        }});
        LinearLayout.LayoutParams ap2 = new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        ap2.topMargin = dp(app, 8);
        panel.addView(add, ap2);

        final PopupWindow popup = new PopupWindow(panel, dp(app, 300), dp(app, 440), true);
        popup.setOutsideTouchable(true);
        popup.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        popup.setOnDismissListener(new android.widget.PopupWindow.OnDismissListener() {
            public void onDismiss() { if (spaceManagerPopup == popup) spaceManagerPopup = null; }
        });
        try { popup.showAtLocation(root, Gravity.CENTER, 0, 0); spaceManagerPopup = popup; }
        catch (Throwable t) { toast(app, "空间管理显示失败：" + t.getMessage()); }
    }

    /** Replace one space row with an inline two-step delete confirmation. */
    private static void confirmDeleteSpace(final Context app, final int id, final String name,
                                           final LinearLayout row,
                                           final LinearLayout card, final TextView tabSpace, final TextView tabApp) {
        row.removeAllViews();
        row.setBackground(round(C_dangerBg, C_danger, 12));
        TextView q = new TextView(app);
        q.setText("删除 " + name + "？数据将清除"); q.setTextSize(12); q.setTextColor(C_ink);
        q.setSingleLine(true); q.setEllipsize(TextUtils.TruncateAt.END);
        row.addView(q, new LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f));
        TextView cancel = pill(app, "取消", C_muted, C_row, false);
        TextView ok = pill(app, "删除", C_danger, C_dangerBg, false);
        cancel.setOnClickListener(new View.OnClickListener() { public void onClick(View v) {
            haptic(v); showSpaceManagerDialog(app, card, tabSpace, tabApp);
        }});
        ok.setOnClickListener(new View.OnClickListener() { public void onClick(View v) {
            haptic(v);
            new Thread(new Runnable() { public void run() {
                String err = null;
                try {
                    Bundle r = ProfileRpc.call("set-space-state", "remove-space", id);
                    if (r == null || r.containsKey("error")) err = r == null ? "empty reply" : r.getString("error");
                } catch (Throwable t) { err = t.getMessage(); }
                final String fe = err;
                MAIN.post(new Runnable() { public void run() {
                    toast(app, fe == null ? "已删除 " + name : "删除失败：" + fe);
                    render(app, card, tabSpace, tabApp);
                    if (fe == null) showSpaceManagerDialog(app, card, tabSpace, tabApp);
                }});
            }}, "MiApp-mini-remove-space").start();
        }});
        LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(dp(app, 56), LayoutParams.WRAP_CONTENT);
        row.addView(cancel, cp);
        LinearLayout.LayoutParams op = new LinearLayout.LayoutParams(dp(app, 56), LayoutParams.WRAP_CONTENT);
        op.leftMargin = dp(app, 6);
        row.addView(ok, op);
    }
    private static void createSpaceFromMini(final Context app, final LinearLayout card,
                                            final TextView tabSpace, final TextView tabApp) {
        toast(app, "正在新建空间…");
        new Thread(new Runnable() { public void run() {
            String err = null; int created = -1;
            try {
                Bundle r = ProfileRpc.call("create-space", null, -1);
                if (r == null || r.containsKey("error")) err = r == null ? "empty reply" : r.getString("error");
                else created = r.getInt("user", -1);
            } catch (Throwable t) { err = t.getMessage(); }
            final String fe = err; final int fc = created;
            MAIN.post(new Runnable() { public void run() {
                toast(app, fe == null ? "已新建空间 " + (fc > 0 ? (1001 - fc) : "") : "新建失败：" + fe);
                render(app, card, tabSpace, tabApp);
                if (fe == null) showSpaceManagerDialog(app, card, tabSpace, tabApp);
            }});
        }}, "MiApp-mini-create-space").start();
    }

    private static void renderAppFooter(Context app, LinearLayout footer, final LinearLayout card,
                                        final TextView tabSpace, final TextView tabApp) {
        footer.removeAllViews();
        TextView launch = pill(app, "启动", C_accent, C_accentBg, false);
        TextView freeze = pill(app, "冻结", C_danger, C_dangerBg, selectedApps.isEmpty());
        final TextView uninstall = pill(app, "卸载", C_danger, C_dangerBg, selectedApps.isEmpty());
        launch.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { haptic(v); uninstallArmed = false; batchApp(app, "launch", appUserId, card, tabSpace, tabApp); } });
        freeze.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { haptic(v); uninstallArmed = false; batchApp(app, "freeze", appUserId, card, tabSpace, tabApp); } });
        uninstall.setOnClickListener(new View.OnClickListener() { public void onClick(View v) {
            haptic(v);
            if (!uninstallArmed) { confirmUninstall(app); uninstall.setText("确认卸载"); }
            else { uninstallArmed = false; batchApp(app, "uninstall", appUserId, card, tabSpace, tabApp); }
        }});
        footer.addView(launch, new LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f));
        LinearLayout.LayoutParams gp = new LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f); gp.leftMargin = dp(app, 8);
        footer.addView(freeze, gp);
        LinearLayout.LayoutParams up = new LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f); up.leftMargin = dp(app, 8);
        footer.addView(uninstall, up);
    }

    private static void batchApp(final Context app, String action, final int userId,
                                 final LinearLayout card, final TextView tabSpace, final TextView tabApp) {
        final List<String> pkgs = new ArrayList<String>(selectedApps);
        if (pkgs.isEmpty()) { toast(app, "请先选择应用"); return; }
        final String act = action;
        View footerTag = findViewByTag(card, "mini:footer");
        final LinearLayout footer = footerTag instanceof LinearLayout ? (LinearLayout) footerTag : null;
        new Thread(new Runnable() { public void run() {
            int ok = 0, unfrozen = 0; String err = null;
            final List<String> donePkgs = new ArrayList<String>();
            for (String pkg : pkgs) try {
                Bundle r = ProfileRpc.call("space-package-action", act + "|" + pkg, userId);
                if (r == null || r.containsKey("error")) err = r == null ? "empty reply" : r.getString("error");
                else {
                    ok++; donePkgs.add(pkg);
                    if ("launch".equals(act) && r.getBoolean("unfrozen", false)) unfrozen++;
                }
            } catch (Throwable t) { err = t.getMessage(); }
            final int done = ok; final int unfrozenDone = unfrozen; final String finalErr = err;
            MAIN.post(new Runnable() { public void run() {
                String msg = act + " 完成 " + done + " 个";
                if (unfrozenDone > 0) msg += "；自动解冻 " + unfrozenDone + " 个";
                if (finalErr != null) msg += "；" + finalErr;
                toast(app, msg);
                // Incremental refresh: only touch the affected cards and keep scroll/icons,
                // instead of render() which tore down the whole card and repainted every icon
                // (the visible flash the user reported).
                refreshAppCardsAfterAction(app, act, donePkgs, card, footer, tabSpace, tabApp);
            }});
        }}, "MiApp-mini-batch-app").start();
    }

    /** Find the first descendant view carrying the given tag. */
    private static View findViewByTag(View v, String tag) {
        if (v == null) return null;
        if (tag.equals(v.getTag())) return v;
        if (v instanceof android.view.ViewGroup) {
            android.view.ViewGroup g = (android.view.ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) {
                View found = findViewByTag(g.getChildAt(i), tag);
                if (found != null) return found;
            }
        }
        return null;
    }

    /** Update just the affected app cards after a batch action; no full render.
     *  Keeps the current scroll offset and cached icons, eliminating the flash. */
    private static void refreshAppCardsAfterAction(Context app, String act, List<String> pkgs,
                                                   LinearLayout card, LinearLayout footer,
                                                   TextView tabSpace, TextView tabApp) {
        if (miniApps == null || miniApps.packages == null) {
            render(app, card, tabSpace, tabApp); return;
        }
        for (String pkg : pkgs) {
            int idx = -1;
            for (int i = 0; i < miniApps.packages.length; i++)
                if (pkg.equals(miniApps.packages[i])) { idx = i; break; }
            View cell = findViewByTag(card, "mini:app:" + pkg);
            if ("uninstall".equals(act)) {
                selectedApps.remove(pkg);
                if (cell != null && cell.getParent() instanceof android.view.ViewGroup)
                    ((android.view.ViewGroup) cell.getParent()).removeView(cell);
                if (idx >= 0) {
                    // Drop the entry from the immutable-style snapshot by rebuilding arrays.
                    int n = miniApps.packages.length - 1;
                    String[] p = new String[n], l = new String[n];
                    boolean[] s = new boolean[n], f = new boolean[n], m = new boolean[n];
                    int j = 0;
                    for (int i = 0; i < miniApps.packages.length; i++) {
                        if (i == idx) continue;
                        p[j] = miniApps.packages[i]; l[j] = miniApps.labels[i];
                        s[j] = miniApps.system[i]; f[j] = miniApps.frozen[i]; m[j] = miniApps.multi[i];
                        j++;
                    }
                    miniApps = new MiniAppSnapshot(p, l, s, f, m);
                }
            } else {
                boolean frz = "freeze".equals(act);
                if (idx >= 0) miniApps.frozen[idx] = frz;
                if (cell instanceof LinearLayout) {
                    LinearLayout c = (LinearLayout) cell;
                    // children: [0] icon, [1] name, [2] state label
                    if (c.getChildCount() > 2 && c.getChildAt(2) instanceof TextView) {
                        TextView st = (TextView) c.getChildAt(2);
                        boolean mlt = idx >= 0 && idx < miniApps.multi.length && miniApps.multi[idx];
                        st.setText(frz ? "已冻结" : (mlt ? "多开" : "已启用"));
                        st.setTextColor(frz ? Color.parseColor("#F0B25E")
                                : (mlt ? C_accent : Color.parseColor("#7BC69A")));
                    }
                    c.setBackground(round(C_row, C_border, 16));
                }
                selectedApps.remove(pkg);
            }
        }
        if (footer != null) renderAppFooter(app, footer, card, tabSpace, tabApp);
    }

    private static void confirmUninstall(final Context app) {
        final List<String> pkgs = new ArrayList<String>(selectedApps);
        if (pkgs.isEmpty()) { toast(app, "请先选择应用"); return; }
        toast(app, "再次点「卸载」确认删除 " + pkgs.size() + " 个应用");
        uninstallArmed = true;
        MAIN.postDelayed(new Runnable() { public void run() { uninstallArmed = false; } }, 4000);
    }
    private static volatile boolean uninstallArmed;

    /** Unlock with the PIN preconfigured in MiApp settings. The PIN never leaves
     *  system_server: the RPC reads the encrypted option and verifies there. No input
     *  dialog, no keyboard, no IME focus fight. */
    private static void unlockWithStoredPin(final Context app, final int id, final String name,
                                            final LinearLayout card, final TextView tabSpace, final TextView tabApp) {
        toast(app, "正在解锁 " + name + "…");
        new Thread(new Runnable() { public void run() {
            String err = null; Bundle r = null;
            try {
                r = ProfileRpc.call("unlock-space-stored", null, id);
                if (r != null && r.containsKey("error")) err = r.getString("error");
            } catch (Throwable t) { err = t.getMessage(); }
            final String finalErr = err; final Bundle finalR = r;
            MAIN.post(new Runnable() { public void run() {
                boolean unlocked = finalR != null && Boolean.TRUE.equals(finalR.getBoolean("unlocked"));
                if (unlocked) toast(app, "已解锁 " + name);
                else toast(app, "解锁失败：" + (finalErr != null ? finalErr : "未设置 PIN 或 PIN 错误，请先在 MiApp 设置里保存解锁 PIN"));
                render(app, card, tabSpace, tabApp);
            }});
        }}, "MiApp-mini-unlock").start();
    }

    private static TextView pill(Context app, String text, int color, int bg, boolean disabled) {
        TextView v = new TextView(app); v.setText(text); v.setTextSize(13);
        v.setTextColor(disabled ? C_muted : color); v.setGravity(Gravity.CENTER);
        v.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        v.setBackground(round(disabled ? C_disabled : bg, Color.TRANSPARENT, 50));
        v.setPadding(dp(app, 8), dp(app, 12), dp(app, 8), dp(app, 12));
        v.setEnabled(!disabled); v.setClickable(!disabled);
        return v;
    }
    private static void addMessage(LinearLayout rows, String text, int color) {
        TextView v = new TextView(rows.getContext()); v.setText(text); v.setTextSize(12); v.setTextColor(color);
        rows.addView(v, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
    }
    private static GradientDrawable round(int fill, int stroke, int radius) {
        GradientDrawable d = new GradientDrawable(); d.setColor(fill);
        // Use the same real density as the blur/outline corners (setupBackdropBlur uses
        // dp(app, CARD_RADIUS_DP)); a fixed 2f here mismatched the border on hdpi+.
        d.setCornerRadius(Math.round(radius * DENSITY));
        d.setStroke(stroke == Color.TRANSPARENT ? 0 : Math.max(1, Math.round(DENSITY)), stroke);
        return d;
    }
    private static int dp(Context context, int size) {
        float scale = context == null ? 2f : context.getResources().getDisplayMetrics().density;
        return Math.round(size * scale);
    }
    /** Short tick on every overlay button/row. Uses VibratorManager on modern ROMs and
     *  falls back to the legacy Vibrator; all failures are ignored so haptics never block UI. */
    private static void haptic(View view) {
        try {
            Context app = view.getContext();
            // EFFECT_TICK is almost imperceptible on many MIUI/HyperOS devices. Use a
            // short but clearly felt one-shot instead; 30ms is a gentle "tick".
            VibrationEffect effect = VibrationEffect.createOneShot(30, VibrationEffect.DEFAULT_AMPLITUDE);
            Object manager = app.getSystemService(Context.VIBRATOR_MANAGER_SERVICE);
            if (manager instanceof VibratorManager) {
                ((VibratorManager) manager).vibrate(CombinedVibration.createParallel(effect));
                return;
            }
            Object legacy = app.getSystemService(Context.VIBRATOR_SERVICE);
            if (legacy instanceof Vibrator && ((Vibrator) legacy).hasVibrator()) {
                ((Vibrator) legacy).vibrate(effect);
            }
        } catch (Throwable ignored) { }
    }
    private static void toast(Context app, String message) {
        MAIN.post(new Runnable() { public void run() { Toast.makeText(app.getApplicationContext(), message, Toast.LENGTH_SHORT).show(); } });
    }
}
