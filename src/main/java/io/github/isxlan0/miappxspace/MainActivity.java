package io.github.isxlan0.miappxspace;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Parcelable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.GridLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Module information and project links; opening this page does not require root.
 *
 * Visual language mirrors cebian's Miuix space-management UI, rebuilt with plain
 * Android Views (MiApp has no Compose/Miuix dependency): rounded grouped cards,
 * tinted icon containers, row layouts with status badges, capsule buttons and
 * semantic light/dark colors. All RPC / refresh / action logic is unchanged.
 */
public final class MainActivity extends Activity {
    private LinearLayout content;
    private LinearLayout detailContent;      // second-level page container
    private ScrollView mainScroll, detailScroll;
    private boolean showingDetail;
    private int detailSpaceId = -1;
    private String detailSpaceName;
    // surface + semantic palette (Miuix-aligned)
    private int background, surface, surfaceContainer, surfaceHigh;
    private int ink, muted, accent, accentContainer, onAccent, border;
    private int danger, dangerContainer, onDanger, success, successContainer, warning, warningContainer;
    private TextView activation, frameworkInfo, healthDetail;
    private ImageView statusIcon;
    // Per-space auto-boot overrides; keys are user ids, values are booleans.
    private Bundle spaceAutoBoot = new Bundle();
    private boolean autoBootDefault = true;
    // 1.0.64 resolver settings, mirrored from the shared options file.
    private boolean generalResolverMode = true;
    private String resolverExceptions = "";
    private Button resolverModeButton;
    private Button resolverExceptionsButton;
    // Authoritative per-space auto-boot returned by list-spaces (same source boot-spaces reads).
    private final Map<Integer, Boolean> spaceAutoFlags = new HashMap<Integer, Boolean>();
    private LinearLayout spaceRows;
    private LinearLayout appRows;
    private EditText appSearch;
    // Immutable snapshot: one loadApps() result is captured atomically so a later
    // background load can never overwrite the arrays while the UI thread renders them.
    private static final class AppListSnapshot {
        final String[] packages, labels;
        final boolean[] system, frozen, multi;
        AppListSnapshot(String[] p, String[] l, boolean[] s, boolean[] f, boolean[] m) {
            packages = p; labels = l; system = s; frozen = f; multi = m;
        }
        int size() { return packages == null ? 0 : packages.length; }
    }
    private volatile AppListSnapshot appSnapshot;
    private volatile int appLoadGeneration;
    private boolean onlyMultiApps;
    private static final String PREF_UI = "miapp_ui";
    private static final String KEY_ONLY_MULTI = "main_only_multi";
    // Gesture shell command generator (home-page "手势命令" card).
    private static final String SHELL_TARGET =
            "am broadcast -n io.github.isxlan0.miappxspace/.SpaceManageMiniReceiver "
            + "-a io.github.isxlan0.miappxspace.action.SPACE_MANAGE_MINI";
    private static final String SHELL_OVERLAY_CMD = SHELL_TARGET + " --es mode toggle";
    private int cmdUserId = -1;                       // -1 = no space chosen
    private String cmdSpaceName, cmdPkg, cmdAppLabel, cmdActionType;
    private TextView cmdSpaceValue, cmdAppValue, cmdActionValue, cmdPreview;
    private AlertDialog cmdAppPickerDialog;
    private LinearLayout cmdAppPickerList;
    private EditText cmdAppPickerQuery;
    private String[] cmdAppPickerPkgs, cmdAppPickerLabels;
    /** Live ImageViews of the currently rendered grid, so a finished icon batch can be
     *  painted in place without rebuilding a grid of hundreds of cells. */
    private static final class IconSlot {
        final ImageView view; final boolean system;
        IconSlot(ImageView v, boolean s) { view = v; system = s; }
    }
    private final HashMap<String, IconSlot> appIconViews = new HashMap<String, IconSlot>();
    private final android.os.Handler statusHandler = new android.os.Handler(android.os.Looper.getMainLooper());
    private boolean resumed;
    private int statusRequest;
    private final Runnable statusChanged = () -> statusHandler.post(() -> { if (resumed) checkStatus(); });
    private final android.window.OnBackInvokedCallback backInvoked = this::handleBack;
    private boolean backCallbackRegistered;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        if (android.os.Build.VERSION.SDK_INT >= 33 && getOnBackInvokedDispatcher() != null) {
            getOnBackInvokedDispatcher().registerOnBackInvokedCallback(
                    android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT, backInvoked);
            backCallbackRegistered = true;
        }
        onlyMultiApps = getSharedPreferences(PREF_UI, MODE_PRIVATE).getBoolean(KEY_ONLY_MULTI, false);
        render();
    }
    @Override protected void onDestroy() {
        if (backCallbackRegistered && android.os.Build.VERSION.SDK_INT >= 33 && getOnBackInvokedDispatcher() != null) {
            getOnBackInvokedDispatcher().unregisterOnBackInvokedCallback(backInvoked);
            backCallbackRegistered = false;
        }
        super.onDestroy();
    }
    @Override protected void onResume(){super.onResume();resumed=true;ModuleApplication.statusListeners.add(statusChanged);checkStatus();}
    @Override protected void onPause(){resumed=false;ModuleApplication.statusListeners.remove(statusChanged);statusRequest++;statusHandler.removeCallbacksAndMessages(null);super.onPause();}
    private void checkStatus() {
        final int request=++statusRequest;
        showStatus(ActivationStatus.evaluate(!ModuleApplication.services.isEmpty()));
        Thread worker=new Thread(()->{
            ActivationStatus status=ActivationStatus.read();
            statusHandler.post(()->{
                if(!resumed||request!=statusRequest)return;
                showStatus(status);
            });
        },"MiApp-status");worker.setDaemon(true);worker.start();
    }
    private void showStatus(ActivationStatus status) {
        activation.setText(status.title);
        activation.setTextColor(status.problem?danger:status.healthy?success:ink);
        frameworkInfo.setText(status.framework);
        healthDetail.setText(status.detail);
        healthDetail.setVisibility(status.detail.isEmpty()?View.GONE:View.VISIBLE);
        if (statusIcon != null) {
            int kind = status.problem ? VecIcon.WARN : status.healthy ? VecIcon.CHECK : VecIcon.INFO;
            int tint = status.problem ? danger : status.healthy ? success : muted;
            statusIcon.setImageDrawable(new VecIcon(kind));
            statusIcon.setColorFilter(tint);
        }
    }

    // ---------------- visual helpers ----------------
    private int dp(int size) { return Math.round(size * getResources().getDisplayMetrics().density); }
    private LinearLayout column() {
        LinearLayout layout = new LinearLayout(this); layout.setOrientation(LinearLayout.VERTICAL); return layout;
    }
    private LinearLayout row() {
        LinearLayout layout = new LinearLayout(this); layout.setOrientation(LinearLayout.HORIZONTAL); return layout;
    }
    private LinearLayout.LayoutParams lp(int w, int h) { return new LinearLayout.LayoutParams(w, h); }
    /** Full-width rounded row/button with consistent vertical separation. */
    private LinearLayout.LayoutParams cardRowLp() {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.bottomMargin = dp(8);
        return params;
    }
    private GradientDrawable rounded(int color, int radiusDp) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color); d.setCornerRadius(dp(radiusDp)); return d;
    }
    private GradientDrawable panel(int color) {
        GradientDrawable d = rounded(color, 20); d.setStroke(dp(1), border); return d;
    }
    private TextView text(LinearLayout parent, String copy, int size, int color, boolean bold) {
        TextView view = new TextView(this);
        view.setText(copy); view.setTextSize(size); view.setTextColor(color);
        view.setTypeface(Typeface.DEFAULT, bold ? Typeface.BOLD : Typeface.NORMAL);
        view.setLineSpacing(dp(2), 1f);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.bottomMargin = dp(6); parent.addView(view, params); return view;
    }
    /** Tinted icon container: rounded square with a vector glyph, mirroring cebian's iconBox. */
    private View iconBox(int kind, int boxColor, int tint, int iconDp, int boxDp) {
        ImageView iv = new ImageView(this);
        iv.setImageDrawable(new VecIcon(kind));
        iv.setColorFilter(tint);
        iv.setBackground(rounded(boxColor, 14));
        int pad = Math.max(2, (boxDp - iconDp) / 2);
        iv.setPadding(dp(pad), dp(pad), dp(pad), dp(pad));
        iv.setLayoutParams(lp(dp(boxDp), dp(boxDp)));
        return iv;
    }
    /** Small colored status badge with rounded background. */
    private TextView badge(LinearLayout parent, String copy, int fg, int bg) {
        TextView t = new TextView(this);
        t.setText(copy); t.setTextSize(11); t.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        t.setTextColor(fg); t.setGravity(Gravity.CENTER);
        t.setBackground(rounded(bg, 8));
        t.setPadding(dp(9), dp(3), dp(9), dp(3));
        parent.addView(t, lp(-2, -2));
        return t;
    }
    private LinearLayout card(String heading, int iconKind) { return card(content, heading, iconKind); }
    private LinearLayout card(LinearLayout parent, String heading, int iconKind) {
        LinearLayout card = column();
        card.setPadding(dp(18), dp(16), dp(18), dp(16));
        card.setBackground(panel(surface));
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.bottomMargin = dp(14);
        parent.addView(card, params);
        if (heading != null) {
            LinearLayout head = row(); head.setGravity(Gravity.CENTER_VERTICAL);
            LinearLayout.LayoutParams iconLp = lp(dp(28), dp(28)); iconLp.rightMargin = dp(10);
            head.addView(iconBox(iconKind, accentContainer, accent, 16, 28), iconLp);
            TextView title = new TextView(this);
            title.setText(heading); title.setTextSize(15); title.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
            title.setTextColor(ink);
            head.addView(title, new LinearLayout.LayoutParams(0, -2, 1f));
            LinearLayout.LayoutParams headLp = new LinearLayout.LayoutParams(-1, -2);
            headLp.bottomMargin = dp(12);
            card.addView(head, headLp);
        }
        return card;
    }
    private LinearLayout card(String heading) { return card(heading, VecIcon.INFO); }
    /** Capsule button whose fill follows the semantic role of its text color. */
    private Button smallButton(String label, int color, View.OnClickListener listener) {
        Button button = new Button(this);
        button.setText(label); button.setTextSize(13); button.setAllCaps(false);
        button.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        button.setTextColor(color);
        int bg = color == accent ? accentContainer : color == danger ? dangerContainer : surfaceHigh;
        button.setBackground(rounded(bg, 50));
        button.setMinHeight(dp(36)); button.setPadding(dp(12), dp(5), dp(12), dp(5));
        button.setOnClickListener(listener);
        return button;
    }
    private Button primaryButton(String label, View.OnClickListener listener) {
        Button button = new Button(this);
        button.setText(label); button.setTextSize(14); button.setAllCaps(false);
        button.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        button.setTextColor(Color.WHITE);
        button.setBackground(rounded(accent, 50));
        button.setMinHeight(dp(44)); button.setPadding(dp(16), dp(6), dp(16), dp(6));
        button.setOnClickListener(listener);
        return button;
    }
    private void link(LinearLayout parent, String title, String url) {
        LinearLayout item = row(); item.setGravity(Gravity.CENTER_VERTICAL);
        item.setBackground(rounded(surfaceContainer, 14));
        item.setPadding(dp(12), dp(11), dp(12), dp(11));
        LinearLayout.LayoutParams iconLp = lp(dp(24), dp(24)); iconLp.rightMargin = dp(10);
        item.addView(iconBox(VecIcon.LINK, accentContainer, accent, 14, 24), iconLp);
        TextView label = new TextView(this);
        label.setText(title); label.setTextSize(14); label.setTextColor(accent);
        label.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        item.addView(label, new LinearLayout.LayoutParams(0, -2, 1f));
        ImageView arrow = new ImageView(this);
        arrow.setImageDrawable(new VecIcon(VecIcon.CHEVRON)); arrow.setColorFilter(muted);
        arrow.setLayoutParams(lp(dp(18), dp(18)));
        item.addView(arrow);
        item.setOnClickListener(view -> open(url));
        LinearLayout.LayoutParams itemLp = new LinearLayout.LayoutParams(-1, -2);
        itemLp.bottomMargin = dp(8);
        parent.addView(item, itemLp);
    }
    private void open(String url) {
        try { startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url))); }
        catch (ActivityNotFoundException missing) { Toast.makeText(this, "未找到可打开链接的浏览器", Toast.LENGTH_LONG).show(); }
    }

    private void render() {
        boolean dark = (getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
        if (dark) {
            background = Color.parseColor("#101820"); surface = Color.parseColor("#1C2B36");
            surfaceContainer = Color.parseColor("#243744"); surfaceHigh = Color.parseColor("#2C4352");
            ink = Color.parseColor("#E8EDF5"); muted = Color.parseColor("#9AA9BD");
            accent = Color.parseColor("#8CAAFF"); accentContainer = Color.parseColor("#2C4352");
            onAccent = Color.parseColor("#B9CFFD"); border = Color.parseColor("#334B5C");
            danger = Color.parseColor("#FF7A72"); dangerContainer = Color.parseColor("#4A2622");
            onDanger = Color.parseColor("#FFC9C4"); success = Color.parseColor("#5FCB8A");
            successContainer = Color.parseColor("#1E4030"); warning = Color.parseColor("#F0B25E");
            warningContainer = Color.parseColor("#4A3A1E");
        } else {
            background = Color.parseColor("#F2F4F9"); surface = Color.parseColor("#FFFFFF");
            surfaceContainer = Color.parseColor("#F0F3F9"); surfaceHigh = Color.parseColor("#E6EAF2");
            ink = Color.parseColor("#1A1E29"); muted = Color.parseColor("#6B7280");
            accent = Color.parseColor("#3B6FE0"); accentContainer = Color.parseColor("#DCE7FF");
            onAccent = Color.parseColor("#244A9B"); border = Color.parseColor("#E2E7F0");
            danger = Color.parseColor("#D9453D"); dangerContainer = Color.parseColor("#FCE8E6");
            onDanger = Color.parseColor("#9C2820"); success = Color.parseColor("#228A55");
            successContainer = Color.parseColor("#E3F5EA"); warning = Color.parseColor("#C67A14");
            warningContainer = Color.parseColor("#FDF0DC");
        }
        FrameLayout root = new FrameLayout(this); root.setBackgroundColor(background);
        root.setOnApplyWindowInsetsListener((view, insets) -> {
            view.setPadding(insets.getSystemWindowInsetLeft(), insets.getSystemWindowInsetTop(),
                    insets.getSystemWindowInsetRight(), insets.getSystemWindowInsetBottom());
            return insets.consumeSystemWindowInsets();
        });
        // two stacked pages: main list (index 0) and per-space app manager (index 1)
        mainScroll = new ScrollView(this); mainScroll.setFillViewport(true);
        content = column(); content.setPadding(dp(16), dp(16), dp(16), dp(24));
        mainScroll.addView(content, new ScrollView.LayoutParams(-1, -2));
        root.addView(mainScroll, new FrameLayout.LayoutParams(-1, -1));
        detailScroll = new ScrollView(this); detailScroll.setFillViewport(true);
        detailContent = column(); detailContent.setPadding(dp(16), dp(16), dp(16), dp(24));
        detailScroll.addView(detailContent, new ScrollView.LayoutParams(-1, -2));
        root.addView(detailScroll, new FrameLayout.LayoutParams(-1, -1));
        detailScroll.setVisibility(View.GONE);
        setContentView(root); root.requestApplyInsets();
        getWindow().getDecorView().setSystemUiVisibility(dark ? 0 : View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);

        // header
        LinearLayout head = row(); head.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams headIconLp = lp(dp(50), dp(50)); headIconLp.rightMargin = dp(12);
        head.addView(iconBox(VecIcon.TREE, accentContainer, accent, 28, 50), headIconLp);
        LinearLayout headText = column();
        TextView title = new TextView(this);
        title.setText("MiApp XSpace"); title.setTextSize(21); title.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        title.setTextColor(ink); headText.addView(title, lp(-2, -2));
        TextView sub = new TextView(this);
        sub.setText("多分身模块  ·  v" + BuildConfig.VERSION_NAME); sub.setTextSize(12); sub.setTextColor(muted);
        headText.addView(sub, lp(-2, -2));
        head.addView(headText, new LinearLayout.LayoutParams(0, -2, 1f));
        LinearLayout.LayoutParams headLp = new LinearLayout.LayoutParams(-1, -2); headLp.bottomMargin = dp(16);
        content.addView(head, headLp);

        LinearLayout status = card("运行状态", VecIcon.INFO);
        LinearLayout statusRow = row(); statusRow.setGravity(Gravity.CENTER_VERTICAL);
        statusIcon = new ImageView(this);
        statusIcon.setImageDrawable(new VecIcon(VecIcon.INFO)); statusIcon.setColorFilter(muted);
        LinearLayout.LayoutParams sIconLp = lp(dp(30), dp(30)); sIconLp.rightMargin = dp(10);
        statusRow.addView(statusIcon, sIconLp);
        LinearLayout statusText = column();
        activation = new TextView(this); activation.setTextSize(18); activation.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        activation.setTextColor(ink); statusText.addView(activation, lp(-1, -2));
        statusRow.addView(statusText, new LinearLayout.LayoutParams(0, -2, 1f));
        status.addView(statusRow, new LinearLayout.LayoutParams(-1, -2));
        frameworkInfo = new TextView(this); frameworkInfo.setTextSize(13); frameworkInfo.setTextColor(muted);
        frameworkInfo.setTextIsSelectable(true);
        status.addView(frameworkInfo, new LinearLayout.LayoutParams(-1, -2));
        healthDetail = new TextView(this); healthDetail.setTextSize(13); healthDetail.setTextColor(muted);
        healthDetail.setTextIsSelectable(true);
        status.addView(healthDetail, new LinearLayout.LayoutParams(-1, -2));
        showStatus(ActivationStatus.evaluate(!ModuleApplication.services.isEmpty()));

        renderControls();
        renderSpaces();
        renderShellCommands();
        renderAbout();
    }
    @Override public void onBackPressed() { handleBack(); }
    /** API33+ system gesture back calls this callback; older ROMs still use onBackPressed(). */
    private void handleBack() {
        if (showingDetail) { showMainPage(); return; }
        finish();
    }
    private void toast(String message) {
        runOnUiThread(() -> Toast.makeText(this, message, Toast.LENGTH_LONG).show());
    }
    /** Loads per-space auto-boot overrides. The legacy global switch is only a fallback default. */
    private void loadAutoBootFlags() {
        Thread worker = new Thread(() -> {
            try {
                Bundle options = ProfileRpc.call("get-options", null, -1);
                Bundle per = options.getBundle("autoBootSpaces");
                runOnUiThread(() -> {
                    autoBootDefault = options.getBoolean("autoBoot", true);
                    spaceAutoBoot = per == null ? new Bundle() : per;
                    generalResolverMode = options.getBoolean("generalResolverMode", true);
                    resolverExceptions = options.getString("resolverExceptions", "");
                    updateResolverButtons();
                });
            } catch (Exception e) { toast("读取设置失败：" + e.getMessage()); }
        }, "MiApp-options");
        worker.setDaemon(true); worker.start();
    }
    private void updateResolverButtons() {
        if (resolverModeButton != null) resolverModeButton.setText(
                generalResolverMode ? "选择器模式：通用（点击切兼容）" : "选择器模式：兼容（点击切通用）");
        if (resolverExceptionsButton != null) {
            int count = resolverExceptions.isEmpty() ? 0 : resolverExceptions.split("[,\\s;]+").length;
            resolverExceptionsButton.setText("选择器例外包名：" + count + " 个（点击编辑）");
        }
    }
    private void renderControls() {
        LinearLayout spaces = card("分身空间设置", VecIcon.SETTINGS);
        spaces.addView(primaryButton("立即启动/解锁分身空间", view -> new Thread(() -> {
            try {
                Bundle result = ProfileRpc.call("boot-spaces", null, -1);
                int[] booted = result.getIntArray("booted");
                String errors = result.getString("errors", "");
                toast("已尝试启动 " + (booted == null ? 0 : booted.length) + " 个分身" + (errors.isEmpty() ? "" : "；" + errors));
            } catch (Exception e) { toast("启动失败：" + e.getMessage()); }
        }, "MiApp-boot-spaces").start()), cardRowLp());
        spaces.addView(smallButton("清除微信/QQ默认选择（下次重新询问）", accent, view -> new Thread(() -> {
            try {
                Bundle result = ProfileRpc.call("clear-login-defaults", null, -1);
                long token = result.getLong("clearLoginDefaults", 0L);
                if (token <= 0L) throw new IllegalStateException("没有返回清除 token");
                Intent clear = new Intent(LoginDefaultReset.ACTION).setPackage("com.miui.securitycore");
                clear.putExtra("token", token);
                sendBroadcast(clear);
                toast("已清除，下次登录将重新选择");
            } catch (Exception e) { toast("清除失败：" + e.getMessage()); }
        }, "MiApp-clear-login-defaults").start()), new LinearLayout.LayoutParams(-1, -2));
        resolverModeButton = smallButton("选择器模式：通用（点击切兼容）", accent, view -> new Thread(() -> {
            try {
                boolean next = !generalResolverMode;
                Bundle result = ProfileRpc.call("set-resolver-mode", null, next ? 1 : 0);
                if (result.containsKey("error")) throw new IllegalStateException(result.getString("error"));
                generalResolverMode = next;
                runOnUiThread(() -> updateResolverButtons());
                toast(next ? "已切换通用模式：跨空间调用弹选择器，微信/支付宝钉选来源空间"
                        : "已切换兼容模式：关闭来源钉选（QQ/数字身份回跳更稳）");
            } catch (Exception e) { toast("切换失败：" + e.getMessage()); }
        }, "MiApp-resolver-mode").start());
        spaces.addView(resolverModeButton, cardRowLp());
        resolverExceptionsButton = smallButton("选择器例外包名（点击编辑）", muted, view -> {
            EditText input = new EditText(this);
            input.setSingleLine(true);
            input.setText(resolverExceptions);
            input.setHint("多个包名用逗号分隔");
            new AlertDialog.Builder(this)
                    .setTitle("选择器例外包名")
                    .setMessage("这些包在通用模式下仍直接启动，不弹实例选择器；留空表示无例外。")
                    .setView(input)
                    .setPositiveButton("保存", (dialog, which) -> {
                        String value = input.getText().toString().trim();
                        new Thread(() -> {
                            try {
                                Bundle result = ProfileRpc.call("set-resolver-exceptions", value, -1);
                                if (result.containsKey("error")) throw new IllegalStateException(result.getString("error"));
                                resolverExceptions = value;
                                runOnUiThread(() -> updateResolverButtons());
                                toast("例外包名已保存");
                            } catch (Exception e) { toast("保存失败：" + e.getMessage()); }
                        }, "MiApp-resolver-exceptions").start();
                    })
                    .setNegativeButton("取消", null)
                    .show();
        });
        spaces.addView(resolverExceptionsButton, cardRowLp());
        spaces.addView(smallButton("清除全部默认选择（下次重新询问）", danger, view -> new Thread(() -> {
            try {
                Bundle result = ProfileRpc.call("clear-all-resolver-defaults", null, -1);
                long token = result.getLong("clearAllResolverDefaults", 0L);
                if (token <= 0L) throw new IllegalStateException("没有返回清除 token");
                Intent clear = new Intent(LoginDefaultReset.ACTION_CLEAR_ALL).setPackage("com.miui.securitycore");
                clear.putExtra("token", token);
                sendBroadcast(clear);
                toast("已清除全部默认选择");
            } catch (Exception e) { toast("清除失败：" + e.getMessage()); }
        }, "MiApp-clear-all-defaults").start()), cardRowLp());
        loadAutoBootFlags();
    }

    private void runSpaceAction(String action, int id, String name) {
        new Thread(() -> {
            try {
                Bundle result = ProfileRpc.call("set-space-state", action, id);
                if (result.containsKey("error")) throw new IllegalStateException(result.getString("error"));
                String message = "remove-space".equals(action) ? "已删除 " + name
                        : "enable".equals(action) ? "已启用 " + name : "已关闭工作空间 " + name;
                toast(message);
                loadSpaces();
            } catch (Exception e) { toast("操作失败：" + e.getMessage()); }
        }, "MiApp-space-action").start();
    }
    private void spaceAction(String action, int id, String name) {
        if (!"remove-space".equals(action)) { runSpaceAction(action, id, name); return; }
        showDeleteSpaceConfirm(id, name);
    }
    /** Miuix-styled delete confirmation, matching the long-press menu visual language. */
    private void showDeleteSpaceConfirm(int id, String name) {
        LinearLayout box = column();
        box.setBackground(panel(surface));
        box.setPadding(dp(18), dp(18), dp(18), dp(16));

        LinearLayout head = row(); head.setGravity(Gravity.CENTER_VERTICAL);
        ImageView icon = new ImageView(this);
        icon.setImageDrawable(new VecIcon(VecIcon.WARN));
        icon.setColorFilter(danger, android.graphics.PorterDuff.Mode.SRC_IN);
        icon.setBackground(rounded(dangerContainer, 12));
        icon.setPadding(dp(7), dp(7), dp(7), dp(7));
        LinearLayout.LayoutParams iconLp = lp(dp(38), dp(38)); iconLp.rightMargin = dp(12);
        head.addView(icon, iconLp);
        TextView heading = new TextView(this);
        heading.setText("删除空间"); heading.setTextSize(17);
        heading.setTypeface(Typeface.DEFAULT, Typeface.BOLD); heading.setTextColor(danger);
        head.addView(heading, lp(-1, -2));
        LinearLayout.LayoutParams headLp = lp(-1, -2); headLp.bottomMargin = dp(12);
        box.addView(head, headLp);

        TextView msg = new TextView(this);
        msg.setText("确认删除「" + name + "」？\n该空间内所有应用和数据将被删除，删除后需重启才能重新创建同一 ID。");
        msg.setTextSize(13); msg.setTextColor(ink); msg.setLineSpacing(dp(3), 1f);
        LinearLayout.LayoutParams msgLp = lp(-1, -2); msgLp.bottomMargin = dp(16);
        box.addView(msg, msgLp);

        LinearLayout actions = row(); actions.setGravity(Gravity.END);
        Button cancel = smallButton("取消", muted, null);
        Button confirm = smallButton("删除", danger, null);
        final AlertDialog[] holder = new AlertDialog[1];
        cancel.setOnClickListener(v -> { if (holder[0] != null) holder[0].dismiss(); });
        confirm.setOnClickListener(v -> {
            if (holder[0] != null) holder[0].dismiss();
            runSpaceAction("remove-space", id, name);
        });
        LinearLayout.LayoutParams cLp = lp(dp(84), -2);
        actions.addView(cancel, cLp);
        LinearLayout.LayoutParams fLp = lp(dp(84), -2); fLp.leftMargin = dp(8);
        actions.addView(confirm, fLp);
        box.addView(actions, lp(-1, -2));

        holder[0] = new AlertDialog.Builder(this).setView(box).create();
        if (holder[0].getWindow() != null) holder[0].getWindow().setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        holder[0].show();
    }
    /** Long-press a space: Miuix menu with rename / enable-disable / delete. */
    private void showSpaceMenu(int id, String name, String state, boolean owned) {
        final boolean owner = id == 0;
        final boolean spaceDisabled = state != null && state.contains("已禁用");
        final boolean missing = state != null && state.contains("不存在");
        final AlertDialog[] holder = new AlertDialog[1];
        ArrayList<View> rows = new ArrayList<View>();
        if (!owner) {
            rows.add(menuRow(VecIcon.SETTINGS, "重命名", "修改该空间显示名称", accent,
                    () -> promptRenameSpace(id, name), holder));
            // Use the authoritative value from list-spaces (same source as boot-spaces),
            // falling back to the cached bundle only before the first list load completes.
            Boolean autoObj = spaceAutoFlags.get(id);
            boolean auto = autoObj != null ? autoObj
                    : (spaceAutoBoot.containsKey(String.valueOf(id)) ? spaceAutoBoot.getBoolean(String.valueOf(id)) : autoBootDefault);
            rows.add(menuRow(VecIcon.REFRESH, auto ? "关闭开机自启" : "开启开机自启",
                    auto ? "重启后不再自动启动/解锁该空间" : "重启后自动启动/解锁该空间",
                    auto ? muted : accent,
                    () -> setSpaceAutoBoot(id, !auto, name), holder));
            rows.add(menuRow(spaceDisabled ? VecIcon.PLAY : VecIcon.BLOCK,
                    spaceDisabled ? "启用" : "禁用",
                    spaceDisabled ? "启动工作空间并解锁" : "关闭工作空间（保留数据）",
                    spaceDisabled ? accent : muted,
                    () -> { if (!missing) spaceAction(spaceDisabled ? "enable" : "disable", id, name);
                            else toast("空间不存在"); }, holder));
        }
        if (owned) {
            rows.add(menuRow(VecIcon.DELETE, "删除空间", "删除空间及其全部应用数据", danger,
                    () -> spaceAction("remove-space", id, name), holder));
        }
        rows.add(menuRow(VecIcon.CHEVRON, "取消", "关闭菜单", muted, () -> { }, holder));
        holder[0] = showMenu(name, rows.toArray(new View[0]));
    }
    /** Writes autoBoot.<id> into the shared options file; no reboot needed to take effect next boot. */
    private void setSpaceAutoBoot(int id, boolean on, String name) {
        new Thread(() -> {
            try {
                ProfileRpc.call("set-space-auto-boot", on ? "1" : "0", id);
                Bundle options = ProfileRpc.call("get-options", null, -1);
                Bundle per = options.getBundle("autoBootSpaces");
                runOnUiThread(() -> {
                    autoBootDefault = options.getBoolean("autoBoot", true);
                    spaceAutoBoot = per == null ? new Bundle() : per;
                    spaceAutoFlags.put(id, on);
                    loadSpaces(); // refresh the badge on the card immediately
                    toast((on ? "已开启 " : "已关闭 ") + name + " 开机自启");
                });
            } catch (Exception e) { toast("设置失败：" + e.getMessage()); }
        }, "MiApp-space-autoboot").start();
    }
    private void addSpaceRow(int id, String name, String state, boolean owned, boolean autoBoot) {
        LinearLayout row = row(); row.setGravity(Gravity.CENTER_VERTICAL);
        row.setBackground(rounded(surfaceContainer, 16));
        row.setPadding(dp(10), dp(11), dp(10), dp(11));
        int icon = id == 0 ? VecIcon.PHONE : id == CloneSlots.STOCK ? VecIcon.STORAGE : VecIcon.TREE;
        int iconTint = id == 0 || id == CloneSlots.STOCK ? muted : accent;
        LinearLayout.LayoutParams iconLp = lp(dp(40), dp(40)); iconLp.rightMargin = dp(10);
        row.addView(iconBox(icon, surfaceHigh, iconTint, 20, 40), iconLp);

        // Main label + small subtitle (应用2 / MiApp XSpace 999 ...) stacked on the left.
        int a = name == null ? -1 : name.indexOf('（'), b = name == null ? -1 : name.lastIndexOf('）');
        String mainLabel = name == null ? "未知空间" : (a > 0 ? name.substring(0, a).trim() : name);
        String subLabel = (a > 0 && b > a) ? name.substring(a + 1, b).trim() : "";
        LinearLayout info = column();
        TextView label = new TextView(this);
        label.setText(mainLabel); label.setTextSize(14); label.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        label.setTextColor(id == 0 || id == CloneSlots.STOCK ? muted : ink);
        label.setSingleLine(true); label.setEllipsize(android.text.TextUtils.TruncateAt.END);
        info.addView(label, lp(-1, -2));
        if (!subLabel.isEmpty()) {
            TextView sub = new TextView(this);
            sub.setText(subLabel); sub.setTextSize(11); sub.setTextColor(muted);
            sub.setSingleLine(true); sub.setEllipsize(android.text.TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams subLp = lp(-1, -2); subLp.topMargin = dp(2);
            info.addView(sub, subLp);
        }
        row.addView(info, new LinearLayout.LayoutParams(0, -2, 1f));
        // Auto-boot badge (owner space has no auto-boot concept). Green "自启开" when
        // enabled, muted "自启关" otherwise; the value comes from list-spaces, the same
        // authority boot-spaces uses, so it cannot drift from the real setting.
        if (id != 0) {
            boolean autoOn = autoBoot;
            TextView autoView = new TextView(this);
            autoView.setText(autoOn ? "自启开" : "自启关");
            autoView.setTextSize(10);
            autoView.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
            autoView.setTextColor(autoOn ? success : muted);
            autoView.setBackground(rounded(autoOn ? successContainer : surfaceHigh, 8));
            autoView.setPadding(dp(7), dp(3), dp(7), dp(3));
            autoView.setSingleLine(true);
            LinearLayout.LayoutParams autoLp = lp(-2, -2); autoLp.rightMargin = dp(6);
            row.addView(autoView, autoLp);
        }
        // Running state is unified on the right side of the card.
        int sc, sbc;
        if (state != null && state.contains("运行中")) { sc = success; sbc = successContainer; }
        else if (state != null && state.contains("未解锁")) { sc = warning; sbc = warningContainer; }
        else if (state != null && (state.contains("已禁用") || state.contains("静默") || state.contains("不存在"))) { sc = danger; sbc = dangerContainer; }
        else { sc = muted; sbc = surfaceHigh; }
        TextView stateView = new TextView(this);
        stateView.setText(state == null ? "未知" : state); stateView.setTextSize(10);
        stateView.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        stateView.setTextColor(sc); stateView.setBackground(rounded(sbc, 8));
        stateView.setPadding(dp(7), dp(3), dp(7), dp(3));
        stateView.setSingleLine(true); stateView.setEllipsize(android.text.TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams stateLp = lp(-2, -2); stateLp.rightMargin = dp(6);
        row.addView(stateView, stateLp);

        // chevron hints that tapping the space opens its app manager
        ImageView chevron = new ImageView(this);
        chevron.setImageDrawable(new VecIcon(VecIcon.CHEVRON)); chevron.setColorFilter(muted);
        LinearLayout.LayoutParams chevLp = lp(dp(16), dp(16)); chevLp.rightMargin = dp(6);
        row.addView(chevron, chevLp);

        row.setClickable(true);
        row.setOnClickListener(view -> showAppDetail(id, name));
        row.setOnLongClickListener(view -> { showSpaceMenu(id, name, state, owned); return true; });
        LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(-1, -2); rowLp.bottomMargin = dp(8);
        spaceRows.addView(row, rowLp);
    }
    /** Long-press a space row to rename its Android user (persisted by UserManagerService). */
    private void promptRenameSpace(int id, String currentName) {
        if (id == 0) { toast("机主空间不能重命名"); return; }
        String seed = currentName == null ? "" : currentName;
        int a = seed.indexOf("（"), b = seed.lastIndexOf("）");
        String mainSeed = (a > 0 ? seed.substring(0, a) : seed).trim();
        String subSeed = (a > 0 && b > a ? seed.substring(a + 1, b) : "").trim();

        // Miuix-style modal: rounded panel, themed input and capsule buttons, matching
        // the rest of the app instead of the stock system AlertDialog.
        LinearLayout box = column();
        box.setBackground(panel(surface));
        box.setPadding(dp(18), dp(16), dp(18), dp(14));
        TextView head = new TextView(this);
        head.setText("重命名空间"); head.setTextSize(16);
        head.setTypeface(Typeface.DEFAULT, Typeface.BOLD); head.setTextColor(ink);
        LinearLayout.LayoutParams headLp = lp(-1, -2); headLp.bottomMargin = dp(4);
        box.addView(head, headLp);
        text(box, "名称会显示在系统用户与本应用空间中", 12, muted, false);

        EditText mainInput = new EditText(this);
        mainInput.setHint("空间名称");
        mainInput.setText(mainSeed);
        mainInput.setSingleLine(true);
        mainInput.setTextSize(14); mainInput.setTextColor(ink); mainInput.setHintTextColor(muted);
        mainInput.setBackground(rounded(surfaceContainer, 10));
        mainInput.setPadding(dp(12), dp(10), dp(12), dp(10));
        box.addView(mainInput, new LinearLayout.LayoutParams(-1, -2));
        EditText subInput = new EditText(this);
        subInput.setHint("副标（可留空，如 应用2）");
        subInput.setText(subSeed);
        subInput.setSingleLine(true);
        subInput.setTextSize(13); subInput.setTextColor(ink); subInput.setHintTextColor(muted);
        subInput.setBackground(rounded(surfaceContainer, 10));
        subInput.setPadding(dp(12), dp(10), dp(12), dp(10));
        LinearLayout.LayoutParams subLp = lp(-1, -2); subLp.topMargin = dp(8);
        box.addView(subInput, subLp);

        LinearLayout actions = row(); actions.setGravity(Gravity.END);
        LinearLayout.LayoutParams actionsLp = lp(-1, -2); actionsLp.topMargin = dp(12);
        box.addView(actions, actionsLp);
        final AlertDialog[] dialogHolder = new AlertDialog[1];
        Button cancel = smallButton("取消", muted, v -> dialogHolder[0].dismiss());
        Button save = primaryButton("保存", v -> {
            String main = mainInput.getText().toString().trim();
            String sub = subInput.getText().toString().trim();
            if (main.isEmpty()) { toast("空间名称不能为空"); return; }
            String next = sub.isEmpty() ? main : main + "（" + sub + "）";
            dialogHolder[0].dismiss();
            new Thread(() -> {
                try {
                    Bundle result = ProfileRpc.call("rename-space", next, id);
                    if (result.containsKey("error")) throw new IllegalStateException(result.getString("error"));
                    runOnUiThread(() -> { toast("已重命名为 " + next); loadSpaces(); });
                } catch (Exception e) {
                    runOnUiThread(() -> toast("重命名失败：" + e.getMessage()));
                }
            }, "MiApp-rename-" + id).start();
        });
        LinearLayout.LayoutParams cancelLp = lp(-2, -2); cancelLp.rightMargin = dp(8);
        actions.addView(cancel, cancelLp);
        actions.addView(save, lp(-2, -2));

        AlertDialog dialog = new AlertDialog.Builder(this).setView(box).create();
        dialogHolder[0] = dialog;
        if (dialog.getWindow() != null) dialog.getWindow().setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        dialog.show();
        mainInput.post(() -> mainInput.requestFocus());
    }
    private void loadSpaces() {
        Thread worker = new Thread(() -> {
            try {
                Bundle result = ProfileRpc.call("list-spaces", null, -1);
                if (result.containsKey("error")) throw new IllegalStateException(result.getString("error"));
                int[] ids = result.getIntArray("ids");
                String[] names = result.getStringArray("names");
                String[] states = result.getStringArray("states");
                boolean[] owned = result.getBooleanArray("owned");
                boolean[] autoArr = result.getBooleanArray("autoBoot");
                runOnUiThread(() -> {
                    if (spaceRows == null || ids == null || names == null || states == null) return;
                    spaceRows.removeAllViews();
                    if (ids.length == 0) { text(spaceRows, "未发现可用空间", 13, muted, false); return; }
                    spaceAutoFlags.clear();
                    for (int i = 0; i < ids.length; i++) {
                        boolean auto = autoArr != null && i < autoArr.length && autoArr[i];
                        spaceAutoFlags.put(ids[i], auto);
                        addSpaceRow(ids[i], names[i], states[i], owned != null && i < owned.length && owned[i], auto);
                    }
                });
            } catch (Exception e) { toast("读取空间列表失败：" + e.getMessage()); }
        }, "MiApp-spaces");
        worker.setDaemon(true); worker.start();
    }
    private void renderSpaces() {
        LinearLayout manager = card("空间管理", VecIcon.TREE);
        text(manager, "点击任一空间进入其应用管理页；删除仅对模块自有空间开放。", 12, muted, false);
        spaceRows = column(); manager.addView(spaceRows, new LinearLayout.LayoutParams(-1, -2));
        LinearLayout.LayoutParams refreshLp = new LinearLayout.LayoutParams(-1, -2); refreshLp.topMargin = dp(6);
        manager.addView(smallButton("刷新列表", accent, view -> loadSpaces()), refreshLp);
        loadSpaces();
    }

    private void runAppAction(String action, String pkg, int id) {
        new Thread(() -> {
            try {
                Bundle result = ProfileRpc.call("space-package-action", action + "|" + pkg, id);
                if (result.containsKey("error")) throw new IllegalStateException(result.getString("error"));
                boolean unfrozen = result.getBoolean("unfrozen", false);
                toast("完成：" + action + " " + pkg + (unfrozen ? "（已自动解冻）" : ""));
                loadApps(id);
            } catch (Exception e) { toast("操作失败：" + e.getMessage()); }
        }, "MiApp-app-action").start();
    }
    private void appAction(String action, String pkg, int id) {
        if (!"uninstall".equals(action)) { runAppAction(action, pkg, id); return; }
        new AlertDialog.Builder(this)
            .setTitle("卸载应用")
            .setMessage("确认从空间 " + id + " 卸载 " + pkg + "？\n该空间内此应用的数据会被删除。")
            .setNegativeButton("取消", null)
            .setPositiveButton("卸载", (dialog, which) -> runAppAction(action, pkg, id))
            .show();
    }
    private Drawable appIconDrawable(Bitmap bitmap, boolean system) {
        if (bitmap == null || bitmap.isRecycled()) {
            VecIcon fallback = new VecIcon(VecIcon.APPS);
            fallback.setColorFilter(system ? muted : accent, android.graphics.PorterDuff.Mode.SRC_IN);
            return fallback;
        }
        BitmapDrawable icon = new BitmapDrawable(getResources(), bitmap);
        icon.setAntiAlias(true);
        icon.setGravity(Gravity.CENTER);
        return icon;
    }
    /** Miuix-like menu row: tinted icon box, title + subtitle, capsule-card surface. */
    private View menuRow(int iconKind, String title, String subtitle, int tint,
                         final Runnable action, final AlertDialog[] holder) {
        LinearLayout item = row(); item.setGravity(Gravity.CENTER_VERTICAL);
        item.setBackground(rounded(surfaceContainer, 14));
        item.setPadding(dp(12), dp(10), dp(12), dp(10));
        ImageView icon = new ImageView(this);
        icon.setImageDrawable(new VecIcon(iconKind));
        icon.setColorFilter(tint, android.graphics.PorterDuff.Mode.SRC_IN);
        icon.setBackground(rounded(tint == danger ? dangerContainer : accentContainer, 12));
        icon.setPadding(dp(6), dp(6), dp(6), dp(6));
        LinearLayout.LayoutParams iconLp = lp(dp(34), dp(34)); iconLp.rightMargin = dp(10);
        item.addView(icon, iconLp);
        LinearLayout texts = column();
        TextView t = new TextView(this); t.setText(title); t.setTextSize(14);
        t.setTypeface(Typeface.DEFAULT, Typeface.BOLD); t.setTextColor(tint == danger ? danger : ink);
        texts.addView(t, lp(-2, -2));
        TextView s = new TextView(this); s.setText(subtitle); s.setTextSize(11); s.setTextColor(muted);
        texts.addView(s, lp(-2, -2));
        item.addView(texts, new LinearLayout.LayoutParams(0, -2, 1f));
        item.setOnClickListener(v -> { if (holder[0] != null) holder[0].dismiss(); action.run(); });
        return item;
    }
    private AlertDialog showMenu(String title, View... rows) {
        LinearLayout box = column();
        box.setBackground(panel(surface));
        box.setPadding(dp(16), dp(14), dp(16), dp(14));
        TextView heading = new TextView(this); heading.setText(title); heading.setTextSize(16);
        heading.setTypeface(Typeface.DEFAULT, Typeface.BOLD); heading.setTextColor(ink);
        heading.setSingleLine(true); heading.setEllipsize(android.text.TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams headingLp = lp(-1, -2); headingLp.bottomMargin = dp(10);
        box.addView(heading, headingLp);
        for (View rowView : rows) {
            LinearLayout.LayoutParams lpRow = lp(-1, -2); lpRow.bottomMargin = dp(6);
            box.addView(rowView, lpRow);
        }
        AlertDialog dialog = new AlertDialog.Builder(this).setView(box).create();
        if (dialog.getWindow() != null) dialog.getWindow().setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        dialog.show();
        return dialog;
    }
    private void showAppMenu(int id, String pkg, String label, boolean system, boolean frozen) {
        final AlertDialog[] holder = new AlertDialog[1];
        View launch = menuRow(VecIcon.PLAY, frozen ? "启用（解冻并启动）" : "启动",
                "直接启动当前空间内的应用，冻结应用会自动解冻", accent,
                () -> appAction("launch", pkg, id), holder);
        View toggle = system ? null : menuRow(VecIcon.BLOCK, frozen ? "解冻" : "冻结",
                frozen ? "恢复该空间内应用的运行状态" : "冻结后应用不可启动，数据会保留", muted,
                () -> appAction(frozen ? "unfreeze" : "freeze", pkg, id), holder);
        View add = system ? null : menuRow(VecIcon.APPS, "添加到其他分身",
                "选择一个尚未安装该应用的 CLONE 空间", accent,
                () -> showAddToSpaceMenu(id, pkg, label), holder);
        View remove = system ? null : menuRow(VecIcon.DELETE, "卸载",
                "从空间 " + id + " 卸载应用及其数据", danger,
                () -> appAction("uninstall", pkg, id), holder);
        View cancel = menuRow(VecIcon.CHEVRON, "取消", "关闭菜单", muted, () -> { }, holder);
        if (system) holder[0] = showMenu(label, launch, cancel);
        else holder[0] = showMenu(label, launch, toggle, add, remove, cancel);
    }
    private void showAddToSpaceMenu(final int currentId, final String pkg, final String label) {
        new Thread(() -> {
            Bundle instances = null, spaces = null; String err = null;
            try {
                instances = ProfileRpc.call("instances", pkg, -1);
                spaces = ProfileRpc.call("list-spaces", null, -1);
            } catch (Exception e) { err = e.getMessage(); }
            final Bundle finalInstances = instances, finalSpaces = spaces;
            final String finalErr = err;
            runOnUiThread(() -> {
                if (finalErr != null) { toast("读取分身失败：" + finalErr); return; }
                Set<Integer> installedIn = new HashSet<Integer>();
                int[] have = finalInstances == null ? null : finalInstances.getIntArray("ids");
                if (have != null) for (int item : have) installedIn.add(item);
                int[] ids = finalSpaces == null ? null : finalSpaces.getIntArray("ids");
                String[] names = finalSpaces == null ? null : finalSpaces.getStringArray("names");
                boolean[] owned = finalSpaces == null ? null : finalSpaces.getBooleanArray("owned");
                final List<Integer> targets = new ArrayList<Integer>();
                final List<String> targetNames = new ArrayList<String>();
                if (ids != null) for (int i = 0; i < ids.length; i++) {
                    int target = ids[i];
                    if (target == 0 || target == currentId || installedIn.contains(target)) continue;
                    if (owned == null || i >= owned.length || !owned[i]) continue;
                    targets.add(target);
                    targetNames.add((names != null && i < names.length) ? names[i] : ("分身 " + target));
                }
                if (targets.isEmpty()) { toast("没有可添加的其他分身"); return; }
                final AlertDialog[] holder = new AlertDialog[1];
                List<View> rows = new ArrayList<View>();
                for (int i = 0; i < targets.size(); i++) {
                    final int target = targets.get(i);
                    rows.add(menuRow(VecIcon.APPS, targetNames.get(i), "ID " + target + " · 安装现有应用到该空间",
                            accent, () -> addAppToSpace(currentId, pkg, target), holder));
                }
                rows.add(menuRow(VecIcon.CHEVRON, "取消", "关闭菜单", muted, () -> { }, holder));
                holder[0] = showMenu("添加 " + label + " 到分身", rows.toArray(new View[0]));
            });
        }, "MiApp-add-targets").start();
    }
    private void addAppToSpace(final int currentId, final String pkg, final int target) {
        new Thread(() -> {
            try {
                Bundle result = ProfileRpc.call("add-to-space", pkg, target);
                if (result.containsKey("error")) throw new IllegalStateException(result.getString("error"));
                toast(result.getBoolean("already", false) ? "该应用已在分身 " + target : "已添加到分身 " + target);
                loadApps(currentId);
                loadSpaces();
            } catch (Exception e) { toast("添加失败：" + e.getMessage()); }
        }, "MiApp-add-to-space").start();
    }
    private View addAppCell(int id, String pkg, String label, boolean system, boolean frozen, Bitmap icon) {
        LinearLayout cell = column();
        cell.setBackground(rounded(surfaceContainer, 16));
        cell.setPadding(dp(6), dp(10), dp(6), dp(10));
        cell.setGravity(Gravity.CENTER_HORIZONTAL);
        ImageView image = new ImageView(this);
        image.setImageDrawable(appIconDrawable(icon, system));
        image.setLayoutParams(lp(dp(40), dp(40)));
        cell.addView(image);
        if (pkg != null) appIconViews.put(pkg, new IconSlot(image, system));
        String shortLabel = label;
        int cut = label == null ? -1 : label.indexOf("（");
        if (cut > 0) shortLabel = label.substring(0, cut);
        final String finalLabel = shortLabel;
        TextView name = new TextView(this);
        name.setText(finalLabel); name.setTextSize(11); name.setTextColor(ink);
        name.setGravity(Gravity.CENTER); name.setSingleLine(true);
        name.setEllipsize(android.text.TextUtils.TruncateAt.END);
        cell.addView(name, lp(-1, -2));
        LinearLayout badgeWrap = row(); badgeWrap.setGravity(Gravity.CENTER_HORIZONTAL);
        badge(badgeWrap, frozen ? "已冻结" : "已启用", frozen ? warning : success,
                frozen ? warningContainer : successContainer);
        LinearLayout.LayoutParams badgeLp = lp(-2, -2); badgeLp.topMargin = dp(4);
        cell.addView(badgeWrap, badgeLp);
        View.OnClickListener open = v -> showAppMenu(id, pkg, finalLabel, system, frozen);
        cell.setOnClickListener(open);
        cell.setOnLongClickListener(v -> { showAppMenu(id, pkg, finalLabel, system, frozen); return true; });
        return cell;
    }
    private void loadApps(final int id) {
        final int generation = ++appLoadGeneration;
        final boolean onlyMulti = onlyMultiApps;
        final String initialQuery = appSearch == null ? "" : appSearch.getText().toString();
        new Thread(() -> {
            try {
                Bundle result = ProfileRpc.call("list-space-packages", null, id);
                if (result.containsKey("error")) throw new IllegalStateException(result.getString("error"));
                String[] packages = result.getStringArray("packages");
                String[] labels = result.getStringArray("labels");
                boolean[] system = result.getBooleanArray("system");
                boolean[] frozen = result.getBooleanArray("frozen");
                boolean[] multi = result.getBooleanArray("multi");
                int count = packages == null ? 0 : packages.length;
                final AppListSnapshot snapshot = new AppListSnapshot(
                        packages == null ? new String[0] : packages,
                        labels == null ? new String[count] : labels,
                        system == null ? new boolean[count] : system,
                        frozen == null ? new boolean[count] : frozen,
                        multi == null ? new boolean[count] : multi);
                // Show the list immediately with cached/placeholder icons; icon loading never
                // blocks the grid again. This matters most in the owner space (hundreds apps).
                runOnUiThread(() -> {
                    if (generation != appLoadGeneration) return;
                    appSnapshot = snapshot;
                    renderAppGrid(initialQuery);
                });

                Parcelable[] rawIcons = result.getParcelableArray("icons");
                if (rawIcons != null) for (int i = 0; i < count && i < rawIcons.length; i++) {
                    if (rawIcons[i] instanceof Bitmap && packages[i] != null) {
                        Bitmap b = (Bitmap) rawIcons[i];
                        if (!b.isRecycled()) AppIcons.put(packages[i], b);
                    }
                }
                // Visible/filtered apps first, then the rest in 40-app batches. Each batch
                // repaints only the ImageViews already on screen instead of rebuilding views.
                List<String> ordered = orderedIconPackages(snapshot, initialQuery, onlyMulti);
                for (int start = 0; start < ordered.size(); start += 40) {
                    if (generation != appLoadGeneration) return;
                    List<String> batch = ordered.subList(start, Math.min(ordered.size(), start + 40));
                    AppIcons.prefetchFromServer(batch, id);
                    for (String pkg : batch) if (AppIcons.cached(pkg) == null) AppIcons.loadLocal(this, pkg);
                    runOnUiThread(() -> {
                        if (generation == appLoadGeneration) refreshAppIcons();
                    });
                }
                android.util.Log.i("MiAppXSpace", "loadApps id=" + id + " apps=" + count + " icons ready");
            } catch (Exception e) {
                if (generation == appLoadGeneration) toast("读取应用失败：" + e.getMessage());
            }
        }, "MiApp-apps-" + generation).start();
    }
    /** Put apps matching the active search/filter first so their icons land in the first
     *  batches; the rest follow in background order. */
    private List<String> orderedIconPackages(AppListSnapshot snap, String query, boolean onlyMulti) {
        List<String> first = new ArrayList<String>(), rest = new ArrayList<String>();
        String q = query == null ? "" : query.trim().toLowerCase(Locale.ROOT);
        for (int i = 0; i < snap.size(); i++) {
            String pkg = snap.packages[i];
            if (pkg == null) continue;
            String label = i < snap.labels.length ? snap.labels[i] : pkg;
            boolean wanted = (!q.isEmpty() && (label.toLowerCase(Locale.ROOT).contains(q)
                    || pkg.toLowerCase(Locale.ROOT).contains(q)))
                    || (onlyMulti && detailSpaceId != 0 && i < snap.multi.length && snap.multi[i]);
            (wanted ? first : rest).add(pkg);
        }
        first.addAll(rest);
        return first;
    }
    /** UI-thread only: paint newly available icons into the live grid cells. */
    private void refreshAppIcons() {
        if (appIconViews.isEmpty()) return;
        for (Map.Entry<String, IconSlot> e : appIconViews.entrySet()) {
            Bitmap b = AppIcons.cached(e.getKey());
            if (b != null) e.getValue().view.setImageDrawable(appIconDrawable(b, e.getValue().system));
        }
    }
    private void renderAppGrid(String query) {
        if (appRows == null) return;
        AppListSnapshot snap = appSnapshot;
        appRows.removeAllViews();
        appIconViews.clear();
        if (snap == null || snap.size() == 0) { text(appRows, "该空间没有应用", 13, muted, false); return; }
        String q = query == null ? "" : query.trim().toLowerCase(Locale.ROOT);
        List<Integer> visible = new ArrayList<Integer>();
        for (int i = 0; i < snap.size(); i++) {
            String pkg = snap.packages[i];
            if (pkg == null) continue;
            if (onlyMultiApps && detailSpaceId != 0 && !(i < snap.multi.length && snap.multi[i])) continue;
            String label = i < snap.labels.length ? snap.labels[i] : pkg;
            if (q.isEmpty() || label.toLowerCase(Locale.ROOT).contains(q)
                    || pkg.toLowerCase(Locale.ROOT).contains(q)) visible.add(i);
        }
        if (visible.isEmpty()) { text(appRows, "没有匹配的应用", 13, muted, false); return; }
        GridLayout grid = new GridLayout(this);
        grid.setColumnCount(4);
        grid.setAlignmentMode(GridLayout.ALIGN_BOUNDS);
        appRows.addView(grid, new LinearLayout.LayoutParams(-1, -2));
        for (int index : visible) {
            GridLayout.LayoutParams cellLp = new GridLayout.LayoutParams();
            cellLp.width = 0; cellLp.height = android.view.ViewGroup.LayoutParams.WRAP_CONTENT;
            cellLp.columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f);
            cellLp.setMargins(dp(4), dp(4), dp(4), dp(4));
            grid.addView(addAppCell(detailSpaceId, snap.packages[index],
                    index < snap.labels.length ? snap.labels[index] : snap.packages[index],
                    index < snap.system.length && snap.system[index],
                    index < snap.frozen.length && snap.frozen[index],
                    AppIcons.cached(snap.packages[index])), cellLp);
        }
    }
    /** Second-level page: application manager for one space. Entered by tapping a space row. */
    private void showAppDetail(int id, String name) {
        detailSpaceId = id;
        detailSpaceName = name;
        detailContent.removeAllViews();

        // top bar with back button + title
        LinearLayout bar = row(); bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(0, 0, 0, dp(14));
        LinearLayout back = row(); back.setGravity(Gravity.CENTER_VERTICAL);
        back.setBackground(rounded(accentContainer, 50));
        back.setPadding(dp(8), dp(8), dp(8), dp(8));
        ImageView backIcon = new ImageView(this);
        backIcon.setImageDrawable(new VecIcon(VecIcon.CHEVRON)); backIcon.setColorFilter(accent);
        backIcon.setRotation(180);
        backIcon.setLayoutParams(lp(dp(20), dp(20)));
        back.addView(backIcon, lp(dp(20), dp(20)));
        LinearLayout barText = column();
        TextView barTitle = new TextView(this);
        barTitle.setText(name + " · 应用管理"); barTitle.setTextSize(18);
        barTitle.setTypeface(Typeface.DEFAULT, Typeface.BOLD); barTitle.setTextColor(ink);
        barTitle.setSingleLine(true); barTitle.setEllipsize(android.text.TextUtils.TruncateAt.END);
        barText.addView(barTitle, lp(-1, -2));
        TextView barSub = new TextView(this);
        barSub.setText("ID " + id + "  ·  主空间应用只提供启动，克隆空间支持冻结/解冻与卸载");
        barSub.setTextSize(12); barSub.setTextColor(muted);
        barText.addView(barSub, lp(-1, -2));
        LinearLayout.LayoutParams barTextLp = new LinearLayout.LayoutParams(0, -2, 1f);
        barTextLp.leftMargin = dp(12);
        bar.addView(barText, barTextLp);
        back.setOnClickListener(view -> showMainPage());
        bar.addView(back, lp(-2, -2));
        detailContent.addView(bar, new LinearLayout.LayoutParams(-1, -2));

        appSnapshot = null; appLoadGeneration++; // onlyMultiApps is persisted across restarts
        LinearLayout apps = card(detailContent, "应用列表", VecIcon.APPS);
        appSearch = new EditText(this);
        appSearch.setHint("搜索应用名称 / 包名");
        appSearch.setSingleLine(true); appSearch.setTextSize(14); appSearch.setTextColor(ink);
        appSearch.setBackground(rounded(surfaceContainer, 12));
        appSearch.setPadding(dp(12), dp(10), dp(12), dp(10));
        apps.addView(appSearch, new LinearLayout.LayoutParams(-1, -2));
        // "Only multi-open apps" filter — only for CLONE spaces (main space excluded).
        if (id != 0) {
            LinearLayout filterRow = row(); filterRow.setPadding(0, dp(8), 0, 0);
            Button filter = smallButton(onlyMultiApps ? "只看多开应用：开" : "只看多开应用：关", muted, null);
            final Button filterBtn = filter;
            filterBtn.setTextColor(onlyMultiApps ? accent : muted);
            filterBtn.setBackground(rounded(onlyMultiApps ? accentContainer : surfaceHigh, 50));
            filter.setOnClickListener(view -> {
                onlyMultiApps = !onlyMultiApps;
                getSharedPreferences(PREF_UI, MODE_PRIVATE).edit().putBoolean(KEY_ONLY_MULTI, onlyMultiApps).apply();
                filterBtn.setText(onlyMultiApps ? "只看多开应用：开" : "只看多开应用：关");
                filterBtn.setTextColor(onlyMultiApps ? accent : muted);
                filterBtn.setBackground(rounded(onlyMultiApps ? accentContainer : surfaceHigh, 50));
                renderAppGrid(appSearch == null ? "" : appSearch.getText().toString());
            });
            filterRow.addView(filter, lp(-2, -2));
            apps.addView(filterRow, new LinearLayout.LayoutParams(-1, -2));
        }
        appSearch.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            public void onTextChanged(CharSequence s, int a, int b, int c) { renderAppGrid(s == null ? "" : s.toString()); }
            public void afterTextChanged(android.text.Editable s) { }
        });
        text(apps, "点击或长按应用卡片可启动 / 冻结 / 解冻 / 卸载，或添加到其他分身。", 12, muted, false);
        appRows = column(); apps.addView(appRows, new LinearLayout.LayoutParams(-1, -2));
        apps.addView(smallButton("刷新应用列表", accent, view -> loadApps(detailSpaceId)), new LinearLayout.LayoutParams(-1, -2));

        showingDetail = true;
        mainScroll.setVisibility(View.GONE);
        detailScroll.setVisibility(View.VISIBLE);
        detailScroll.scrollTo(0, 0);
        loadApps(id);
    }
    private void showMainPage() {
        showingDetail = false;
        detailScroll.setVisibility(View.GONE);
        mainScroll.setVisibility(View.VISIBLE);
    }
    // ---------------- gesture shell command card ----------------
    /** Builds copy-ready shell commands for gesture managers (cebian etc.).
     *  Three pickers (space / app / action) compose one parameterised broadcast command;
     *  with no app selected the action is a space-level enable/disable/toggle. */
    private void renderShellCommands() {
        LinearLayout card = card("手势命令", VecIcon.LINK);
        text(card, "复制命令到手势软件作为 shell 动作执行；点命令本身可选中局部文本。", 12, muted, false);

        // Section 1: fixed overlay command
        TextView overlayTag = new TextView(this);
        overlayTag.setText("呼出浮窗"); overlayTag.setTextSize(12);
        overlayTag.setTypeface(Typeface.DEFAULT, Typeface.BOLD); overlayTag.setTextColor(accent);
        card.addView(overlayTag, lp(-2, -2));
        TextView overlayCmd = new TextView(this);
        overlayCmd.setText(SHELL_OVERLAY_CMD); overlayCmd.setTextSize(11); overlayCmd.setTextColor(ink);
        overlayCmd.setTextIsSelectable(true);
        overlayCmd.setBackground(rounded(surfaceContainer, 10));
        overlayCmd.setPadding(dp(10), dp(8), dp(10), dp(8));
        card.addView(overlayCmd, new LinearLayout.LayoutParams(-1, -2));
        Button copyOverlay = smallButton("一键复制呼出浮窗命令", accent, v -> copyToClipboard(SHELL_OVERLAY_CMD));
        LinearLayout.LayoutParams copyOverlayLp = lp(-2, -2); copyOverlayLp.topMargin = dp(4);
        card.addView(copyOverlay, copyOverlayLp);

        // Section 2: parameterised command builder
        TextView builderTag = new TextView(this);
        builderTag.setText("参数化命令（空间 / 应用 / 操作）"); builderTag.setTextSize(12);
        builderTag.setTypeface(Typeface.DEFAULT, Typeface.BOLD); builderTag.setTextColor(accent);
        LinearLayout.LayoutParams builderTagLp = lp(-2, -2); builderTagLp.topMargin = dp(10);
        card.addView(builderTag, builderTagLp);

        cmdSpaceValue = new TextView(this);
        cmdAppValue = new TextView(this);
        cmdActionValue = new TextView(this);
        resetCommandBuilderViews();

        LinearLayout spaceRow = pickerRow(VecIcon.TREE, "空间", cmdSpaceValue);
        spaceRow.setOnClickListener(v -> pickSpace());
        card.addView(spaceRow, cardRowLp());
        LinearLayout appRow = pickerRow(VecIcon.APPS, "应用", cmdAppValue);
        appRow.setOnClickListener(v -> pickApp());
        card.addView(appRow, cardRowLp());
        LinearLayout actionRow = pickerRow(VecIcon.PLAY, "操作", cmdActionValue);
        actionRow.setOnClickListener(v -> pickAction());
        card.addView(actionRow, cardRowLp());

        cmdPreview = new TextView(this);
        cmdPreview.setTextSize(11); cmdPreview.setTextColor(ink);
        cmdPreview.setTextIsSelectable(true);
        cmdPreview.setBackground(rounded(surfaceContainer, 10));
        cmdPreview.setPadding(dp(10), dp(8), dp(10), dp(8));
        LinearLayout.LayoutParams previewLp = new LinearLayout.LayoutParams(-1, -2); previewLp.topMargin = dp(6);
        card.addView(cmdPreview, previewLp);

        Button copyCmd = primaryButton("一键复制命令", v -> {
            String built = buildCommand();
            if (built == null) { toast("请先选好空间和操作"); return; }
            copyToClipboard(built);
        });
        LinearLayout.LayoutParams copyCmdLp = lp(-1, -2); copyCmdLp.topMargin = dp(6);
        card.addView(copyCmd, copyCmdLp);
        refreshCommandPreview();
    }

    /** A tappable picker row: icon + label on the left, current value + chevron on the right. */
    private LinearLayout pickerRow(int iconKind, String label, TextView value) {
        LinearLayout item = row(); item.setGravity(Gravity.CENTER_VERTICAL);
        item.setBackground(rounded(surfaceContainer, 14));
        item.setPadding(dp(12), dp(9), dp(12), dp(9));
        LinearLayout.LayoutParams iconLp = lp(dp(30), dp(30)); iconLp.rightMargin = dp(10);
        item.addView(iconBox(iconKind, accentContainer, accent, 16, 30), iconLp);
        TextView title = new TextView(this);
        title.setText(label); title.setTextSize(14); title.setTextColor(ink);
        title.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        item.addView(title, lp(-2, -2));
        value.setTextSize(12); value.setTextColor(muted);
        value.setSingleLine(true); value.setEllipsize(android.text.TextUtils.TruncateAt.END);
        item.addView(value, new LinearLayout.LayoutParams(0, -2, 1f));
        ImageView chevron = new ImageView(this);
        chevron.setImageDrawable(new VecIcon(VecIcon.CHEVRON)); chevron.setColorFilter(muted);
        item.addView(chevron, lp(dp(16), dp(16)));
        return item;
    }

    private void resetCommandBuilderViews() {
        cmdUserId = -1; cmdSpaceName = null; cmdPkg = null; cmdAppLabel = null; cmdActionType = null;
        cmdSpaceValue.setText("未选择"); cmdAppValue.setText("未选择（= 空间操作）");
        cmdActionValue.setText("未选择");
    }

    /** Pull space list in the background, then show a picker menu. */
    private void pickSpace() {
        toast("正在读取空间列表…");
        new Thread(() -> {
            Bundle spaces = null; String err = null;
            try { spaces = ProfileRpc.call("list-spaces", null, -1); }
            catch (Exception e) { err = e.getMessage(); }
            final Bundle result = spaces; final String error = err;
            runOnUiThread(() -> {
                if (error != null || result == null) { toast("读取空间失败：" + error); return; }
                int[] ids = result.getIntArray("ids");
                String[] names = result.getStringArray("names");
                if (ids == null || names == null || ids.length == 0) { toast("没有可用空间"); return; }
                final AlertDialog[] holder = new AlertDialog[1];
                ArrayList<View> rows = new ArrayList<View>();
                for (int i = 0; i < ids.length; i++) {
                    final int id = ids[i]; final String name = names[i];
                    rows.add(menuRow(id == 0 ? VecIcon.PHONE : VecIcon.TREE, name, "user id " + id,
                            accent, () -> onSpaceChosen(id, name), holder));
                }
                rows.add(menuRow(VecIcon.CHEVRON, "取消", "关闭", muted, () -> { }, holder));
                holder[0] = showMenu("选择空间", rows.toArray(new View[0]));
            });
        }, "MiApp-cmd-spaces").start();
    }

    private void onSpaceChosen(int id, String name) {
        cmdUserId = id; cmdSpaceName = name;
        cmdPkg = null; cmdAppLabel = null; cmdActionType = null;
        cmdSpaceValue.setText(name + "（" + id + "）");
        cmdAppValue.setText(id == 0 ? "必选（主空间只能选应用）" : "未选择（= 空间操作）");
        cmdActionValue.setText("未选择");
        refreshCommandPreview();
        // Clone spaces: proactively load multi-open apps. Owner space: leave it to the
        // user tapping "应用", which opens the searchable picker (owner cannot be disabled).
        if (id != 0) pickApp();
    }

    /** Load apps of the chosen space in the background, then show a searchable, scrollable
     *  picker with real icons. Clone spaces show only manual multi-open apps (system apps
     *  filtered out); the owner space shows all apps and requires search to narrow down. */
    private void pickApp() {
        if (cmdUserId < 0) { toast("请先选择空间"); return; }
        final int id = cmdUserId;
        final boolean owner = id == 0;
        toast("正在读取 " + cmdSpaceName + " 的应用…");
        new Thread(() -> {
            Bundle apps = null; String err = null;
            try { apps = ProfileRpc.call("list-space-packages", null, id); }
            catch (Exception e) { err = e.getMessage(); }
            final Bundle result = apps; final String error = err;
            runOnUiThread(() -> {
                if (error != null || result == null) { toast("读取应用失败：" + error); return; }
                String[] pkgs = result.getStringArray("packages");
                String[] labels = result.getStringArray("labels");
                boolean[] multi = result.getBooleanArray("multi");
                if (pkgs == null || labels == null || pkgs.length == 0) { toast("该空间没有应用"); return; }
                // Build the candidate list: clone spaces only manual multi-open apps.
                final ArrayList<String> cp = new ArrayList<String>(), cl = new ArrayList<String>();
                for (int i = 0; i < pkgs.length; i++) {
                    if (!owner && (multi == null || i >= multi.length || !multi[i])) continue;
                    cp.add(pkgs[i]); cl.add(labels[i]);
                }
                final String[] fp = cp.toArray(new String[0]);
                final String[] fl = cl.toArray(new String[0]);
                if (fp.length == 0) { toast("该空间没有多开应用"); return; }
                // Prefetch real icons in the background; UI shows a vector placeholder
                // first and the list refreshes as icon batches arrive.
                new Thread(() -> {
                    java.util.List<String> all = java.util.Arrays.asList(fp);
                    AppIcons.prefetchFromServer(all, id, () -> runOnUiThread(this::refreshAppPickerList));
                    for (String p : fp) if (AppIcons.cached(p) == null) AppIcons.loadLocal(MainActivity.this, p);
                    runOnUiThread(this::refreshAppPickerList);
                }, "MiApp-cmd-icons").start();
                showAppPickerDialog(owner, fp, fl);
            });
        }, "MiApp-cmd-apps").start();
    }

    /** Searchable, scrollable app picker. Owner space starts with the search field focused. */
    private void showAppPickerDialog(final boolean owner, final String[] pkgs, final String[] labels) {
        LinearLayout box = column();
        box.setBackground(panel(surface));
        box.setPadding(dp(18), dp(16), dp(18), dp(14));
        TextView head = new TextView(this);
        head.setText(owner ? "选择应用（主空间，输入搜索）" : "选择多开应用（" + pkgs.length + "）");
        head.setTextSize(16); head.setTypeface(Typeface.DEFAULT, Typeface.BOLD); head.setTextColor(ink);
        LinearLayout.LayoutParams headLp = lp(-1, -2); headLp.bottomMargin = dp(10);
        box.addView(head, headLp);

        cmdAppPickerQuery = new EditText(this);
        cmdAppPickerQuery.setHint(owner ? "输入应用名 / 包名搜索" : "搜索应用名 / 包名（可选）");
        cmdAppPickerQuery.setSingleLine(true);
        cmdAppPickerQuery.setTextSize(13);
        cmdAppPickerQuery.setTextColor(ink); cmdAppPickerQuery.setHintTextColor(muted);
        cmdAppPickerQuery.setBackground(rounded(surfaceContainer, 10));
        cmdAppPickerQuery.setPadding(dp(12), dp(10), dp(12), dp(10));
        box.addView(cmdAppPickerQuery, new LinearLayout.LayoutParams(-1, -2));

        cmdAppPickerList = new LinearLayout(this); cmdAppPickerList.setOrientation(LinearLayout.VERTICAL);
        ScrollView scroller = new ScrollView(this);
        scroller.setVerticalScrollBarEnabled(true);
        scroller.addView(cmdAppPickerList, new ScrollView.LayoutParams(-1, -2));
        LinearLayout.LayoutParams listLp = new LinearLayout.LayoutParams(-1, 0, 1f);
        listLp.topMargin = dp(8); listLp.height = dp(360);
        scroller.setLayoutParams(listLp);
        box.addView(scroller);
        cmdAppPickerPkgs = pkgs; cmdAppPickerLabels = labels;
        refreshAppPickerList();

        cmdAppPickerQuery.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            public void onTextChanged(CharSequence s, int a, int b, int c) { refreshAppPickerList(); }
            public void afterTextChanged(android.text.Editable s) { }
        });
        cmdAppPickerDialog = new AlertDialog.Builder(this).setView(box).create();
        if (cmdAppPickerDialog.getWindow() != null)
            cmdAppPickerDialog.getWindow().setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        cmdAppPickerDialog.show();
        if (owner) cmdAppPickerQuery.post(() -> {
            cmdAppPickerQuery.requestFocus();
            android.view.inputmethod.InputMethodManager imm =
                    (android.view.inputmethod.InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
            if (imm != null) imm.showSoftInput(cmdAppPickerQuery, android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT);
        });
    }

    /** Rebuild the picker rows from the current query + cached icons. */
    private void refreshAppPickerList() {
        if (cmdAppPickerList == null || cmdAppPickerPkgs == null) return;
        String q = cmdAppPickerQuery == null ? "" : cmdAppPickerQuery.getText().toString().trim().toLowerCase(Locale.ROOT);
        cmdAppPickerList.removeAllViews();
        int shown = 0;
        for (int i = 0; i < cmdAppPickerPkgs.length; i++) {
            String pkg = cmdAppPickerPkgs[i], label = cmdAppPickerLabels[i];
            if (!q.isEmpty() && !label.toLowerCase(Locale.ROOT).contains(q) && !pkg.toLowerCase(Locale.ROOT).contains(q)) continue;
            shown++;
            final String fp = pkg, fl = label;
            LinearLayout item = row(); item.setGravity(Gravity.CENTER_VERTICAL);
            item.setBackground(rounded(surfaceContainer, 12));
            item.setPadding(dp(10), dp(8), dp(10), dp(8));
            ImageView ic = new ImageView(this);
            Bitmap bm = AppIcons.cached(pkg);
            if (bm != null && !bm.isRecycled()) ic.setImageDrawable(new BitmapDrawable(getResources(), bm));
            else ic.setImageDrawable(new VecIcon(VecIcon.APPS));
            ic.setColorFilter(bm != null && !bm.isRecycled() ? null : accent);
            LinearLayout.LayoutParams icLp = lp(dp(30), dp(30)); icLp.rightMargin = dp(10);
            item.addView(ic, icLp);
            TextView t = new TextView(this);
            String shortLabel = label; int cut = label.indexOf("（");
            if (cut > 0) shortLabel = label.substring(0, cut);
            t.setText(shortLabel + "\n" + pkg); t.setTextSize(12); t.setTextColor(ink);
            item.addView(t, new LinearLayout.LayoutParams(0, -2, 1f));
            LinearLayout.LayoutParams itemLp = new LinearLayout.LayoutParams(-1, -2);
            itemLp.bottomMargin = dp(6);
            item.setLayoutParams(itemLp);
            item.setOnClickListener(v -> {
                if (cmdAppPickerDialog != null) cmdAppPickerDialog.dismiss();
                onAppChosen(fp, fl);
            });
            cmdAppPickerList.addView(item);
        }
        if (shown == 0) text(cmdAppPickerList, "没有匹配的应用", 13, muted, false);
    }

    private void onAppChosen(String pkg, String label) {
        cmdPkg = pkg; cmdAppLabel = label; cmdActionType = null;
        String shortName = label; int cut = label.indexOf("（");
        if (cut > 0) shortName = label.substring(0, cut);
        cmdAppValue.setText(shortName);
        cmdActionValue.setText("未选择");
        refreshCommandPreview();
        pickAction();
    }

    /** Action options depend on whether an app is selected. */
    private void pickAction() {
        if (cmdUserId < 0) { toast("请先选择空间"); return; }
        final AlertDialog[] holder = new AlertDialog[1];
        ArrayList<View> rows = new ArrayList<View>();
        if (cmdPkg != null) {
            rows.add(menuRow(VecIcon.PLAY, "启动", "启动该空间内应用，冻结应用自动解冻", accent,
                    () -> onActionChosen("launch", "启动"), holder));
            rows.add(menuRow(VecIcon.BLOCK, "冻结", "冻结后应用不可启动，数据保留", muted,
                    () -> onActionChosen("freeze", "冻结"), holder));
            rows.add(menuRow(VecIcon.REFRESH, "解冻", "恢复该空间内应用的运行状态", accent,
                    () -> onActionChosen("unfreeze", "解冻"), holder));
            rows.add(menuRow(VecIcon.DELETE, "卸载", "从该空间卸载应用及数据", danger,
                    () -> onActionChosen("uninstall", "卸载"), holder));
        } else if (cmdUserId == 0) {
            // Owner space must never be disabled/toggled; only app-level commands are safe.
            toast("主空间不能执行启用/禁用，请先选择应用生成启动命令");
            pickApp();
            return;
        } else {
            rows.add(menuRow(VecIcon.PLAY, "启用", "启动工作空间并解锁", accent,
                    () -> onActionChosen("enable", "启用"), holder));
            rows.add(menuRow(VecIcon.BLOCK, "禁用", "关闭工作空间（stopUser）", danger,
                    () -> onActionChosen("disable", "禁用"), holder));
            rows.add(menuRow(VecIcon.REFRESH, "切换", "运行中则关闭，已关闭则启用", accent,
                    () -> onActionChosen("toggle", "切换"), holder));
        }
        rows.add(menuRow(VecIcon.CHEVRON, "取消", "关闭", muted, () -> { }, holder));
        holder[0] = showMenu("选择操作", rows.toArray(new View[0]));
    }

    private void onActionChosen(String action, String label) {
        cmdActionType = action;
        cmdActionValue.setText(label);
        refreshCommandPreview();
    }

    private void refreshCommandPreview() {
        if (cmdPreview == null) return;
        String built = buildCommand();
        cmdPreview.setText(built == null ? "请先选好空间和操作，命令会自动生成在这里。" : built);
    }

    /** Returns the exact shell command, or null when the selection is incomplete. */
    private String buildCommand() {
        if (cmdUserId < 0 || cmdActionType == null) return null;
        StringBuilder sb = new StringBuilder(SHELL_TARGET);
        if (cmdPkg != null) {
            sb.append(" --es mode app --es action ").append(cmdActionType)
              .append(" --ei user ").append(cmdUserId)
              .append(" --es pkg ").append(cmdPkg);
        } else {
            sb.append(" --es mode space --es action ").append(cmdActionType)
              .append(" --ei user ").append(cmdUserId);
        }
        return sb.toString();
    }

    private void copyToClipboard(String text) {
        try {
            ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
            cm.setPrimaryClip(ClipData.newPlainText("MiApp 命令", text));
            toast("已复制到剪贴板");
        } catch (Exception e) { toast("复制失败：" + e.getMessage()); }
    }

    /** Home page keeps one grouped card; the four information sections live in a second-level page. */
    private void renderAbout() {
        LinearLayout about = card("关于与说明", VecIcon.INFO);
        text(about, "关于模块 · 致谢 · 卸载说明 · 免责声明", 12, muted, false);
        LinearLayout entry = row();
        entry.setBackground(rounded(surfaceContainer, 14));
        entry.setPadding(dp(12), dp(12), dp(12), dp(12));
        ImageView box = new ImageView(this);
        box.setImageDrawable(new VecIcon(VecIcon.INFO)); box.setColorFilter(accent);
        box.setBackground(rounded(accentContainer, 12));
        box.setPadding(dp(7), dp(7), dp(7), dp(7));
        LinearLayout.LayoutParams boxLp = lp(dp(34), dp(34)); boxLp.rightMargin = dp(10);
        entry.addView(box, boxLp);
        LinearLayout entryText = column();
        TextView title = new TextView(this);
        title.setText("查看项目说明"); title.setTextSize(14);
        title.setTypeface(Typeface.DEFAULT, Typeface.BOLD); title.setTextColor(ink);
        entryText.addView(title, lp(-2, -2));
        TextView sub = new TextView(this);
        sub.setText("版本、开源地址、致谢、卸载说明与免责声明"); sub.setTextSize(12); sub.setTextColor(muted);
        entryText.addView(sub, lp(-2, -2));
        entry.addView(entryText, new LinearLayout.LayoutParams(0, -2, 1f));
        ImageView chevron = new ImageView(this);
        chevron.setImageDrawable(new VecIcon(VecIcon.CHEVRON)); chevron.setColorFilter(muted);
        entry.addView(chevron, lp(dp(16), dp(16)));
        entry.setOnClickListener(view -> showAboutDetail());
        about.addView(entry, new LinearLayout.LayoutParams(-1, -2));
        TextView foot = text(content, "MiApp XSpace · 开源项目", 12, muted, false);
        foot.setGravity(Gravity.CENTER);
    }

    /** Second-level information page, reusing the same FrameLayout stack as app management. */
    private void showAboutDetail() {
        detailSpaceId = -1;
        detailContent.removeAllViews();

        LinearLayout bar = row(); bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(0, 0, 0, dp(14));
        LinearLayout back = row(); back.setGravity(Gravity.CENTER_VERTICAL);
        back.setBackground(rounded(accentContainer, 50));
        back.setPadding(dp(8), dp(8), dp(8), dp(8));
        ImageView backIcon = new ImageView(this);
        backIcon.setImageDrawable(new VecIcon(VecIcon.CHEVRON)); backIcon.setColorFilter(accent);
        backIcon.setRotation(180); backIcon.setLayoutParams(lp(dp(20), dp(20)));
        back.addView(backIcon, lp(dp(20), dp(20)));
        LinearLayout barText = column();
        TextView barTitle = new TextView(this);
        barTitle.setText("关于与说明"); barTitle.setTextSize(18);
        barTitle.setTypeface(Typeface.DEFAULT, Typeface.BOLD); barTitle.setTextColor(ink);
        barText.addView(barTitle, lp(-2, -2));
        TextView barSub = new TextView(this);
        barSub.setText("项目信息、开源许可与使用说明"); barSub.setTextSize(12); barSub.setTextColor(muted);
        barText.addView(barSub, lp(-2, -2));
        LinearLayout.LayoutParams barTextLp = new LinearLayout.LayoutParams(0, -2, 1f);
        barTextLp.leftMargin = dp(12);
        bar.addView(barText, barTextLp);
        back.setOnClickListener(view -> showMainPage());
        bar.addView(back, lp(-2, -2));
        detailContent.addView(bar, new LinearLayout.LayoutParams(-1, -2));

        LinearLayout project = card(detailContent, "关于模块", VecIcon.INFO);
        text(project, AppInfo.DESCRIPTION, 15, ink, false);
        text(project, "版本 " + BuildConfig.VERSION_NAME + "（" + BuildConfig.VERSION_CODE + "）\n作者 Xiao Lan / isxlan0\n模块 ID miapp_xspace\n包名 " + getPackageName(), 13, muted, false);
        TextView source = text(project, "模块开源地址：\n" + AppInfo.SOURCE, 13, accent, false);
        source.setTextIsSelectable(true);
        link(project, "在 GitHub 查看源码", AppInfo.SOURCE);
        link(project, "反馈问题", AppInfo.SOURCE + "/issues");

        LinearLayout credits = card(detailContent, "致谢", VecIcon.HEART);
        text(credits, "感谢以下项目提供的接口、运行框架与实现参考。", 13, muted, false);
        for (String[] credit : AppInfo.CREDITS) {
            link(credits, credit[0], credit[2]);
            text(credits, credit[1], 13, muted, false);
        }
        text(credits, "原始转发库来自适配设备的 HyperOS ROM；小米 / HyperOS 系统组件并非本项目原创，其权利归相应权利人。", 13, muted, false);

        LinearLayout uninstall = card(detailContent, "卸载说明", VecIcon.DELETE);
        text(uninstall, AppInfo.UNINSTALL, 13, ink, false);
        LinearLayout disclaimer = card(detailContent, "免责声明", VecIcon.INFO);
        text(disclaimer, AppInfo.DISCLAIMER, 13, muted, false);
        text(disclaimer, "本项目原创代码使用 MIT License；依赖项目与系统组件遵循各自许可证。", 13, muted, false);
        link(disclaimer, "查看项目许可证", AppInfo.SOURCE + "/blob/main/LICENSE");

        showingDetail = true;
        mainScroll.setVisibility(View.GONE);
        detailScroll.setVisibility(View.VISIBLE);
        detailScroll.scrollTo(0, 0);
    }

    /** Lightweight vector glyphs drawn on canvas; avoids any vector-drawable resource dependency. */
    @SuppressLint("UseCompatLoadingForDrawables")
    static final class VecIcon extends Drawable {
        static final int APPS=1, PHONE=2, TREE=3, STORAGE=4, PLAY=5, BLOCK=6, LOCK=7,
                REFRESH=8, LINK=9, CHECK=10, KEY=11, INFO=12, SETTINGS=13, WARN=14,
                DELETE=15, CHEVRON=16, HEART=17, SEARCH=18, FILTER=19, PLUS=20;
        final int kind;
        final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
        final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
        VecIcon(int kind) {
            this.kind = kind;
            fill.setColor(Color.WHITE); fill.setStyle(Paint.Style.FILL);
            stroke.setColor(Color.WHITE); stroke.setStyle(Paint.Style.STROKE);
            stroke.setStrokeWidth(8); stroke.setStrokeCap(Paint.Cap.ROUND); stroke.setStrokeJoin(Paint.Join.ROUND);
        }
        @Override public void draw(Canvas c) {
            Rect b = getBounds();
            c.save(); c.translate(b.left, b.top);
            float s = Math.min(b.width(), b.height()) / 100f; c.scale(s, s);
            switch (kind) {
                case APPS: {
                    float w=38, g=8;
                    c.drawRoundRect(7,7,7+w,7+w,10,10,fill);
                    c.drawRoundRect(7+w+g,7,7+2*w+g,7+w,10,10,fill);
                    c.drawRoundRect(7,7+w+g,7+w,7+2*w+g,10,10,fill);
                    c.drawRoundRect(7+w+g,7+w+g,7+2*w+g,7+2*w+g,10,10,fill);
                    break;
                }
                case PLUS: {
                    c.drawLine(50,24,50,76,stroke);
                    c.drawLine(24,50,76,50,stroke);
                    break;
                }
                case PHONE: {
                    c.drawRoundRect(30,8,70,92,12,12,stroke);
                    c.drawLine(44,17,56,17,stroke);
                    c.drawCircle(50,82,4,fill);
                    break;
                }
                case TREE: {
                    c.drawCircle(50,27,13,stroke);
                    c.drawCircle(22,78,11,stroke);
                    c.drawCircle(78,78,11,stroke);
                    c.drawLine(50,40,50,58,stroke);
                    c.drawLine(50,58,24,68,stroke);
                    c.drawLine(50,58,76,68,stroke);
                    break;
                }
                case STORAGE: {
                    c.drawRoundRect(16,28,84,72,10,10,stroke);
                    c.drawLine(16,50,84,50,stroke);
                    c.drawCircle(28,61,4,fill);
                    break;
                }
                case PLAY: {
                    Path tri = new Path(); tri.moveTo(30,16); tri.lineTo(84,50); tri.lineTo(30,84); tri.close();
                    c.drawPath(tri, fill);
                    break;
                }
                case BLOCK: {
                    c.drawCircle(50,50,36,stroke);
                    c.drawLine(26,74,74,26,stroke);
                    break;
                }
                case LOCK: {
                    c.drawRoundRect(22,46,78,88,10,10,stroke);
                    Path arc = new Path(); arc.addArc(new RectF(34,18,66,62),180,180); c.drawPath(arc,stroke);
                    c.drawCircle(50,64,5,fill);
                    break;
                }
                case REFRESH: {
                    Path arc = new Path(); arc.addArc(new RectF(18,18,82,82),-55,300); c.drawPath(arc,stroke);
                    Path arrow = new Path(); arrow.moveTo(80,16); arrow.lineTo(86,44); arrow.lineTo(58,40); arrow.close();
                    c.drawPath(arrow, fill);
                    break;
                }
                case LINK: {
                    c.drawRoundRect(12,38,56,62,12,12,stroke);
                    c.drawRoundRect(44,38,88,62,12,12,stroke);
                    c.drawLine(44,50,56,50,stroke);
                    break;
                }
                case CHECK: {
                    Path chk = new Path(); chk.moveTo(18,52); chk.lineTo(42,76); chk.lineTo(84,26);
                    stroke.setStrokeWidth(11); c.drawPath(chk,stroke); stroke.setStrokeWidth(8);
                    break;
                }
                case KEY: {
                    c.drawCircle(34,38,15,stroke);
                    c.drawLine(44,49,82,87,stroke);
                    c.drawLine(67,72,78,61,stroke);
                    c.drawLine(76,81,86,71,stroke);
                    break;
                }
                case INFO: {
                    c.drawCircle(50,50,37,stroke);
                    c.drawLine(50,45,50,72,stroke);
                    c.drawCircle(50,31,5,fill);
                    break;
                }
                case SETTINGS: {
                    c.drawCircle(50,50,16,stroke);
                    for (int i=0;i<8;i++) {
                        double a=i*Math.PI/4;
                        c.drawLine((float)(50+24*Math.cos(a)),(float)(50+24*Math.sin(a)),
                                (float)(50+36*Math.cos(a)),(float)(50+36*Math.sin(a)),stroke);
                    }
                    break;
                }
                case WARN: {
                    Path tri=new Path(); tri.moveTo(50,14); tri.lineTo(90,84); tri.lineTo(10,84); tri.close();
                    c.drawPath(tri,stroke);
                    c.drawLine(50,42,50,64,stroke);
                    c.drawCircle(50,74,4,fill);
                    break;
                }
                case DELETE: {
                    c.drawLine(20,28,80,28,stroke);
                    c.drawRoundRect(28,28,72,88,6,6,stroke);
                    c.drawLine(40,20,60,20,stroke);
                    c.drawLine(40,44,40,76,stroke);
                    c.drawLine(60,44,60,76,stroke);
                    break;
                }
                case CHEVRON: {
                    Path p=new Path(); p.moveTo(38,22); p.lineTo(66,50); p.lineTo(38,78);
                    stroke.setStrokeWidth(10); c.drawPath(p,stroke); stroke.setStrokeWidth(8);
                    break;
                }
                case HEART: {
                    Path h=new Path();
                    h.moveTo(50,84);
                    h.cubicTo(4,56,14,20,38,26);
                    h.cubicTo(46,28,50,36,50,36);
                    h.cubicTo(50,36,54,28,62,26);
                    h.cubicTo(86,20,96,56,50,84);
                    c.drawPath(h,fill);
                    break;
                }
                case SEARCH: {
                    c.drawCircle(44,42,24,stroke);
                    c.drawLine(62,60,84,84,stroke);
                    break;
                }
                case FILTER: {
                    c.drawLine(16,26,84,26,stroke);
                    c.drawLine(28,50,72,50,stroke);
                    c.drawLine(40,74,60,74,stroke);
                    break;
                }
                default: c.drawCircle(50,50,20,stroke);
            }
            c.restore();
        }
        @Override public void setAlpha(int a){fill.setAlpha(a);stroke.setAlpha(a);}
        @Override public void setColorFilter(ColorFilter cf){fill.setColorFilter(cf);stroke.setColorFilter(cf);}
        @Override public int getOpacity(){return PixelFormat.TRANSLUCENT;}
    }
}
